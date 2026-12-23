package net.createtraincontrol.computer;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

/**
 * Stops and starts of the common control computer, and how much of its app slots and display slots is in use. Everything here
 * is read only, and is called on the server thread.
 */
public final class ComputerPower {
    /** Why a computer stopped. */
    public enum Stop {
        /** Shut down from the start menu or the front button. */
        SHUTDOWN,
        /** Shut down by a restart; a boot follows at once. */
        RESTART,
        /** Its supply failed, or its rack was taken apart. It stays off until someone presses the front button. */
        OUTAGE,
        /**
         * Its rack reached the protection temperature (90 °C). It stays off until someone presses the front button, and does
         * not start before it has cooled down below 60 °C.
         */
        OVERHEAT
    }

    /** Hears every common control computer and server rack of the world. */
    public interface Listener {
        /** The computer stopped. Its screens are already dark. Hold what it controlled (the railway holds every train). */
        default void stopped(Level level, BlockPos computer, java.util.UUID identity, Stop reason) { }

        /** The computer finished booting. Held devices stay held until the player releases them in an app. */
        default void started(Level level, BlockPos computer, java.util.UUID identity) { }
    }

    /**
     * Use of the slots of a computer and every rack linked to it. {@code appsUsed} counts the open apps, {@code appSlots} is
     * {@code floor(processingSlots / 4)} within 1 to 16, {@code screensUsed} counts the screens shown and {@code displaySlots} the
     * screens it can drive. All are zero for a computer that is off.
     */
    public record Usage(int appsUsed, int appSlots, int screensUsed, int screensRegistered, int displaySlots, int processingSlots,
                        int racks) { }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private ComputerPower() { }

    /** Call during mod construction or common setup. */
    public static void addListener(Listener listener) {
        LISTENERS.add(Objects.requireNonNull(listener));
    }

    /** The slots of the computer at this position, or null when there is none or it is not loaded. */
    public static Usage usage(Level level, BlockPos computer) {
        return level.hasChunkAt(computer) && level.getBlockEntity(computer) instanceof ControlComputerEntity entity
            && entity.isCommonComputer() ? ComputerSlots.usage(entity) : null;
    }

    /** The text shown when a new app does not fit: "App slots are full (n/m in use). Close an app you are not using." */
    public static Component appSlotsFull(int used, int slots) {
        return Component.translatable("machine.create_train_controlling_systems.computer.app_slots.full", used, slots);
    }

    /** The text shown when a screen does not fit the display slots. */
    public static Component displaySlotsFull() {
        return Component.translatable("machine.create_train_controlling_systems.computer.screen_standby");
    }

    public static void fireStopped(ControlComputerEntity computer, Stop reason) {
        for (var listener : LISTENERS) {
            listener.stopped(computer.getLevel(), computer.getBlockPos(), computer.identity(), reason);
        }
    }

    public static void fireStarted(ControlComputerEntity computer) {
        for (var listener : LISTENERS) {
            listener.started(computer.getLevel(), computer.getBlockPos(), computer.identity());
        }
    }
}
