package net.createtraincontrol.train.dispatch.client;

import net.createtraincontrol.CreateTrainControl;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;

import net.createtraincontrol.train.dispatch.DispatchLayout;
import net.createtraincontrol.train.dispatch.DispatchPanel;
import net.createtraincontrol.train.dispatch.DispatchPanel.Protection;
import net.createtraincontrol.train.dispatch.DispatchPanel.Stop;
import net.createtraincontrol.train.dispatch.DispatchPanel.Train;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.lwjgl.opengl.GL11;

/**
 * Explicit {@code -PdispatchBoardCheck} fixture: from the title screen, draws sample dispatch boards of several sizes
 * through the train LCD's HTML renderer, saves each frame to {@code screenshots/dispatch-*.png} and quits. Never
 * installed by ordinary gameplay. Station names, trains and numbers are examples.
 */
public final class DispatchBoardCheck {
    private record Sample(String name, int width, int height, DispatchLayout.View view, DispatchPanel panel) {}

    private static List<Sample> samples;
    private static int index, waited;

    private DispatchBoardCheck() { }

    /** Ponder shots: the scene time to seek to, then how long to let it play before the screenshot. */
    private static final int[][] PONDER = {{540, 60}, {820, 60}, {1110, 60}, {1420, 60}};
    private static final String[] PONDER_NAMES = {"ponder", "ponder-protection", "ponder-services", "ponder-single-track"};
    private static int ponder = -1, ponderTicks, worldTicks;
    private static int planTicks;
    /** A type with its LCD colour and an orange LED colour set, calling at three stations. */
    private static final String PLAN_SAMPLE = """
        {"routeId":"r","route":"本線","revision":1,"stations":[],"trains":[],"tracks":[],
         "known":{"a":{"name":"梅田","label":"梅田 1番線"},"b":{"name":"十三","label":"十三 2番線"},"c":{"name":"三宮","label":"三宮 3番線"}},
         "plans":[{"id":"p","name":"特急","destination":"","color":"ffd400","ledColor":16751130,"priority":"1",
                   "stops":["a","b","c"],"turnbacks":[0,2],"assigned":[]}]}""";
    private static boolean worldRequested;

    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (ponder >= 0) {
            // Ponder needs a world: a throwaway flat one, as in the other client checks.
            if (mc.level == null) {
                if (mc.screen instanceof TitleScreen && mc.getOverlay() == null && !worldRequested) {
                    worldRequested = true;
                    mc.createWorldOpenFlows().createFreshLevel("dispatch-board-check-" + System.currentTimeMillis(),
                        new net.minecraft.world.level.LevelSettings("Dispatch board check", net.minecraft.world.level.GameType.CREATIVE, false,
                            net.minecraft.world.Difficulty.PEACEFUL, true, new net.minecraft.world.level.GameRules(),
                            net.minecraft.world.level.WorldDataConfiguration.DEFAULT),
                        new net.minecraft.world.level.levelgen.WorldOptions(42L, false, false),
                        access -> access.registryOrThrow(net.minecraft.core.registries.Registries.WORLD_PRESET)
                            .getHolderOrThrow(net.minecraft.world.level.levelgen.presets.WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
                }
                return;
            }
            if (mc.player == null || mc.getOverlay() != null || ++worldTicks < 100) {
                return;
            }
            ponder(mc);
            return;
        }
        if (!(mc.screen instanceof TitleScreen)) {
            return;
        }
        if (samples == null) {
            var monitor = DispatchLayout.View.MONITOR;
            var operation = DispatchLayout.View.OPERATION;
            samples = List.of(
                new Sample("monitor-closed-block", 14, 4, monitor, DispatchPanel.diagramExample(false, false, true)),
                new Sample("monitor", 14, 4, monitor, hakone(2, -1, false, false)),
                new Sample("monitor-diagram", 14, 4, monitor, DispatchPanel.diagramExample(false, false)),
                new Sample("monitor-diagram-selected", 9, 3, monitor, DispatchPanel.diagramExample(true, true)),
                new Sample("monitor-diagram-minimum", 6, 2, monitor, DispatchPanel.diagramExample(false, false)),
                new Sample("operation", 16, 4, operation, hakone(3, -1, false, false)),
                new Sample("monitor-minimum", 6, 2, monitor, hakone(-1, -1, false, false)),
                new Sample("operation-minimum", 5, 2, operation, hakone(5, -1, false, false)),
                new Sample("operation-station", 10, 3, operation, hakone(-1, 1, true, false)),
                new Sample("monitor-stopped", 9, 3, monitor, hakone(-1, -1, false, true)),
                new Sample("operation-services", 8, 3, operation, DispatchPanel.serviceExample()),
                new Sample("small", 4, 2, monitor, hakone(-1, -1, false, false)));
        }
        if (index >= samples.size()) {
            ponder = 0;
            return;
        }
        var sample = samples.get(index);
        var layout = new DispatchLayout(sample.panel(), sample.width(), sample.height(), sample.view());
        String list = DispatchBoardRenderer.displayList(layout, true);
        var texture = DispatchBoardRenderer.texture("dispatch/check/" + sample.name(), list, sample.width(), sample.height(), 3);
        // Let the uploaded frame settle for a few ticks before reading it back.
        if (texture == null || ++waited < 5) {
            if (waited > 600) {
                throw new IllegalStateException("No HTML frame for dispatch board " + sample.name());
            }
            return;
        }
        mc.getTextureManager().getTexture(texture).bind();
        int w = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int h = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
        try (var image = new NativeImage(w, h, false)) {
            image.downloadTexture(0, false);
            var file = new File(mc.gameDirectory, "screenshots/dispatch-" + sample.name() + ".png");
            file.getParentFile().mkdirs();
            image.writeToFile(file);
            java.nio.file.Files.writeString(new File(mc.gameDirectory, "screenshots/dispatch-" + sample.name() + ".json").toPath(), list);
            LogUtils.getLogger().info("CTCS dispatch board {} ({} x {} panels) saved as {} x {} px", sample.name(), sample.width(),
                sample.height(), w, h);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
        index++;
        waited = 0;
    }

    /** Opens the dispatch Ponder scene at each shot's time and saves the window once the board has been drawn. */
    private static void ponder(Minecraft mc) {
        if (ponder >= PONDER.length && ++planTicks < 60) {
            if (planTicks == 1) {
                // the stopping-order tab of the dispatch plans, with a type's LCD and LED colours set
                DispatchPlanScreen.accept(new net.createtraincontrol.train.dispatch.DispatchPlanPayload.View(net.minecraft.core.BlockPos.ZERO,
                    PLAN_SAMPLE, net.createtraincontrol.train.dispatch.DispatchPlanPayload.Status.OPEN));
            }
            if (planTicks == 59) {
                net.minecraft.client.Screenshot.grab(mc.gameDirectory, "dispatch-plan-colors.png", mc.getMainRenderTarget(), message -> { });
            }
            return;
        }
        if (ponder >= PONDER.length) {
            LogUtils.getLogger().info("CTCS DISPATCH BOARD CHECK PASSED: {} boards and {} Ponder shots saved", samples.size(), PONDER.length);
            mc.stop();
            return;
        }
        if (ponderTicks == 0) {
            var ui = net.createmod.ponder.foundation.ui.PonderUI.of(CreateTrainControl.location("rail_dispatch_computer"));
            mc.setScreen(ui);
            ui.seekToTime(PONDER[ponder][0]);
        }
        if (++ponderTicks < PONDER[ponder][1]) {
            return;
        }
        net.minecraft.client.Screenshot.grab(mc.gameDirectory, "dispatch-" + PONDER_NAMES[ponder] + ".png", mc.getMainRenderTarget(), message -> { });
        LogUtils.getLogger().info("CTCS dispatch Ponder shot {} saved", PONDER_NAMES[ponder]);
        ponder++;
        ponderTicks = 0;
    }

    /**
     * An out-and-back mountain line of 12 stations with seven trains in every state.
     *
     * @param train the selected train, or -1
     * @param stop the selected stop, or -1
     */
    private static DispatchPanel hakone(int train, int stop, boolean confirm, boolean stopped) {
        String[] names = {"小田原", "箱根湯本", "塔ノ沢", "大平台", "宮ノ下", "小涌谷", "彫刻の森", "強羅", "早雲山", "大涌谷", "姥子", "桃源台"};
        long[] gaps = {-1, 118, 124, 131, 96, 122, 140, 117, 121, 119, 126, 120, 115, 123, 129, 101, 118, 120, 133, 121, 119, 125};
        var stops = new ArrayList<Stop>();
        for (int i = 0; i < 22; i++) {
            int column = i <= 11 ? i : 22 - i;
            stops.add(new Stop(names[column], names[column], gaps[i], i == 1 ? 35 : -1, i == stop));
        }
        var trains = new ArrayList<Train>();
        trains.add(new Train("強羅", 1.3f, "running", "240, 72, 0", 68, "塔ノ沢", false, 24, 0, false, true, train == 0,
            new Protection(Protection.ATS_READY, 75, 45, 1, 96, false), 3));
        trains.add(new Train("強羅", 4, "station", "520, 140, 0", 0, "宮ノ下", true, 18, 0, false, true, train == 1, Protection.NONE, 3));
        trains.add(new Train("小田原", 16.6f, "signal", "880, 160, 0", 0, "小涌谷", false, 40, 75, false, true, train == 2,
            new Protection(Protection.ATS_READY, 40, Protection.LIFTED, 3, 12, true), 3));
        trains.add(new Train("小田原", 19, "waiting", "300, 96, 0", 0, "大平台", true, 47, 0, false, true, train == 3, Protection.NONE, 2));
        trains.add(new Train("桃源台", 9.4f, "running", "1400, 190, 0", 54, "大涌谷", false, 31, 0, false, true, train == 4,
            new Protection(Protection.ATS_ABSENT, -2, -2, 1, 140, false), 4));
        trains.add(new Train("小田原", 13, "held", "1290, 210, 0", 0, "姥子", true, -1, 0, true, true, train == 5,
            new Protection(Protection.ATS_READY, -1, -2, 3, 18, false), 4));
        trains.add(new Train("", DispatchPanel.OFF_MAP, "outside", "", 0, "", false, -1, 0, false, false, train == 6));
        return new DispatchPanel("箱根登山線", 0xe8443a, stopped ? "stopping" : "running", "15:42", true, 120, true, stopped, confirm, 0, 1, 0, 20,
            List.copyOf(stops), List.copyOf(trains));
    }
}
