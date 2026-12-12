package net.createtraincontrol.client;

import net.createmod.ponder.foundation.ui.PonderUI;
import net.createtraincontrol.CreateTrainControl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import org.lwjgl.glfw.GLFW;
import org.slf4j.LoggerFactory;

/**
 * Developer check, active only with -Dcreatetraincontrol.clientCheck=true (gradle -PtrainCheck, -PrailwayWorld, -PcabCheck,
 * -PsoundCheck ...). It makes a flat creative world, builds the train test layout and keeps it running; 8 and 9 open the train ponders
 * and 0 restarts the sound check.
 */
public final class RailwayClientCheck {
    private static int phase, ticks;

    private RailwayClientCheck() { }

    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        try {
            step(mc);
        } catch (RuntimeException failure) {
            LoggerFactory.getLogger(RailwayClientCheck.class).error("CLIENT CHECK FAILED", failure);
            phase = -1;
            mc.stop();
        }
    }

    public static void key(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS) {
            return;
        }
        if (Boolean.getBoolean("createtraincontrol.soundCheck") && event.getKey() == GLFW.GLFW_KEY_0) {
            net.createtraincontrol.client.sound.SoundClientCheck.restart();
        }
        if (Boolean.getBoolean("createtraincontrol.trainCheck") && event.getKey() == GLFW.GLFW_KEY_8) {
            Minecraft.getInstance().setScreen(PonderUI.of(CreateTrainControl.location(Boolean.getBoolean("createtraincontrol.cabCheck") ? "train_monitor" : "underfloor_igbt_vvvf")));
        }
        if (Boolean.getBoolean("createtraincontrol.trainCheck") && event.getKey() == GLFW.GLFW_KEY_9) {
            var ui = PonderUI.of(CreateTrainControl.location("underfloor_diesel_engine"));
            Minecraft.getInstance().setScreen(ui);
            ui.seekToTime(Boolean.getBoolean("createtraincontrol.soundCheck") ? 790 : 450);
        }
        if (Boolean.getBoolean("createtraincontrol.sicCheck") && event.getKey() == GLFW.GLFW_KEY_4) {
            var ui = PonderUI.of(CreateTrainControl.location("underfloor_sic_vvvf"));
            Minecraft.getInstance().setScreen(ui);
            ui.seekToTime(290);
        }
    }

    private static void step(Minecraft mc) {
        if (!Boolean.getBoolean("createtraincontrol.trainCheck")) {
            return;
        }
        boolean railwayWorld = Boolean.getBoolean("createtraincontrol.railwayWorld");
        if (phase >= 2) {
            if (railwayWorld && mc.getSingleplayerServer() != null && !mc.isPaused()) {
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    RailwayTestWorld.tick(server.overworld());
                    if (Boolean.getBoolean("createtraincontrol.cabCheck")) {
                        TrainCabClientCheck.tick(server.overworld());
                    }
                });
            }
            return;
        }
        if (phase == 0 && mc.screen instanceof TitleScreen && mc.level == null && mc.getOverlay() == null && ++ticks > 100) {
            phase = 1;
            ticks = 0;
            String version = Boolean.getBoolean("createtraincontrol.longRailwayWorld") ? LongDistanceRailwayWorld.VERSION
                : Boolean.getBoolean("createtraincontrol.capacityCheck") ? "0.16.0" : Boolean.getBoolean("createtraincontrol.cabCheck") ? "0.14.0" : "0.13.0";
            mc.createWorldOpenFlows().createFreshLevel(railwayWorld ? "ctcs-railway-test-" + version : "ctcs-train-check-" + System.currentTimeMillis(),
                new LevelSettings(railwayWorld ? "CTCS Railway Test " + version : "Train check", GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                    new GameRules(), WorldDataConfiguration.DEFAULT),
                new WorldOptions(42L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
        } else if (phase == 1 && mc.level != null && mc.player != null && mc.getOverlay() == null && ++ticks > 100) {
            phase = 2;
            ticks = 0;
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                ServerLevel level = server.overworld();
                var source = server.createCommandSourceStack().withSuppressedOutput();
                server.getCommands().performPrefixedCommand(source, "time set noon");
                server.getCommands().performPrefixedCommand(source, "tp @a 8.5 -57 0.5 35 -8");
                if (railwayWorld) {
                    RailwayTestWorld.build(level);
                } else {
                    TrainClientCheck.build(level);
                    server.getCommands().performPrefixedCommand(source, "tp @a 4 -60 3 0 15");
                }
            });
        }
    }
}
