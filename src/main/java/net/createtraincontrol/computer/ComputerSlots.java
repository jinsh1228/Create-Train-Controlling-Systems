package net.createtraincontrol.computer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * App slots (CPU) and display slots (GPU) of a computer and the racks linked to it. Racks without power add nothing: an outage of
 * one rack takes its slots and its screens away, and the apps opened last close until the rest fit.
 */
public final class ComputerSlots {
    public static final int PROCESSING_PER_APP = 4, MAX_APPS = 16;

    private ComputerSlots() { }

    /** An open app on a screen, for the running apps list of the start menu. */
    public record OpenApp(BlockPos screen, Component title, int cost, long openedAt) { }

    /** {@code floor(processing / 4)}, at least 1 and at most 16; 0 without processing slots. */
    public static int appSlots(int processing) {
        return processing <= 0 ? 0 : Math.clamp(processing / PROCESSING_PER_APP, 1, MAX_APPS);
    }

    /** The racks of this computer that run now. */
    public static List<ControlComputerEntity> running(ControlComputerEntity computer) {
        return computer.linkedComputers().stream().filter(ControlComputerEntity::powered).toList();
    }

    public static int processingSlots(ControlComputerEntity computer) {
        return running(computer).stream().mapToInt(ControlComputerEntity::computeLanes).sum();
    }

    public static int appSlots(ControlComputerEntity computer) {
        return appSlots(processingSlots(computer));
    }

    /** Display slots of the running racks. */
    public static int displaySlots(ControlComputerEntity computer) {
        if (!computer.isCommonComputer()) {
            return computer.displaySlots();
        }
        return running(computer).stream().mapToInt(ControlComputerEntity::displaySlots).sum();
    }

    /** Display slots of every linked rack, running or not: new screens are accepted within these. */
    public static int capacity(ControlComputerEntity computer) {
        if (!computer.isCommonComputer()) {
            return computer.displaySlots();
        }
        return computer.linkedComputers().stream().mapToInt(ControlComputerEntity::displaySlots).sum();
    }

    /** Screens registered with every linked rack. */
    public static int registered(ControlComputerEntity computer) {
        if (!computer.isCommonComputer()) {
            return computer.screens().size();
        }
        return computer.linkedComputers().stream().mapToInt(rack -> rack.screens().size()).sum();
    }

    /** Screens of the running racks, in registration order. */
    public static List<BlockPos> screens(ControlComputerEntity computer) {
        record Entry(BlockPos pos, long stamp) { }
        var entries = new ArrayList<Entry>();
        for (var rack : running(computer)) {
            var list = rack.screens();
            for (int i = 0; i < list.size(); i++) {
                entries.add(new Entry(list.get(i), rack.screenStamp(i)));
            }
        }
        entries.sort(Comparator.comparingLong(Entry::stamp));
        return entries.stream().map(Entry::pos).toList();
    }

    /** Whether this screen gets a display slot: the slots go to the screens registered first. */
    public static boolean screenActive(ControlComputerEntity computer, BlockPos screen) {
        if (!computer.isCommonComputer()) {
            return computer.screens().indexOf(screen) < computer.displaySlots();
        }
        if (!computer.powered()) {
            return false;
        }
        int index = screens(computer).indexOf(screen);
        return index >= 0 && index < displaySlots(computer);
    }

    /** Open apps of every running rack's screens, the oldest first. */
    public static List<OpenApp> openApps(ControlComputerEntity computer) {
        var level = computer.getLevel();
        var apps = new ArrayList<OpenApp>();
        if (level == null) {
            return apps;
        }
        for (var pos : screens(computer)) {
            if (level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof DisplayBoardBlockEntity board && board.isController()) {
                int cost = board.openAppCost();
                if (cost > 0) {
                    apps.add(new OpenApp(pos, board.openAppTitle(), cost, board.appOpenedAt()));
                }
            }
        }
        apps.sort(Comparator.comparingLong(OpenApp::openedAt));
        return apps;
    }

    public static int appsUsed(ControlComputerEntity computer) {
        return openApps(computer).stream().mapToInt(OpenApp::cost).sum();
    }

    /**
     * Closes the apps opened last until the rest fit, after a linked rack lost power. Never on a new app, and never because heat
     * slowed a rack: only stopped racks free their slots.
     */
    public static void enforce(ControlComputerEntity computer) {
        var level = computer.getLevel();
        var apps = openApps(computer);
        // Heat slows a rack only for apps opened after it: the open ones count against the slots of the designs.
        int slots = appSlots(running(computer).stream().mapToInt(ControlComputerEntity::ratedLanes).sum());
        int used = apps.stream().mapToInt(OpenApp::cost).sum();
        for (int i = apps.size() - 1; i >= 0 && used > slots; i--) {
            var app = apps.get(i);
            if (level.getBlockEntity(app.screen()) instanceof DisplayBoardBlockEntity board) {
                board.closeOpenApp();
                used -= app.cost();
            }
        }
    }

    public static ComputerPower.Usage usage(ControlComputerEntity computer) {
        if (!computer.powered()) {
            return new ComputerPower.Usage(0, 0, 0, registered(computer), 0, 0, computer.linkedComputers().size());
        }
        int display = displaySlots(computer);
        return new ComputerPower.Usage(appsUsed(computer), appSlots(computer), Math.min(screens(computer).size(), display),
            registered(computer), display, processingSlots(computer), computer.linkedComputers().size());
    }
}
