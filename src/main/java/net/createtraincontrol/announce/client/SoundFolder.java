package net.createtraincontrol.announce.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import net.createtraincontrol.announce.audio.AudioClip;
import net.createtraincontrol.announce.audio.AudioStore;
import net.createtraincontrol.announce.audio.ClientAudio;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;

/** The player's own folder of broadcast sounds (WAV / OGG / MP3; an MP3 is sent as WAV), kept apart from the clips other mods put in the world's store. */
final class SoundFolder {
    private static final int DEPTH = 4;
    /** File (path, size, time) → id. Written from the background conversion of MP3s too. */
    private static final Map<String, String> HASHES = new java.util.concurrent.ConcurrentHashMap<>();
    /** Ids of MP3s until their conversion is done: an MP3's id is that of its WAV. */
    static final String PENDING = "pending:";
    /** Names of MP3s converted when picked, by id, for {@link #nameOf}. */
    private static final Map<String, String> CONVERTED = new java.util.concurrent.ConcurrentHashMap<>();
    private static List<LocalSound> last = List.of();

    private SoundFolder() { }

    /** A sound file of the folder: its name relative to the folder, the id the server will give it, and its size. */
    record LocalSound(Path path, String name, String id, long bytes) { }

    /** The folder; created. */
    static Path folder() {
        Path game = Minecraft.getInstance().gameDirectory.toPath();
        Path folder = game.resolve("create_real_trains").resolve("broadcast_sounds");
        Path previous = game.resolve(net.createtraincontrol.registry.LegacyIds.PREVIOUS).resolve("broadcast_sounds");
        if (Files.notExists(folder) && Files.isDirectory(previous)) {
            // A player's sounds stay where they put them.
            return previous;
        }
        try {
            Files.createDirectories(folder);
        } catch (IOException e) {
            // listing it finds nothing then
        }
        return folder;
    }

    /** The WAV / OGG files under the folder, by name; remembers them for {@link #nameOf}. */
    static List<LocalSound> scan() {
        last = scan(folder());
        return last;
    }

    /** {@link #scan()} of any folder. */
    static List<LocalSound> scan(Path folder) {
        List<LocalSound> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(folder, DEPTH)) {
            for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile)::iterator) {
                String lower = file.getFileName().toString().toLowerCase(Locale.ROOT);
                boolean mp3 = lower.endsWith(".mp3");
                if (!lower.endsWith(".wav") && !lower.endsWith(".ogg") && !mp3) {
                    continue;
                }
                long size = Files.size(file);
                if (size > AudioStore.MAX_FILE_BYTES && !mp3) {
                    continue;
                }
                String key = file + "|" + size + "|" + Files.getLastModifiedTime(file).toMillis();
                String id = HASHES.get(key);
                if (id == null && mp3) {
                    // decoding takes a while: done in the background, the next scan has the id
                    id = PENDING + key;
                    String pending = key;
                    net.minecraft.Util.backgroundExecutor().execute(() -> {
                        try {
                            HASHES.put(pending, AudioStore.sha256(net.createtraincontrol.announce.audio.Mp3.storable(file)));
                        } catch (IOException | RuntimeException e) {
                            // stays pending; picking it says why
                        }
                    });
                } else if (id == null) {
                    id = AudioStore.sha256(Files.readAllBytes(file));
                    HASHES.put(key, id);
                }
                found.add(new LocalSound(file, folder.relativize(file).toString().replace('\\', '/'), id, size));
            }
        } catch (IOException e) {
            return List.of();
        }
        found.sort(java.util.Comparator.comparing(LocalSound::name));
        return found;
    }

    /** The name of the local file with this id in the last scan, or null. */
    static String nameOf(String id) {
        if (CONVERTED.containsKey(id)) {
            return CONVERTED.get(id);
        }
        for (LocalSound sound : last) {
            if (sound.id().equals(id)) {
                return sound.name();
            }
        }
        return null;
    }

    /** Opens the folder in the system's file manager. */
    static void open() {
        Util.getPlatform().openPath(folder());
    }

    /** The id of {@code sound}; sends it to the world first if the world does not have it (the result arrives later). */
    static String use(LocalSound sound) throws IOException {
        String id = sound.id();
        if (!id.startsWith(PENDING) && inWorld(id)) {
            return id;
        }
        if (!sound.name().toLowerCase(Locale.ROOT).endsWith(".mp3")) {
            ClientAudio.upload(sound.path(), sound.name());
            return id;
        }
        byte[] converted = net.createtraincontrol.announce.audio.Mp3.storable(sound.path());
        id = AudioStore.sha256(converted);
        if (sound.id().startsWith(PENDING)) {
            HASHES.put(sound.id().substring(PENDING.length()), id);
        }
        CONVERTED.put(id, sound.name());
        if (!inWorld(id)) {
            ClientAudio.upload(converted, sound.name());
        }
        return id;
    }

    private static boolean inWorld(String id) {
        return ClientAudio.clips().stream().anyMatch(clip -> clip.id().equals(id));
    }

    /** Copies a file the player picked into the folder, under a free name; returns the copy. */
    static Path addFromPc(Path picked) throws IOException {
        Path target = freeName(folder(), picked.getFileName().toString());
        Files.copy(picked, target);
        return target;
    }

    /** {@code name} in {@code dir}, or "name (2).ext", "name (3).ext" … when taken. */
    static Path freeName(Path dir, String name) {
        Path target = dir.resolve(name);
        int dot = name.lastIndexOf('.');
        String stem = dot < 0 ? name : name.substring(0, dot);
        String ext = dot < 0 ? "" : name.substring(dot);
        for (int n = 2; Files.exists(target); n++) {
            target = dir.resolve(stem + " (" + n + ")" + ext);
        }
        return target;
    }
}
