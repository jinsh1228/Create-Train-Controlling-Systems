package net.createtraincontrol.client;

import net.createtraincontrol.train.dispatch.DispatchTestWorld;
import net.minecraft.client.Minecraft;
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

/**
 * Explicit {@code -PdispatchTestWorld} fixture: from the title screen, creates the flat creative save that
 * {@link DispatchTestWorld} builds and verifies, then closes the game, which saves it. Never installed by ordinary play.
 */
public final class DispatchTestWorldClient {
    private static boolean requested;
    private static int waited;

    private DispatchTestWorldClient() { }

    private static int shot = -1, shotTicks;

    /**
     * {@code -PdispatchTestWorldShot}: opens a copy of the saved world, photographs each control room once its boards
     * have been redrawn after loading, then closes the game.
     */
    public static void shot(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        // A save with mod settings asks once whether to load experimental settings: load it without a backup.
        if (mc.screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen confirm) {
            var buttons = confirm.children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.Button)
                .map(child -> (net.minecraft.client.gui.components.Button) child).toList();
            if (buttons.size() >= 2) {
                buttons.get(1).onPress();
            }
            return;
        }
        var server = mc.getSingleplayerServer();
        if (mc.level == null || mc.player == null || server == null || mc.getOverlay() != null) {
            return;
        }
        String[][] views = {{"tp @a 211 -58 -41.5 180 4", "dispatch-world-main.png"}, {"tp @a 254 -58.3 -43 180 4", "dispatch-world-izumi.png"}};
        if (shot < 0) {
            shot = 0;
            shotTicks = 0;
        }
        if (shot >= views.length) {
            mc.stop();
            return;
        }
        if (shotTicks == 0) {
            String command = views[shot][0];
            server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command));
        }
        mc.options.hideGui = true;
        if (++shotTicks < 400) {
            return;
        }
        net.minecraft.client.Screenshot.grab(mc.gameDirectory, views[shot][1], mc.getMainRenderTarget(), message -> { });
        shot++;
        shotTicks = 0;
    }

    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!requested && mc.level == null && mc.screen instanceof TitleScreen && mc.getOverlay() == null && ++waited > 40) {
            requested = true;
            mc.createWorldOpenFlows().createFreshLevel(DispatchTestWorld.WORLD,
                new LevelSettings("CFS 運行管理テスト " + DispatchTestWorld.VERSION, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                    new GameRules(), WorldDataConfiguration.DEFAULT),
                new WorldOptions(42L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                mc.screen);
            return;
        }
        if (DispatchTestWorld.done() && mc.level != null) {
            mc.stop();
        }
    }
}
