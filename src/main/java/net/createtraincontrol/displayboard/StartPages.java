package net.createtraincontrol.displayboard;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.createtraincontrol.computer.ComputerSlots;
import net.createtraincontrol.computer.ControlComputerEntity;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity.StartRow;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

/** The pages of the start menu: all apps, running apps, system information, and the shutdown and restart confirmations. */
final class StartPages {
    private StartPages() { }

    static List<StartRow> rows(DisplayBoardBlockEntity board, ControlComputerEntity computer, int page, int apps) {
        var rows = new ArrayList<StartRow>();
        switch (page) {
            case DisplayBoardBlockEntity.PAGE_APPS -> {
                for (var app : ComputerApp.values()) {
                    if (app == ComputerApp.HOME) {
                        continue;
                    }
                    boolean available = (apps & app.mask()) != 0;
                    rows.add(new StartRow(app.title(), label(available ? "start.open" : "unavailable"), available, false,
                        "open:" + app.key()));
                }
            }
            case DisplayBoardBlockEntity.PAGE_RUNNING -> {
                rows.add(new StartRow(label("start.running_count", ComputerSlots.appsUsed(computer), ComputerSlots.appSlots(computer)),
                    null, false, false, ""));
                for (var app : ComputerSlots.openApps(computer)) {
                    var here = app.screen().equals(board.getBlockPos());
                    rows.add(new StartRow(label("start.running_row", app.title(), screenName(app.screen(), here)),
                        label("start.close"), true, false, "close:" + app.screen().asLong()));
                }
            }
            case DisplayBoardBlockEntity.PAGE_SYSTEM -> system(rows, computer);
            case DisplayBoardBlockEntity.PAGE_SHUTDOWN, DisplayBoardBlockEntity.PAGE_RESTART -> {
                rows.add(new StartRow(label(page == DisplayBoardBlockEntity.PAGE_SHUTDOWN ? "start.confirm_shutdown" : "start.confirm_restart"),
                    null, false, false, ""));
                rows.add(new StartRow(label("start.warn_apps", ComputerSlots.openApps(computer).size()), null, false, false, ""));
                rows.add(new StartRow(label("start.warn_control"), null, false, false, ""));
            }
            default -> { }
        }
        return rows.size() > ComputerApp.PAGE_ROWS ? List.copyOf(rows.subList(0, ComputerApp.PAGE_ROWS)) : List.copyOf(rows);
    }

    private static void system(List<StartRow> rows, ControlComputerEntity computer) {
        var usage = ComputerSlots.usage(computer);
        rows.add(info("start.processing", usage.processingSlots(), usage.racks()));
        rows.add(info("start.app_slots", usage.appsUsed(), usage.appSlots()));
        var cards = computer.linkedComputers().stream().filter(rack -> !rack.gpuCard().isEmpty()).count();
        rows.add(info("start.gpu", cards, usage.racks()));
        rows.add(info("start.display_slots", usage.screensUsed(), usage.displaySlots(), usage.screensRegistered()));
        double watts = 0, volts = 0;
        for (var rack : computer.linkedComputers()) {
            watts += rack.inputWatts();
            volts = Math.max(volts, rack.inputVolts());
        }
        rows.add(new StartRow(label("start.power", String.format(Locale.ROOT, "%.0f", watts), String.format(Locale.ROOT, "%.0f", volts)),
            null, false, false, ""));
        // The hottest linked rack and why it is slowed.
        ControlComputerEntity hottest = null;
        boolean dry = false;
        for (var rack : computer.linkedComputers()) {
            if (!rack.isRack()) {
                continue;
            }
            if (hottest == null || rack.cooling().celsius() > hottest.cooling().celsius()) {
                hottest = rack;
            }
            dry |= rack.cooling().water.isEmpty();
        }
        if (hottest == null) {
            rows.add(info("start.temperature_none"));
        } else {
            var celsius = String.format(Locale.ROOT, "%.0f", hottest.cooling().celsius());
            if (hottest.cooling().locked()) {
                rows.add(info("start.temperature_stopped", celsius));
            } else if (hottest.cooling().factor() < 1) {
                rows.add(info("start.temperature_slowed", celsius, Math.round(hottest.cooling().factor() * 100)));
            } else if (dry) {
                rows.add(info("start.temperature_dry", celsius));
            } else {
                rows.add(info("start.temperature", celsius));
            }
        }
        var active = ComputerSlots.screens(computer);
        int slots = ComputerSlots.displaySlots(computer);
        for (int i = 0; i < active.size() && rows.size() < ComputerApp.PAGE_ROWS; i++) {
            rows.add(new StartRow(label(i < slots ? "start.screen_shown" : "start.screen_waiting", screenName(active.get(i), false)),
                null, false, false, ""));
        }
    }

    static void act(DisplayBoardBlockEntity board, ControlComputerEntity computer, Player player, String action) {
        var level = board.getLevel();
        if (action.startsWith("open:")) {
            var app = ComputerApp.byKey(action.substring(5));
            board.openFromStartMenu(player, computer, app);
        } else if (action.startsWith("close:")) {
            var pos = BlockPos.of(Long.parseLong(action.substring(6)));
            // Ending an app takes the right to operate that screen.
            if (level.hasChunkAt(pos) && level.mayInteract(player, pos)
                    && level.getBlockEntity(pos) instanceof DisplayBoardBlockEntity other && other.isController()
                    && ComputerSlots.screens(computer).contains(pos)) {
                other.closeOpenApp();
            }
        }
    }

    private static StartRow info(String key, Object... args) {
        return new StartRow(label(key, args), null, false, false, "");
    }

    private static Component screenName(BlockPos pos, boolean here) {
        return label(here ? "start.this_screen" : "start.screen_at", pos.getX(), pos.getY(), pos.getZ());
    }

    private static Component label(String key, Object... args) {
        return ComputerApp.label(key, args);
    }
}
