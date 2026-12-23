package net.createtraincontrol.announce.audio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
 * in {@code create_real_trains-tts.toml} (empty URL: off). The WAV an engine makes is stored as an ordinary audio file of the world, so
 * clients get it like any upload, and is kept by the text and voice, so one sentence is made once.
 * The URL is kept out of the config that is sent to clients.
 */
public final class Tts {
    /** The longest text spoken at once. */
    public static final int MAX_CHARS = 200;
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    private static final String MEDIA_SERVER = "tts_media_server";
    private static final String AITALKED = "aitalked";
    private static final ModConfigSpec.ConfigValue<String> API = BUILDER
            .comment("voicevox: a VOICEVOX-compatible engine (ttsSpeaker). tts_media_server: a TTS Media Server",
                    "(github.com/haruyq/tts-media-server; ttsPassword, ttsPlugin, ttsVoice, ttsStyle).",
                    "aitalked: an aitalked server (github.com/yanorei32/aitalked-server; ttsVoice).")
            // Any text is kept as written: a list check would put back "voicevox" over a value spelled a little differently.
            .define("ttsApi", "voicevox", value -> value instanceof String);
    private static final ModConfigSpec.ConfigValue<String> URL = BUILDER
            .comment("Base URL of the engine, e.g. http://127.0.0.1:50021 (VOICEVOX), http://127.0.0.1:8000 (TTS Media Server)",
                    "or the address the aitalked server listens on.",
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
            .comment("tts_media_server: the plugin's speaker name (GET /api/speakers). aitalked: the voice id (GET /api/voices).",
                    "Empty turns text to speech off for both.")
            .define("ttsVoice", "");
    private static final ModConfigSpec.ConfigValue<String> STYLE = BUILDER
            .comment("tts_media_server: the speaker's style (GET /api/styles); empty for its default.")
            .define("ttsStyle", "");
    private static final ModConfigSpec SPEC = BUILDER.build();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "CRT TTS");
        thread.setDaemon(true);
        return thread;
    });
    private static final Map<String, CompletableFuture<Optional<AudioClip>>> RUNNING = new ConcurrentHashMap<>();

    /** Makes a WAV from text; replaced in tests. */
    interface Engine {
        byte[] speak(String text) throws IOException;
    }

    static volatile Engine engine = text -> switch (api(API.get())) {
        case MEDIA_SERVER -> TtsMediaServerClient.synthesize(URL.get().trim(), PASSWORD.get(), PLUGIN.get().trim(), VOICE.get().trim(),
                STYLE.get().trim(), text);
        case AITALKED -> AitalkedClient.synthesize(URL.get().trim(), VOICE.get().trim(), text);
        default -> VoicevoxClient.synthesize(URL.get().trim(), SPEAKER.get(), text);
    };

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

    private static final String FILE = net.createtraincontrol.registry.LegacyIds.PREVIOUS + "-tts.toml";

    /** The last failure of each sentence (by key) that could not be made, until it is made. */
    private static final Map<String, TtsFailure> FAILURES = new ConcurrentHashMap<>();

    public static ModConfigSpec spec() {
        return SPEC;
    }

    /** The settings changed while the game runs: earlier failures no longer say why it fails now. */
    public static void reloaded() {
        FAILURES.clear();
    }

    /** Why {@code text} could not be made the last time it was asked for; empty if it was not asked for or was made. */
    public static Optional<TtsFailure> failure(String text) {
        String clean = clean(text);
        return clean.isEmpty() ? Optional.empty() : Optional.ofNullable(FAILURES.get(key(clean)));
    }

    /** Why text to speech is off (which setting is missing); empty when it is on. */
    public static Optional<TtsFailure> disabled() {
        if (URL.get().isBlank()) {
            return Optional.of(new TtsFailure("no_url", FILE));
        }
        if (mediaServer() && PLUGIN.get().isBlank()) {
            return Optional.of(new TtsFailure("no_plugin", FILE));
        }
        if ((mediaServer() || aitalked()) && VOICE.get().isBlank()) {
            return Optional.of(new TtsFailure("no_voice", FILE));
        }
        return Optional.empty();
    }

    public static boolean enabled() {
        return disabled().isEmpty();
    }

    private static boolean mediaServer() {
        return api(API.get()).equals(MEDIA_SERVER);
    }

    private static boolean aitalked() {
        return api(API.get()).equals(AITALKED);
    }

    /** Whether ttsApi names a TTS Media Server, by any case and with or without "_", "-" or spaces. */
    static boolean mediaServer(String api) {
        return api(api).equals(MEDIA_SERVER);
    }

    /** The engine ttsApi names, read by any case and with or without "_", "-" or spaces; VOICEVOX for anything else. */
    static String api(String api) {
        return switch (api.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "")) {
            case "ttsmediaserver", "mediaserver" -> MEDIA_SERVER;
            case "aitalked", "aitalkedserver" -> AITALKED;
            default -> "voicevox";
        };
    }

    /** What the engine reads of {@code text}: control characters out, cut to {@link #MAX_CHARS}. */
    public static String clean(String text) {
        String clean = text == null ? "" : text.replaceAll("\\p{Cntrl}", " ").strip();
        return clean.length() > MAX_CHARS ? clean.substring(0, MAX_CHARS) : clean;
    }

    static String key(String text) {
        String voice = switch (api(API.get())) {
            case MEDIA_SERVER -> MEDIA_SERVER + "\n" + PLUGIN.get().trim() + "\n" + VOICE.get().trim() + "\n" + STYLE.get().trim();
            case AITALKED -> AITALKED + "\n" + VOICE.get().trim();
            default -> String.valueOf(SPEAKER.get());
        };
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
                String id = Files.readString(file, StandardCharsets.UTF_8).lines().findFirst().orElse("").strip();
                Optional<AudioClip> clip = ServerAudio.clip(server, id);
                clip.ifPresent(found -> USED.put(key(clean), now(server)));
                return clip;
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
                AudioClip clip;
                try {
                    clip = AudioStore.put(server, "tts: " + clean, wav);
                } catch (IOException e) {
                    throw TtsFailure.of(e, URL.get().trim());
                }
                Path file = index(server, key);
                Files.createDirectories(file.getParent());
                Files.writeString(file, clip.id() + "\n" + clean, StandardCharsets.UTF_8);
                USED.put(key, now(server));
                server.execute(() -> ServerAudio.sendCatalog(server));
                FAILURES.remove(key);
                return Optional.of(clip);
            } catch (IOException | RuntimeException e) {
                TtsFailure failure = TtsFailure.of(e, URL.get().trim());
                FAILURES.put(key, failure);
                LogUtils.getLogger().warn("Text to speech failed for \"{}\": {}", clean, failure.getMessage());
                return Optional.<AudioClip>empty();
            } finally {
                RUNNING.remove(key);
            }
        }, WORKER));
    }

    /** Game ticks a made sentence is kept without being used, if the broadcasts can still say it: 7 days of play. */
    static final long KEEP_TICKS = 7L * 24 * 60 * 60 * 20;
    /** Game ticks a made sentence is kept without being used once no broadcast can say it any more: 10 minutes. */
    static final long UNWANTED_TICKS = 10 * 60 * 20;
    private static final String USED_FILE = "used.txt";
    /** When each made sentence (by key) was last played or made, in game ticks of the overworld. */
    static final Map<String, Long> USED = new ConcurrentHashMap<>();

    private static long now(MinecraftServer server) {
        return server.overworld().getGameTime();
    }

    /** Forgets the use times of an earlier world; the next {@link #sweep} reads this world's. */
    public static void started(MinecraftServer server) {
        USED.clear();
        WORKER.execute(() -> {
            try {
                Path file = AudioStore.folder(server).resolve("tts").resolve(USED_FILE);
                if (Files.isRegularFile(file)) {
                    for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                        String[] cells = line.split(" ");
                        if (cells.length == 2) {
                            USED.putIfAbsent(cells[0], Long.parseLong(cells[1]));
                        }
                    }
                }
            } catch (IOException | NumberFormatException e) {
                LogUtils.getLogger().warn("Could not read the text to speech use times: {}", e.toString());
            }
        });
    }

    /**
     * Deletes the made sentences that are not used: those {@code wanted} rejects after {@link #UNWANTED_TICKS} without
     * use, and any after {@link #KEEP_TICKS}. Files in {@code keep} (picked by hand as recordings) stay. Runs on the
     * engine's thread, so it never races a sentence being made.
     */
    public static void sweep(MinecraftServer server, java.util.function.Predicate<String> wanted, java.util.Set<String> keep) {
        long now = now(server);
        WORKER.execute(() -> {
            Path folder = AudioStore.folder(server).resolve("tts");
            if (!Files.isDirectory(folder)) {
                return;
            }
            int deleted = 0;
            java.util.Set<String> present = new java.util.HashSet<>();
            try (var files = Files.list(folder)) {
                for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".id")).toList()) {
                    String key = file.getFileName().toString().replace(".id", "");
                    List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                    String id = lines.isEmpty() ? "" : lines.getFirst().strip();
                    String text = lines.size() > 1 ? lines.get(1) : textOf(server, id);
                    long idle = now - USED.computeIfAbsent(key, k -> now);
                    if (!keep.contains(id) && (idle > KEEP_TICKS || idle > UNWANTED_TICKS && text != null && !wanted.test(text))) {
                        AudioStore.delete(server, id);
                        Files.deleteIfExists(file);
                        deleted++;
                    } else {
                        present.add(key);
                    }
                }
                USED.keySet().retainAll(present);
                StringBuilder out = new StringBuilder();
                USED.forEach((key, tick) -> out.append(key).append(' ').append(tick).append('\n'));
                Files.writeString(folder.resolve(USED_FILE), out, StandardCharsets.UTF_8);
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().warn("Could not clean the text to speech files: {}", e.toString());
            }
            if (deleted > 0) {
                LogUtils.getLogger().info("Deleted {} unused text to speech files", deleted);
                server.execute(() -> ServerAudio.sendCatalog(server));
            }
        });
    }

    /** The text of a file made before 0.1.57 (whose index lacks it), from its name; null if the name was cut short. */
    private static String textOf(MinecraftServer server, String id) {
        return AudioStore.find(server, id).map(AudioClip::name)
                .filter(name -> name.startsWith("tts: ") && name.length() < AudioStore.MAX_NAME_LENGTH)
                .map(name -> name.substring(5)).orElse(null);
    }
}
