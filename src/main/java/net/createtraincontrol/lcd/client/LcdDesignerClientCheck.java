package net.createtraincontrol.lcd.client;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.util.List;

import com.mojang.logging.LogUtils;
import net.createfrontier.CreateFrontier;
import net.createfrontier.screen.DisplayContent;
import net.createtraincontrol.lcd.DisplayPanel;
import net.createtraincontrol.lcd.block.LcdBlockEntity;
import net.createfrontier.registry.FSBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.lwjgl.glfw.GLFW;

/** Explicit development fixture; never registered during ordinary gameplay. */
public final class LcdDesignerClientCheck {
    private static final BlockPos POS = new BlockPos(172, -59, -8);
    private static boolean placed, opened, pending, catalogSeen;
    private static long submitted;

    private LcdDesignerClientCheck() { }

    public static void server(ServerTickEvent.Post event) {
        var level = event.getServer().overworld();
        if (placed || level.players().isEmpty()) {
            return;
        }
        var source = event.getServer().createCommandSourceStack().withSuppressedOutput();
        event.getServer().getCommands().performPrefixedCommand(source, "forceload add 160 -16 191 15");
        for (int x = 168; x <= 176; x++) {
            for (int z = -15; z <= -4; z++) {
                level.setBlock(new BlockPos(x, -60, z), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
            }
        }
        level.setDayTime(6000);
        level.setBlock(POS, CTBlocks.TRAIN_LCD.get().defaultBlockState(), 3);
        var lcd = (LcdBlockEntity) level.getBlockEntity(POS);
        lcd.setPanels(List.of(DisplayPanel.DEFAULT, new DisplayPanel(new DisplayContent(CreateTrainControl.MOD_ID + ":clock", "{}"),
                24, 8, 14, 7, 0, 0, 0)));
        lcd.setMaterial(Blocks.COPPER_BLOCK.defaultBlockState());
        lcd.setConsumedItem(new ItemStack(Blocks.COPPER_BLOCK));
        var player = level.players().getFirst();
        player.setGameMode(GameType.CREATIVE);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.connection.teleport(172.5, -59, -13, 0, 6);
        placed = true;
    }

    private static LcdScreen editor() {
        var mc = Minecraft.getInstance();
        mc.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        mc.player.setShiftKeyDown(false);
        var hit = new BlockHitResult(Vec3.atCenterOf(POS), Direction.NORTH, POS, false);
        var event = new PlayerInteractEvent.RightClickBlock(mc.player, InteractionHand.MAIN_HAND, POS, hit);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);
        if (!event.isCanceled() || !(mc.screen instanceof LcdScreen screen)) {
            throw new IllegalStateException("An empty-hand LCD interaction did not open the designer");
        }
        return screen;
    }

    private static void width(LcdScreen editor, String value) {
        for (var widget : editor.children()) {
            if (widget instanceof EditBox box && box.getMessage().getContents() instanceof TranslatableContents label
                    && label.getKey().equals("create_train_controlling_systems.lcd.layout.width")) {
                box.setValue(value);
                return;
            }
        }
        throw new IllegalStateException("Missing width field");
    }

    private static void press(LcdScreen editor, String key) {
        for (var widget : editor.children()) {
            if (widget instanceof Button button && button.getMessage().getContents() instanceof TranslatableContents label
                    && label.getKey().equals(key) && button.active) {
                button.onPress();
                return;
            }
        }
        throw new IllegalStateException("Missing enabled designer action: " + key);
    }

    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !(mc.level.getBlockEntity(POS) instanceof LcdBlockEntity lcd)) {
            return;
        }
        if (!opened && mc.screen == null) {
            editor();
            opened = true;
            LogUtils.getLogger().info("LCD UI READY: F4 apply/cancel check, F5 3D, F6 editor, F7 catalog, F8 station, F9 presets, F10 server designs, F12 route settings");
        }
        if (!catalogSeen && StationDataClient.catalog() != null) {
            catalogSeen = true;
            LogUtils.getLogger().info("LCD UI STATION CATALOG RECEIVED: {} choices", StationDataClient.catalog().options().size());
        }
        if (pending && mc.screen == null && lcd.panels().getFirst().width() == 32) {
            pending = false;
            var draft = editor();
            width(draft, "36");
            press(draft, "gui.cancel");
            if (lcd.panels().getFirst().width() != 32) {
                throw new IllegalStateException("Cancel changed the live LCD");
            }
            mc.getSingleplayerServer().execute(() -> {
                var saved = (LcdBlockEntity) mc.getSingleplayerServer().overworld().getBlockEntity(POS);
                if (saved.panels().getFirst().width() != 32) {
                    throw new IllegalStateException("Designer ACK did not match authoritative layout");
                }
                LogUtils.getLogger().info("LCD UI APPLY/CANCEL VERIFIED: actual client payload, server layout width 32, cancelled draft width 36 discarded");
            });
            editor();
        } else if (pending && mc.level.getGameTime() - submitted > 300) {
            throw new IllegalStateException("Designer did not receive a successful server acknowledgement");
        }
    }

    public static void key(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS || !opened) {
            return;
        }
        var mc = Minecraft.getInstance();
        switch (event.getKey()) {
            case GLFW.GLFW_KEY_F4 -> {
                var screen = editor();
                width(screen, "32");
                submitted = mc.level.getGameTime();
                pending = true;
                press(screen, "gui.done");
            }
            case GLFW.GLFW_KEY_F5 -> editor().orbit(0.6f, -0.3f);
            case GLFW.GLFW_KEY_F6 -> editor();
            case GLFW.GLFW_KEY_F7 -> mc.setScreen(new ScreenCatalogScreen(editor()));
            case GLFW.GLFW_KEY_F8 -> {
                var screen = editor();
                screen.useScreen(CreateTrainControl.MOD_ID + ":departures");
                mc.setScreen(new StationSettingsScreen(screen));
            }
            case GLFW.GLFW_KEY_F9 -> mc.setScreen(new LcdPresetScreen(editor(), new LcdPresets(mc.gameDirectory.toPath())));
            case GLFW.GLFW_KEY_F10 -> mc.setScreen(new ServerDesignScreen(editor()));
            case GLFW.GLFW_KEY_F12 -> mc.setScreen(new RouteSettingsScreen(editor()));
            default -> { }
        }
    }
}
