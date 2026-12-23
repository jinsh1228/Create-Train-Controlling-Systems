package net.createtraincontrol.computer;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import net.createtraincontrol.displayboard.ComputerApp;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * Apps put on the control computer's desktop next to the image and video apps, each with its own icon and taskbar button. Unlike
 * {@link ComputerApps}, the add-on draws the whole app area and receives right-clicks in board blocks. Since API 6.
 * <p>
 * Register the same apps in the same order on both sides during mod construction; the client renderer goes to
 * {@code DesktopAppRenderers}.
 */
public final class DesktopApps {
    private static final Map<ComputerApp, App> APPS = new ConcurrentHashMap<>();

    private DesktopApps() { }

    public static ComputerApp register(ResourceLocation id, App app) {
        Objects.requireNonNull(app);
        var desktop = ComputerApp.register(id, app.title());
        APPS.put(desktop, app);
        return desktop;
    }

    /** The add-on behind a desktop app, or null for the image and video apps. */
    public static App get(ComputerApp app) {
        return APPS.get(app);
    }

    public interface App {
        /** Label under the icon. */
        Component title();

        /**
         * Whether the app also runs on a microcomputer (one block, one app). Apps that need the control computer (server rack) leave
         * this false, which is the default. Since API 7.
         */
        default boolean standalone() {
            return false;
        }

        /** App slots the app takes while it is open on a control computer; 1 unless the app is heavy. Since API 7. */
        default int slotCost() {
            return 1;
        }

        /** Server: whether a powered computer offers the app. A microcomputer is a {@link ControlComputerEntity} too. */
        default boolean available(ControlComputerEntity computer) {
            return true;
        }

        /**
         * Server, a few times per second while the app is open. The board sends it to clients when it changes, and every two seconds
         * while it is open. The client renderer gets it as it was sent.
         */
        CompoundTag snapshot(ControlComputerEntity computer);

        /** Server snapshot for apps whose selection belongs to the individual display board. */
        default CompoundTag snapshot(ControlComputerEntity computer, DisplayBoardBlockEntity board) {
            return snapshot(computer);
        }

        /** Server: a right-click inside the app area, after the board has checked the player and that the computer is powered. */
        default void click(Click click) { }
    }

    /**
     * A right-click: {@code x} and {@code y} are in blocks from the top-left corner of a board of {@code width} by {@code height}
     * blocks; the app area is scaled to that size inside its window. {@code panel} is the panel that was clicked.
     */
    public record Click(ControlComputerEntity computer, DisplayBoardBlockEntity board, ServerPlayer player, BlockPos panel, float x,
                        float y, int width, int height, CompoundTag shown) { }
}
