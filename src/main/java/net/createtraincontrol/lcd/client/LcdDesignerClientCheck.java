package net.createtraincontrol.lcd.client;

import net.minecraft.network.chat.Component;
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
    private static final boolean PRESETS = Boolean.getBoolean("createtraincontrol.lcdUiCheck.presets");
    private static final java.util.ArrayDeque<String> PRESET_QUEUE = new java.util.ArrayDeque<>();
    private static List<DisplayPanel> presetExpected;
    private static long presetSent;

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
        if (Boolean.getBoolean("createtraincontrol.lcdUiCheck.survival")) {
            // Presets as an ordinary player: survival, no operator rights, a stack of LCD displays.
            player.setGameMode(GameType.SURVIVAL);
            event.getServer().getPlayerList().deop(player.getGameProfile());
            player.getInventory().add(new ItemStack(net.createtraincontrol.registry.CTItems.TRAIN_LCD_SCREEN.get(), 16));
        }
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
        if (PRESETS && mc.screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen confirm) {
            pressPreset(confirm, Component.translatable("selectWorld.backupJoinSkipButton").getString());
            return;
        }
        if (mc.level == null || mc.player == null || !(mc.level.getBlockEntity(POS) instanceof LcdBlockEntity lcd)) {
            return;
        }
        if (!opened && mc.screen == null) {
            editor();
            opened = true;
            LogUtils.getLogger().info("LCD UI READY: F4 apply/cancel check, F5 3D, F6 editor, F7 catalog, F8 station, F9 presets, F10 server designs, F12 route settings");
        }
        if (PRESETS && opened && !pending) presets(mc, lcd);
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

    /** -PlcdUiCheck -PlcdUiCheck.presets: loads every built-in and a saved preset through the preset screen's buttons and applies it. */
    private static void presets(Minecraft mc, LcdBlockEntity lcd) {
        if (presetExpected != null) {
            if (mc.screen != null && mc.level.getGameTime() - presetSent < 300) return;
            if (!lcd.panels().equals(presetExpected)) {
                throw new IllegalStateException("Preset was not applied: screen=" + mc.screen + " status=" + status(mc.screen) + " live=" + lcd.panels() + " expected=" + presetExpected);
            }
            LogUtils.getLogger().info("LCD PRESET LOADED: {}", PRESET_QUEUE.poll());
            presetExpected = null;
            if (PRESET_QUEUE.isEmpty()) {
                LogUtils.getLogger().info("LCD PRESETS VERIFIED");
                mc.stop();
            }
            return;
        }
        if (mc.screen != null && !(mc.screen instanceof LcdScreen)) return;
        var storage = new LcdPresets(mc.gameDirectory.toPath());
        if (PRESET_QUEUE.isEmpty()) {
            LcdPresets.builtIns().forEach(preset -> PRESET_QUEUE.add(preset.name()));
            try {
                storage.delete("qa saved");
                storage.save(new LcdPresets.Preset("qa saved", 3, 2, List.of(new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 4, 6, 20, 9, 0, 0, 0))));
            } catch (java.io.IOException exception) {
                throw new IllegalStateException(exception);
            }
            PRESET_QUEUE.add("saved:qa saved");
        }
        String name = PRESET_QUEUE.peek();
        boolean saved = name.startsWith("saved:");
        var editor = editor();
        var screen = new LcdPresetScreen(editor, storage);
        mc.setScreen(screen);
        if (saved) pressPreset(screen, Component.translatable("create_train_controlling_systems.lcd.preset.saved_tab").getString());
        String label = saved ? name.substring(6) : Component.translatable("create_train_controlling_systems.lcd.preset.builtin." + name).getString();
        for (int page = 0; page < 8 && screen.children().stream().noneMatch(widget -> widget instanceof Button button && button.visible
                && button.getMessage().getString().replace("> ", "").equals(label)); page++) pressPreset(screen, ">");
        pressPreset(screen, label);
        pressPreset(screen, Component.translatable("create_train_controlling_systems.lcd.preset.load").getString());
        if (!(mc.screen instanceof LcdScreen loaded)) throw new IllegalStateException("Preset " + name + " status=" + status(mc.screen));
        presetExpected = List.copyOf(loaded.panels());
        LogUtils.getLogger().info("LCD PRESET STATE {}: error={} failure={} panels={}", name, field(loaded, "error"), field(loaded, "applyFailure"), presetExpected);
        for (var panel : presetExpected) {
            String error = net.createfrontier.screen.client.ScreenClient.SCREENS.error(panel.content(), StationDataClient.context(panel.content()),
                    panel.width(), panel.height());
            if (error != null) LogUtils.getLogger().error("LCD PRESET PREVIEW ERROR {} {}: {}", name, panel.content(), error);
        }
        presetSent = mc.level.getGameTime();
        press(loaded, "gui.done");
    }

    private static String field(Object screen, String name) {
        try {
            var f = screen.getClass().getDeclaredField(name);
            f.setAccessible(true);
            var value = f.get(screen);
            return value instanceof Component c ? c.getString() : String.valueOf(value);
        } catch (ReflectiveOperationException exception) {
            return "?";
        }
    }

    private static String status(Object screen) {
        if (screen == null) return null;
        String failure = field(screen, "applyFailure");
        return failure.equals("?") ? field(screen, "status") : failure;
    }

    private static void pressPreset(net.minecraft.client.gui.screens.Screen screen, String text) {
        for (var widget : screen.children()) {
            if (widget instanceof Button button && button.visible && button.getMessage().getString().replace("> ", "").equals(text)) {
                if (!button.active) throw new IllegalStateException("Preset button is disabled: " + text);
                button.onPress();
                return;
            }
        }
        throw new IllegalStateException("Missing preset button: " + text);
    }
}
