package net.createtraincontrol.announce.audio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.mojang.logging.LogUtils;

import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Text to speech for other mods, through a VOICEVOX-compatible engine or a TTS Media Server the server's owner names
 * in {@code create_train_controlling_systems-tts.toml} (empty URL: off). The WAV an engine makes is stored as an ordinary audio file of the world, so
 * clients get it like any upload, and is kept by the text and voice, so one sentence is made once.
 * The URL is kept out of the config that is sent to clients.
 */
public final class Tts {
    /** The longest text spoken at once. */
    public static final int MAX_CHARS = 200;
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    private static final String MEDIA_SERVER = "tts_media_server";
    private static final ModConfigSpec.ConfigValue<String> API = BUILDER
            .comment("voicevox: a VOICEVOX-compatible engine (ttsSpeaker). tts_media_server: a TTS Media Server",
                    "(github.com/haruyq/tts-media-server; ttsPassword, ttsPlugin, ttsVoice, ttsStyle).")
            .defineInList("ttsApi", "voicevox", java.util.Arrays.asList("voicevox", MEDIA_SERVER));
    private static final ModConfigSpec.ConfigValue<String> URL = BUILDER
            .comment("Base URL of the engine, e.g. http://127.0.0.1:50021 (VOICEVOX) or http://127.0.0.1:8000 (TTS Media Server).",
                    "Empty turns text to speech off.")
            .define("ttsUrl", "");
    private static final ModConfigSpec.IntValue SPEAKER = BUILDER
            .comment("voicevox: the engine's speaker (style) id.")
            .defineInRange("ttsSpeaker", 1, 0, 100_000);
    private static final ModConfigSpec.ConfigValue<String> PASSWORD = BUILDER
            .comment("tts_media_server: the server's [server] password.")
            .define("ttsPassword", "");
    private static final ModConfigSpec.ConfigValue<String> PLUGIN = BUILDER
            .comment("tts_media_server: the plugin that reads (GET /api/plugins), e.g. voicevox or piper_tts.")
            .define("ttsPlugin", "voicevox");
    private static final ModConfigSpec.ConfigValue<String> VOICE = BUILDER
            .comment("tts_media_server: the plugin's speaker name (GET /api/speakers). Empty turns text to speech off.")
            .define("ttsVoice", "");
    private static final ModConfigSpec.ConfigValue<String> STYLE = BUILDER
            .comment("tts_media_server: the speaker's style (GET /api/styles); empty for its default.")
            .define("ttsStyle", "");
    private static final ModConfigSpec SPEC = BUILDER.build();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "CTCS TTS");
        thread.setDaemon(true);
        return thread;
    });
    private static final Map<String, CompletableFuture<Optional<AudioClip>>> RUNNING = new ConcurrentHashMap<>();

    /** Makes a WAV from text; replaced in tests. */
    interface Engine {
        byte[] speak(String text) throws IOException;
    }

    static volatile Engine engine = text -> mediaServer()
            ? TtsMediaServerClient.synthesize(URL.get().trim(), PASSWORD.get(), PLUGIN.get().trim(), VOICE.get().trim(),
                    STYLE.get().trim(), text)
            : VoicevoxClient.synthesize(URL.get().trim(), SPEAKER.get(), text);

    private Tts() {
    }

    public static void register(ModContainer container) {
        // Moved from the Create: Media Systems fork with the rest of this API; its settings are taken over once.
        java.nio.file.Path config = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get();
        java.nio.file.Path legacy = config.resolve("cms-tts.toml");
        java.nio.file.Path current = config.resolve(FILE);
        if (!java.nio.file.Files.exists(current) && java.nio.file.Files.isRegularFile(legacy)) {
            try {
                java.nio.file.Files.copy(legacy, current);
            } catch (java.io.IOException e) {
                com.mojang.logging.LogUtils.getLogger().warn("Could not take over {}", legacy, e);
            }
        }
        container.registerConfig(ModConfig.Type.COMMON, SPEC, FILE);
    }

    private static final String FILE = "create_train_controlling_systems-tts.toml";

    public static boolean enabled() {
        return !URL.get().isBlank() && (!mediaServer() || !PLUGIN.get().isBlank() && !VOICE.get().isBlank());
    }

    private static boolean mediaServer() {
        return MEDIA_SERVER.equals(API.get());
    }

    /** What the engine reads of {@code text}: control characters out, cut to {@link #MAX_CHARS}. */
    public static String clean(String text) {
        String clean = text == null ? "" : text.replaceAll("\\p{Cntrl}", " ").strip();
        return clean.length() > MAX_CHARS ? clean.substring(0, MAX_CHARS) : clean;
    }

    static String key(String text) {
        String voice = mediaServer()
                ? MEDIA_SERVER + "\n" + PLUGIN.get().trim() + "\n" + VOICE.get().trim() + "\n" + STYLE.get().trim()
                : String.valueOf(SPEAKER.get());
        return AudioStore.sha256((voice + "\n" + text).getBytes(StandardCharsets.UTF_8));
    }

    private static Path index(MinecraftServer server, String key) {
        return AudioStore.folder(server).resolve("tts").resolve(key + ".id");
    }

    /** The audio file of {@code text} if it has been made. Reads one small file; fine for the server thread. */
    public static Optional<AudioClip> cached(MinecraftServer server, String text) {
        String clean = clean(text);
        if (clean.isEmpty()) {
            return Optional.empty();
        }
        try {
            Path file = index(server, key(clean));
            if (Files.isRegularFile(file)) {
                String id = Files.readString(file, StandardCharsets.UTF_8).strip();
                return ServerAudio.clip(server, id);
            }
        } catch (IOException e) {
            // not made yet
        }
        return Optional.empty();
    }

    /**
     * Makes (or finds) the audio file of {@code text}. Completes with empty if TTS is off or the engine failed;
     * never throws. Safe from any thread.
     */
    public static CompletableFuture<Optional<AudioClip>> synthesize(MinecraftServer server, String text) {
        String clean = clean(text);
        if (clean.isEmpty() || !enabled()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        return RUNNING.computeIfAbsent(key(clean), key -> CompletableFuture.supplyAsync(() -> {
            try {
                Optional<AudioClip> have = cached(server, clean);
                if (have.isPresent()) {
                    return have;
                }
                byte[] wav = engine.speak(clean);
                AudioClip clip = AudioStore.put(server, "tts: " + clean, wav);
                Path file = index(server, key);
                Files.createDirectories(file.getParent());
                Files.writeString(file, clip.id(), StandardCharsets.UTF_8);
                server.execute(() -> ServerAudio.sendCatalog(server));
                return Optional.of(clip);
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().warn("Text to speech failed for \"{}\": {}", clean, e.toString());
                return Optional.<AudioClip>empty();
            } finally {
                RUNNING.remove(key);
            }
        }, WORKER));
    }
}
