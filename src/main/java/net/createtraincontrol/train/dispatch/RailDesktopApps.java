package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.CreateTrainControl;

import java.util.UUID;

import net.createfrontier.CreateFrontier;
import net.createfrontier.api.computer.DesktopApps;
import net.createfrontier.computer.ControlComputerEntity;
import net.createfrontier.displayboard.ComputerApp;
import net.createtraincontrol.train.dispatch.DispatchPlanPayload;
import net.createfrontier.displayboard.DisplayBoardBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** The line monitor and the control panel on the Control Computer desktop. */
public final class RailDesktopApps {
    public static ComputerApp MONITOR, CONTROL;

    private RailDesktopApps() { }

    public static void register() {
        MONITOR = DesktopApps.register(CreateTrainControl.location("rail_monitor"), new App(DispatchLayout.View.MONITOR, "rail_monitor"));
        CONTROL = DesktopApps.register(CreateTrainControl.location("rail_control"), new App(DispatchLayout.View.OPERATION, "rail_control"));
    }

    private record App(DispatchLayout.View view, String key) implements DesktopApps.App {
        @Override
        public Component title() {
            return Component.translatable("machine." + CreateTrainControl.MOD_ID + ".computer." + key);
        }

        @Override
        public CompoundTag snapshot(ControlComputerEntity computer) {
            return snapshot(computer, null);
        }

        @Override
        public CompoundTag snapshot(ControlComputerEntity computer, DisplayBoardBlockEntity board) {
            var console = DispatchConsole.of(computer);
            if (board != null) {
                console = console.display(board.getBlockPos(), view);
            }
            var tag = new CompoundTag();
            if (console.line() != null) {
                tag.putUUID("Controller", console.line().computer);
            }
            tag.put("Panel", console.panel().save());
            tag.putInt("View", view.ordinal());
            return tag;
        }

        @Override
        public void click(DesktopApps.Click click) {
            var player = click.player();
            var shown = panel(click.shown());
            var pos = click.board().getBlockPos();
            var console = DispatchConsole.of(click.computer()).display(pos, view);
            if (click.shown().hasUUID("Controller") && (console.line() == null
                    || !click.shown().getUUID("Controller").equals(console.line().computer))) {
                return;
            }
            if (!player.isShiftKeyDown() && shown != null
                    && action(shown, view, click.width(), click.height(), click.x(), click.y()) == DispatchLayout.Action.SERVICE_SETUP) {
                DispatchPlanPayload.open(player, click.panel(), click.board());
                return;
            }
            console.click(player, click.x(), click.y(), click.width(), click.height(), view, pos);
        }
    }

    /** Shows a fixed panel on a board, for Ponder scenes. */
    public static void preview(DisplayBoardBlockEntity board, int width, int height, DispatchLayout.View view, DispatchPanel panel) {
        var tag = new CompoundTag();
        tag.put("Panel", panel.save());
        tag.putInt("View", view.ordinal());
        board.previewDesktopAppForPonder(width, height, view == DispatchLayout.View.OPERATION ? CONTROL : MONITOR, tag);
    }

    /** The panel in a snapshot of either app, or null. */
    public static DispatchPanel panel(CompoundTag data) {
        return data == null || !data.contains("Panel") ? null : DispatchPanel.load(data.getCompound("Panel"));
    }

    public static DispatchLayout.View view(CompoundTag data) {
        return DispatchLayout.View.of(data.getInt("View"));
    }

    static DispatchLayout.Action action(DispatchPanel panel, DispatchLayout.View view, int width, int height, float x, float y) {
        var hit = new DispatchLayout(panel, width, height, view).hit(x, y);
        return hit == null ? null : hit.action();
    }

    private static DispatchLayout.Action action(DisplayBoardBlockEntity board, BlockHitResult hit) {
        var app = board.desktopApp();
        var panel = app == MONITOR || app == CONTROL ? panel(board.desktopData()) : null;
        Vec3 point = board.appPoint(hit);
        if (!board.powered() || board.mode() != DisplayBoardBlockEntity.DESKTOP_APP || panel == null || point == null
                || hit.getDirection() != board.facing()) {
            return null;
        }
        return action(panel, view(board.desktopData()), board.width(), board.height(), (float) point.x, (float) point.y);
    }

    /** The computer behind the control panel on this board, when the player may change its services. */
    public static ControlComputerEntity editable(DisplayBoardBlockEntity board, Player player, BlockPos panel) {
        double range = player.blockInteractionRange() + .75;
        if (board.desktopApp() != CONTROL || board.mode() != DisplayBoardBlockEntity.DESKTOP_APP || !player.mayBuild() || player.isSpectator()
                || player.distanceToSqr(Vec3.atCenterOf(panel)) > range * range || !board.mayChangeMedia(player, panel)) return null;
        var computer = board.linkedComputer();
        return computer != null && computer.mayOperate(player) ? computer : null;
    }

    /** Client: the destination payload for a right-click at a point on the queue button of the selected train, or null. */
    public static DispatchDestinationPayload destinationAt(DisplayBoardBlockEntity board, BlockPos panel, float x, float y) {
        var data = panel(board.desktopData());
        if (!board.powered() || data == null) {
            return null;
        }
        var action = action(data, view(board.desktopData()), board.width(), board.height(), x, y);
        var selected = data.selectedTrain();
        if (action != DispatchLayout.Action.DESTINATION_QUEUE || selected == null
                || selected.run().train() == null || selected.run().choiceKey().isEmpty()) {
            return null;
        }
        return new DispatchDestinationPayload(panel, selected.run().train(), selected.run().choiceKey());
    }

    static void queueDestination(DisplayBoardBlockEntity board, Player player, BlockPos panel, BlockHitResult hit, UUID train, String pattern) {
        if (!board.mayChangeMedia(player, panel) || player.isShiftKeyDown() || action(board, hit) != DispatchLayout.Action.DESTINATION_QUEUE) {
            return;
        }
        var computer = board.linkedComputer();
        if (computer != null && DispatchConsole.of(computer).display(board.getBlockPos(), view(board.desktopData())).queueDestination(player, train, pattern)) {
            var label = panel(board.desktopData()).selectedTrain().run();
            player.displayClientMessage(DispatchPanel.label("destination_queued", pattern.equals(label.choiceKey()) ? label.choice() : pattern), true);
            board.refreshComputer();
        }
    }
}
