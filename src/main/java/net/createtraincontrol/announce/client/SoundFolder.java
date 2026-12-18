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

/** The player's own folder of broadcast sounds (WAV / OGG), kept apart from the clips other mods put in the world's store. */
final class SoundFolder {
    private static final int DEPTH = 4;
    private static final Map<String, String> HASHES = new HashMap<>();
    private static List<LocalSound> last = List.of();

    private SoundFolder() { }

    /** A sound file of the folder: its name relative to the folder, the id the server will give it, and its size. */
    record LocalSound(Path path, String name, String id, long bytes) { }

    /** The folder; created. */
    static Path folder() {
        Path folder = Minecraft.getInstance().gameDirectory.toPath().resolve("create_train_controlling_systems").resolve("broadcast_sounds");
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
                if (!lower.endsWith(".wav") && !lower.endsWith(".ogg")) {
                    continue;
                }
                long size = Files.size(file);
                if (size > AudioStore.MAX_FILE_BYTES) {
                    continue;
                }
                String key = file + "|" + size + "|" + Files.getLastModifiedTime(file).toMillis();
                String id = HASHES.get(key);
                if (id == null) {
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
    static String use(LocalSound sound) {
        for (AudioClip clip : ClientAudio.clips()) {
            if (clip.id().equals(sound.id())) {
                return sound.id();
            }
        }
        ClientAudio.upload(sound.path(), sound.name());
        return sound.id();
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
