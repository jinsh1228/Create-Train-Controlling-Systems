package net.createtraincontrol.client;

import net.createtraincontrol.CreateTrainControl;

import net.createtraincontrol.client.mascon.MasconHud;
import net.createtraincontrol.train.MasconClientConfig;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.lwjgl.glfw.GLFW;
import org.slf4j.LoggerFactory;

/**
 * Developer check, active only with -Dcreatetraincontrol.hudCheck=true (Gradle: -PhudCheck). It makes a flat world, draws the driving HUD
 * from fixed sample readings instead of a driven train, photographs each sample with the real renderer, logs how long repainting
 * takes, draws the rows, stop position bar and signal for what lies ahead from the same samples, photographs the flashing next limit of the first sample half a flash apart, plays each recorded handle sound once and logs whether the sound engine accepted it, and quits. It covers painting, scaling
 * and playback only; the readings a real train sends and the key handling are not exercised.
 * With -Dcreatetraincontrol.handlePack=name (Gradle: -PhandlePack=name) it first enables run/resourcepacks/name for this session and
 * logs which pack each handle sound is read from.
 */
public final class MasconHudCheck {
    /** Ticks each sample stays up: shown at 1, timing restarted at 30, photographed at 50. */
    private static final int SLOT = 60;

    private record Sample(String name, String language, int width, int height, int guiScale, String time, double speed, double limit,
            int notch, int reverser, double voltage, double watts, double regeneration, String device, boolean waiting, double pattern, int ats,
            String station, double distance, double here, double next, double grade, int signal, double signalDistance, boolean effects,
            double mainReservoir, double brakeCylinder, boolean compressor) { }

    private static final Sample[] SAMPLES = {
        // ATS braking toward a 45 km/h section: the marker shows the pattern, not the drive's 100 km/h.
        new Sample("brake", "ja_jp", 1280, 720, 2, "noon", 75, 100, -3, 1, 3000, 20_000, 180_000, "keyboard", false, 68.4, 2,
            "東京", 333, 75, 45, -.2, 1, 160, false, 820, 400, false),
        // A long station name shrinks to its row; a yellow signal.
        new Sample("power", "ja_jp", 1920, 1080, 3, "midnight", 132, 260, 5, 1, 29_800, 620_000, 0, "zuiki", false, Double.POSITIVE_INFINITY, 1,
            "新宿三丁目西口", 1820, Double.POSITIVE_INFINITY, 65, 3.4, 2, 84, false, 600, 0, true),
        // Nothing ahead: the rows stay up with their figures blank, and neither the bar nor a signal shows.
        new Sample("emergency", "ja_jp", 1920, 1080, 3, "noon", 48, 120, -9, -1, Double.NaN, Double.NaN, Double.NaN, "disconnected", true, Double.POSITIVE_INFINITY, 0,
            "", Double.NaN, Double.POSITIVE_INFINITY, Double.NaN, 0, 0, Double.NaN, false, Double.NaN, Double.NaN, false),
        // Stopped inside the tolerance at a red signal, with status effects pushing the rows down.
        new Sample("neutral", "ja_jp", 1920, 1080, 4, "noon", 0, 120, 0, 1, 1500, 12_000, 0, "neutral_required", false, 45, 1,
            "東京", .8, 45, Double.NaN, 0, 3, 12, true, 780, 0, true),
        // ATS cut out by the driver: the lamp is amber.
        new Sample("small", "ja_jp", 1280, 720, 3, "noon", 75, 100, -3, 1, 3000, 20_000, 180_000, "keyboard", false, Double.POSITIVE_INFINITY, 3,
            "東京", 6.2, 75, 45, -12.5, 1, 40, false, 700, 210, false),
        // The speed swings on every frame here, so each permitted repaint happens and its cost is measured.
        new Sample("sweep", "ja_jp", 1920, 1080, 3, "noon", 80, 120, 2, 1, 3000, 300_000, 0, "keyboard", false, Double.POSITIVE_INFINITY, 0,
            "東京", -6, 120, Double.POSITIVE_INFINITY, 0, 4, 30, false, 850, 120, false),
        new Sample("english", "en_us", 1280, 720, 2, "noon", 88, 100, 3, 1, 3000, 410_000, 0, "disconnected", false, Double.POSITIVE_INFINITY, 1,
            "Shinjuku-sanchome West Exit", 12.4, 45, 65, 12.5, 1, 250, false, 880, 0, false)
    };
    private static int ticks;
    private static int originalScale = -1;
    private static double originalHudScale;
    private static int repaints;
    private static long repaintNanos;
    private static long slowest;
    private static volatile Sample shown;
    private static net.minecraft.client.resources.sounds.SoundInstance playing;
    private static boolean packEnabled;

    private MasconHudCheck() { }

    public static void render(GuiGraphics graphics, DeltaTracker delta) {
        Sample sample = shown;
        if (sample == null || Minecraft.getInstance().options.hideGui) {
            return;
        }
        long start = System.nanoTime();
        double speed = sample.name().equals("sweep") ? 80 + 60 * Math.sin(start / 5e8) : sample.speed();
        MasconHud.draw(graphics, speed, sample.limit(), sample.pattern(), sample.ats(), sample.notch(), sample.reverser(), sample.voltage(), sample.watts(),
            sample.regeneration(), sample.device(), sample.waiting(), sample.mainReservoir(), sample.brakeCylinder(), sample.compressor());
        MasconHud.ahead(graphics, sample.station(), sample.distance(), sample.here(), sample.next(), sample.name().equals("brake") ? 1 : Double.NaN, sample.grade(), sample.signal(), sample.signalDistance());
        long spent = System.nanoTime() - start;
        // Drawing the cached texture takes microseconds; anything longer painted it again.
        if (spent > 200_000) {
            repaints++;
            repaintNanos += spent;
            slowest = Math.max(slowest, spent);
        }
    }

    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (originalScale < 0) {
            if (mc.screen instanceof TitleScreen && mc.level == null && mc.getOverlay() == null && ++ticks > 100) {
                ticks = 0;
                originalScale = mc.options.guiScale().get();
                // The photographs show the default size, whatever this run directory's saved setting is.
                originalHudScale = MasconClientConfig.HUD_SCALE.get();
                MasconClientConfig.HUD_SCALE.set(1d);
                mc.createWorldOpenFlows().createFreshLevel("hud-check-" + System.currentTimeMillis(),
                    new LevelSettings("HUD check", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                    new WorldOptions(42L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            }
            return;
        }
        // A resource reload after a language change shows an overlay; the count resumes when it has gone.
        if (mc.level == null || mc.player == null || mc.getOverlay() != null || mc.getSingleplayerServer() == null) {
            return;
        }
        int step = ++ticks - 200;
        if (step < 0) {
            return;
        }
        // File names under sounds/train: every handle sound, then the ATS bell.
        var sounds = new java.util.ArrayList<>(net.createtraincontrol.registry.CTTrains.HANDLE.keySet().stream().sorted().map(name -> "handle/" + name).toList());
        sounds.add("ats_bell");
        int beat = step - SLOT * SAMPLES.length;
        String pack = System.getProperty("createtraincontrol.handlePack");
        if (beat == 0 && pack != null && !packEnabled) {
            // Only this session's selection changes; the saved options keep the user's packs. The reload shows an overlay, and
            // this beat runs again once it has gone.
            packEnabled = true;
            ticks--;
            var repository = mc.getResourcePackRepository();
            repository.reload();
            var selected = new java.util.ArrayList<>(repository.getSelectedIds());
            selected.add("file/" + pack);
            repository.setSelected(selected);
            mc.reloadResourcePacks();
            return;
        }
        if (beat >= 0 && beat / 30 < sounds.size()) {
            // One sound every 1.5 s, checked two ticks after it starts; the shortest file lasts 0.28 s.
            String name = sounds.get(beat / 30);
            if (beat % 30 == 0) {
                playing = net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.get(
                    CreateTrainControl.location(name.replace('/', '_'))), 1, .7f);
                mc.getSoundManager().play(playing);
            } else if (beat % 30 == 2) {
                String source = mc.getResourceManager().getResource(CreateTrainControl.location("sounds/train/" + name + ".ogg"))
                    .map(resource -> resource.sourcePackId()).orElse("missing");
                LoggerFactory.getLogger(MasconHudCheck.class).info("CAB SOUND {}: {} from {}", name,
                    mc.getSoundManager().isActive(playing) ? "playing" : "NOT PLAYING", source);
            }
            return;
        }
        if (step / SLOT >= SAMPLES.length) {
            mc.options.guiScale().set(originalScale);
            MasconClientConfig.HUD_SCALE.set(originalHudScale);
            mc.stop();
            return;
        }
        Sample sample = SAMPLES[step / SLOT];
        if (step % SLOT == 0) {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                for (String command : new String[] {"gamerule doDaylightCycle false", "weather clear", "time set " + sample.time(),
                    sample.effects() ? "effect give @a minecraft:slowness 600 0 false" : "effect clear @a"}) {
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
                }
            });
            GLFW.glfwSetWindowSize(mc.getWindow().getWindow(), sample.width(), sample.height());
            mc.options.guiScale().set(sample.guiScale());
            mc.resizeDisplay();
            if (!mc.getLanguageManager().getSelected().equals(sample.language())) {
                // Only this session's language manager changes; the saved option keeps the user's language.
                mc.getLanguageManager().setSelected(sample.language());
                mc.reloadResourcePacks();
            }
        } else if (step % SLOT == 1) {
            shown = sample;
        } else if (step % SLOT == 30) {
            mc.gui.getChat().clearMessages(true);
            mc.getToasts().clear();
            repaints = 0;
            repaintNanos = 0;
            slowest = 0;
        } else if (step % SLOT == 40 && sample.name().equals("brake")) {
            // Half a flash before the photograph below, so the two show the next limit once lit and once blank.
            Screenshot.grab(mc.gameDirectory, "mascon-hud-" + sample.name() + "-flash.png", mc.getMainRenderTarget(), message -> { });
        } else if (step % SLOT == 50) {
            Screenshot.grab(mc.gameDirectory, "mascon-hud-" + sample.name() + ".png", mc.getMainRenderTarget(), message -> { });
            LoggerFactory.getLogger(MasconHudCheck.class).info("HUD CHECK {}: window {}x{}, GUI scale {}, {} repaints in 1 s, mean {} ms, slowest {} ms",
                sample.name(), mc.getWindow().getWidth(), mc.getWindow().getHeight(), mc.getWindow().getGuiScale(), repaints,
                repaints == 0 ? 0 : repaintNanos / 1e6 / repaints, slowest / 1e6);
        }
    }
}
