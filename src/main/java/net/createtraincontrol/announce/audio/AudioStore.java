package net.createtraincontrol.announce.audio;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.jetbrains.annotations.Nullable;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * The world's audio files, in {@code <world>/data/create_train_controlling_systems/audio}: {@code <id>.wav|ogg} plus
 * {@code <id>.name}. They live in the world, so a backup holds the settings and the sounds together. Only
 * 16-bit PCM WAV and Ogg Vorbis are taken; the checks that need no Minecraft class are here, so they can be tested.
 */
public final class AudioStore {
    /** The most one file may be, in bytes. */
    public static final int MAX_FILE_BYTES = 8 * 1024 * 1024;
    /** The most the world's audio may be in all, in bytes. */
    public static final long MAX_TOTAL_BYTES = 512L * 1024 * 1024;
    public static final int MAX_NAME_LENGTH = 100;
    private static final Pattern ID = Pattern.compile("[0-9a-f]{64}");

    private AudioStore() {
    }

    /** Whether {@code id} is a well-formed file id (never a path). */
    public static boolean isId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    /** {@code "wav"} or {@code "ogg"} for what {@code data} is, else null. */
    @Nullable
    public static String format(byte[] data) {
        if (data.length >= 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'A' && data[10] == 'V' && data[11] == 'E') {
            return "wav";
        }
        if (data.length >= 4 && data[0] == 'O' && data[1] == 'g' && data[2] == 'g' && data[3] == 'S') {
            return "ogg";
        }
        return null;
    }

    /** The length in seconds of a WAV's data (from its header), 0 if it can't be read or isn't a WAV. */
    public static float wavSeconds(byte[] data) {
        try {
            var in = javax.sound.sampled.AudioSystem.getAudioInputStream(new java.io.ByteArrayInputStream(data));
            var format = in.getFormat();
            return format.getFrameRate() > 0 && in.getFrameLength() > 0 ? in.getFrameLength() / format.getFrameRate() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * The length in seconds of an Ogg Vorbis file: the last page's granule position over the sample rate of the
     * identification header. 0 if it can't be read.
     */
    public static float oggSeconds(byte[] data) {
        try {
            int ident = indexOf(data, new byte[] {1, 'v', 'o', 'r', 'b', 'i', 's'}, 0);
            if (ident < 0 || ident + 16 > data.length) {
                return 0;
            }
            int rate = (data[ident + 12] & 0xFF) | (data[ident + 13] & 0xFF) << 8 | (data[ident + 14] & 0xFF) << 16
                    | (data[ident + 15] & 0xFF) << 24;
            int page = -1;
            for (int at = data.length - 14; at >= 0; at--) {
                if (data[at] == 'O' && data[at + 1] == 'g' && data[at + 2] == 'g' && data[at + 3] == 'S') {
                    page = at;
                    break;
                }
            }
            if (rate <= 0 || page < 0) {
                return 0;
            }
            long granule = 0;
            for (int i = 7; i >= 0; i--) {
                granule = granule << 8 | (data[page + 6 + i] & 0xFF);
            }
            return granule > 0 ? (float) granule / rate : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static int indexOf(byte[] data, byte[] what, int from) {
        outer:
        for (int i = from; i <= data.length - what.length; i++) {
            for (int j = 0; j < what.length; j++) {
                if (data[i + j] != what[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static float secondsOf(String ext, byte[] data) {
        return ext.equals("wav") ? wavSeconds(data) : oggSeconds(data);
    }

    public static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A typed file name cut to length and stripped of control characters and path separators. */
    public static String cleanName(String name) {
        String clean = name.replaceAll("[\\p{Cntrl}/\\\\]", "").strip();
        return clean.length() > MAX_NAME_LENGTH ? clean.substring(0, MAX_NAME_LENGTH) : clean;
    }

    static Path folder(MinecraftServer server) {
        Path data = server.getWorldPath(LevelResource.ROOT).resolve("data");
        Path folder = data.resolve(net.createtraincontrol.registry.LegacyIds.PREVIOUS).resolve("audio");
        Path legacy = data.resolve("create_media_systems").resolve("audio");
        // Worlds from CRT 0.1.36-0.1.41 kept their files where the Create: Media Systems fork stored them: copy them once.
        if (!Files.exists(folder) && Files.isDirectory(legacy)) {
            try (Stream<Path> files = Files.list(legacy)) {
                Files.createDirectories(folder);
                for (Path file : (Iterable<Path>) files::iterator) {
                    Files.copy(file, folder.resolve(file.getFileName().toString()));
                }
            } catch (IOException e) {
                com.mojang.logging.LogUtils.getLogger().warn("Could not copy the audio files from {}", legacy, e);
            }
        }
        return folder;
    }

    /**
     * Saves {@code data} as {@code name}; returns its entry. Fails with a message for a wrong format, a file or
     * store over its limit.
     */
    public static AudioClip put(MinecraftServer server, String name, byte[] data) throws IOException {
        if (data.length == 0 || data.length > MAX_FILE_BYTES) {
            throw new IOException("size");
        }
        String format = format(data);
        if (format == null) {
            throw new IOException("format");
        }
        String id = sha256(data);
        Path folder = folder(server);
        Files.createDirectories(folder);
        Path file = folder.resolve(id + "." + format);
        String clean = cleanName(name);
        if (clean.isEmpty()) {
            clean = id.substring(0, 8) + "." + format;
        }
        if (!Files.exists(file)) {
            if (total(folder) + data.length > MAX_TOTAL_BYTES) {
                throw new IOException("full");
            }
            Files.write(file, data);
        }
        Files.writeString(folder.resolve(id + ".name"), clean, StandardCharsets.UTF_8);
        return new AudioClip(id, clean, secondsOf(format, data), data.length);
    }

    private static long total(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(f -> !f.getFileName().toString().endsWith(".name")).mapToLong(f -> f.toFile().length()).sum();
        }
    }

    /** Every stored file. */
    public static List<AudioClip> list(MinecraftServer server) {
        Path folder = folder(server);
        List<AudioClip> clips = new ArrayList<>();
        if (!Files.isDirectory(folder)) {
            return clips;
        }
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.sorted().toList()) {
                String fileName = file.getFileName().toString();
                int dot = fileName.lastIndexOf('.');
                String ext = dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
                String id = dot < 0 ? fileName : fileName.substring(0, dot);
                if ((ext.equals("wav") || ext.equals("ogg")) && isId(id)) {
                    clips.add(new AudioClip(id, name(folder, id), secondsOfFile(ext, file),
                            (int) file.toFile().length()));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return clips;
    }

    private static float secondsOfFile(String ext, Path file) {
        try {
            return secondsOf(ext, Files.readAllBytes(file));
        } catch (IOException e) {
            return 0;
        }
    }

    private static String name(Path folder, String id) {
        try {
            return Files.readString(folder.resolve(id + ".name"), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return id.substring(0, 8);
        }
    }

    /** The file of {@code id}, if stored. */
    public static Optional<Path> file(MinecraftServer server, String id) {
        if (!isId(id)) {
            return Optional.empty();
        }
        Path folder = folder(server);
        for (String ext : List.of("wav", "ogg")) {
            Path file = folder.resolve(id + "." + ext);
            if (Files.isRegularFile(file)) {
                return Optional.of(file);
            }
        }
        return Optional.empty();
    }

    /** The entry of the one file {@code id} (reads only that file, unlike {@link #list}). */
    public static Optional<AudioClip> find(MinecraftServer server, String id) {
        return file(server, id).map(file -> {
            String fileName = file.getFileName().toString();
            String ext = fileName.substring(fileName.lastIndexOf('.') + 1);
            return new AudioClip(id, name(file.getParent(), id), secondsOfFile(ext, file), (int) file.toFile().length());
        });
    }

    /** Removes the file of {@code id}; whether there was one. */
    public static boolean delete(MinecraftServer server, String id) {
        Optional<Path> file = file(server, id);
        if (file.isEmpty()) {
            return false;
        }
        try {
            Files.delete(file.get());
            Files.deleteIfExists(folder(server).resolve(id + ".name"));
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
