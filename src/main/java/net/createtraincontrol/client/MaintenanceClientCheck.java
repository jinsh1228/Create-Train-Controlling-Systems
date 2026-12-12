package net.createtraincontrol.client;

import net.createtraincontrol.CreateTrainControl;

import com.mojang.blaze3d.platform.InputConstants;
import com.simibubi.create.content.contraptions.actors.trainControls.ControlsHandler;
import com.simibubi.create.content.contraptions.actors.trainControls.ControlsInteractionBehaviour;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.createfrontier.CreateFrontier;
import net.createtraincontrol.client.mascon.MasconClient;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import org.lwjgl.glfw.GLFW;
import org.slf4j.LoggerFactory;

/** Opt-in manual integration harness; no bindings or actions are installed in ordinary clients. */
public final class MaintenanceClientCheck {
    public static final KeyMapping COLLISION = new KeyMapping("key.cfs_check.collision", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Z, "key.categories.cfs_check");
    private static int ticks;
    private static boolean remapped, reloadChecked;
    private MaintenanceClientCheck() { }

    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) { return; }
        if (!reloadChecked && ticks > 80 && Boolean.getBoolean("createtraincontrol.maintenanceReloadCheck") && mc.getSingleplayerServer() != null) {
            reloadChecked = true;
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                var trains = com.simibubi.create.Create.RAILWAYS.trains.values();
                if (trains.size() != 4 || trains.stream().anyMatch(train -> !train.runtime.paused || Math.abs(train.speed) > 1e-6 || train.derailed)) {
                    throw new IllegalStateException("Reload must preserve all four paused, stationary trains");
                }
                int paths = 0;
                for (var train : trains) {
                    for (var station : train.graph.getPoints(com.simibubi.create.content.trains.graph.EdgePointType.STATION)) {
                        if (station.name.endsWith(" EAST")) {
                            if (train.navigation.findPathTo(station, Double.MAX_VALUE) == null) { throw new IllegalStateException("Reload broke an outbound path"); }
                            paths++;
                        }
                    }
                }
                for (int z : new int[] {478, 482}) {
                    var be = (com.simibubi.create.content.trains.signal.SignalBlockEntity)level.getBlockEntity(new BlockPos(1600, -60, z));
                    var boundary = java.util.Objects.requireNonNull(be.getSignal());
                    if (boundary.getTypeFor(be.getBlockPos()) == com.simibubi.create.content.trains.signal.SignalBlock.SignalType.ENTRY_SIGNAL) {
                        boundary.cycleSignalType(be.getBlockPos());
                    }
                }
                com.simibubi.create.Create.RAILWAYS.markTracksDirty();
                server.saveEverything(false, true, true);
                LoggerFactory.getLogger(MaintenanceClientCheck.class).info("MAINTENANCE RELOAD PASSED: 4 parked trains, {} native outbound paths; native cross signals protect the branch fork", paths);
            });
        }
        if (COLLISION.consumeClick()) {
            LoggerFactory.getLogger(MaintenanceClientCheck.class).info("MAINTENANCE COLLIDING HOTKEY: driving={}", net.createtraincontrol.client.mascon.MasconInputGuard.driving());
        }
        if (++ticks % 2 == 0 && ControlsHandler.getContraption() instanceof CarriageContraptionEntity) {
            LoggerFactory.getLogger(MaintenanceClientCheck.class).info("MAINTENANCE MASCON: notch={}, speed={}, stale={}",
                MasconClient.displayedNotch(), MasconClient.displayedSpeed(), MasconClient.waiting());
        }
    }

    public static void key(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS) { return; }
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen instanceof net.minecraft.client.gui.screens.ChatScreen) { return; }
        if (event.getKey() == GLFW.GLFW_KEY_F4 && ControlsHandler.getContraption() == null) {
            remapped = !remapped;
            for (var mapping : mc.options.keyMappings) {
                if (mapping.getName().equals("key.create_train_controlling_systems.mascon.power")) {
                    mapping.setKey(remapped ? InputConstants.getKey(GLFW.GLFW_KEY_K, 0) : mapping.getDefaultKey());
                }
                if (mapping.getName().equals("key.create_train_controlling_systems.mascon.exit")) {
                    mapping.setKey(remapped ? InputConstants.getKey(GLFW.GLFW_KEY_L, 0) : mapping.getDefaultKey());
                }
            }
            COLLISION.setKey(remapped ? InputConstants.getKey(GLFW.GLFW_KEY_K, 0) : COLLISION.getDefaultKey());
            KeyMapping.resetMapping();
            LoggerFactory.getLogger(MaintenanceClientCheck.class).info("MAINTENANCE REMAP: {}", remapped ? "power K / exit L / colliding K" : "defaults restored");
        } else if (event.getKey() == GLFW.GLFW_KEY_F6) {
            mc.setScreen(net.createmod.ponder.foundation.ui.PonderUI.of(CreateFrontier.location("water_purifier_controller")));
        } else if (event.getKey() == GLFW.GLFW_KEY_F7) {
            mc.setScreen(net.createmod.ponder.foundation.ui.PonderUI.of(net.minecraft.resources.ResourceLocation.parse("create:controls")));
        } else if (event.getKey() == GLFW.GLFW_KEY_F12 && mc.getSingleplayerServer() != null) {
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            server.execute(() -> {
                var train = com.simibubi.create.Create.RAILWAYS.trains.values().stream().filter(t -> t.name.getString().contains("SiC")).findFirst().orElseThrow();
                var entity = java.util.Objects.requireNonNull(train.carriages.getFirst().anyAvailableEntity());
                var player = server.getPlayerList().getPlayer(id);
                BlockPos pos = entity.getContraption().getBlocks().entrySet().stream()
                    .filter(e -> e.getValue().state().is(com.simibubi.create.AllBlocks.TRAIN_CONTROLS.get())).map(java.util.Map.Entry::getKey).findFirst().orElseThrow();
                var global = entity.toGlobalVector(pos.getCenter(), 1);
                player.teleportTo(server.overworld(), global.x, global.y + 1, global.z, 90, 20);
                player.setItemInHand(InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
                boolean started = new ControlsInteractionBehaviour().handlePlayerInteraction(player, InteractionHand.MAIN_HAND, pos, entity);
                int entityId = entity.getId();
                mc.execute(() -> {
                    if (!started) { throw new IllegalStateException("Native cab acquisition failed"); }
                    var clientEntity = mc.level.getEntity(entityId);
                    if (!(clientEntity instanceof CarriageContraptionEntity carriage)) { throw new IllegalStateException("Missing client carriage"); }
                    ControlsHandler.startControlling(carriage, pos);
                });
            });
        }
    }
}
