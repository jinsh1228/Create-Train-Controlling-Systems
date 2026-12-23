package net.createtraincontrol.ponder;

import com.george_vi.electroenergetics.CEEWireTypes;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNode;
import com.george_vi.electroenergetics.ponder.WireConnectionInstructions;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.createtraincontrol.train.dispatch.DispatchLayout;
import net.createtraincontrol.train.dispatch.DispatchPanel;
import net.createtraincontrol.train.dispatch.RailDesktopApps;
import net.minecraft.core.Direction;

public final class RailDispatchPonderScenes {
    private RailDispatchPonderScenes() {}

    public static void control(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("rail_dispatch_computer", "Managing a railway line from a board");
        scene.configureBasePlate(0, 0, 13);
        scene.scaleSceneView(.55f);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(0, 1, 0, 12, 4, 12), Direction.DOWN);
        var computer = util.grid().at(6, 1, 3);
        var monitor = util.grid().at(6, 2, 6);
        var operation = util.grid().at(12, 2, 6);
        var battery = util.grid().at(7, 1, 9);
        scene.overlay().showText(125)
            .text("Create the line and group the platforms into station tags in Railways Navigator. Use the arrows on each monitor or control panel to choose its line.")
            .pointAt(util.vector().centerOf(computer)).placeNearTarget().attachKeyFrame();
        scene.idle(135);
        scene.rotateCameraY(180);
        scene.idle(20);
        var wires = new WireConnectionInstructions(scene);
        for (int node = 0; node < 2; node++) {
            wires.createConnection(new InWorldNode(node, battery), new InWorldNode(node, computer), CEEWireTypes.STANDARD.get());
            wires.createConnection(new InWorldNode(node, battery), new InWorldNode(node, util.grid().at(1, 2, 6)), CEEWireTypes.STANDARD.get());
            wires.createConnection(new InWorldNode(node, battery), new InWorldNode(node, util.grid().at(8, 2, 6)), CEEWireTypes.STANDARD.get());
        }
        scene.overlay().showText(125)
            .text("Wire the computer at the rear. On each LCD board, wire the bottom-left panel as seen from behind. At 120 V the computer uses 40 W and each panel uses 20 W.")
            .pointAt(util.vector().centerOf(battery)).placeNearTarget().attachKeyFrame();
        scene.idle(135);
        scene.rotateCameraY(-180);
        scene.idle(20);
        scene.overlay().showText(150)
            .text("Use two LCD boards: a line monitor of at least 6 × 2 panels and a control panel of at least 5 × 2. Link each board to a control computer and open the line monitor or control panel app on it. An LCD no longer accepts this computer directly.")
            .pointAt(util.vector().centerOf(6, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(160);
        show(scene, monitor, operation, false, false);
        scene.overlay().showText(150)
            .text("The line monitor draws the track, its platforms and signals, and each train with its name, service and destination. One computer can manage multiple lines. Each control panel sets the target arrival interval, the stop time at every station, control and Stop line.")
            .pointAt(util.vector().centerOf(monitor)).attachKeyFrame();
        scene.idle(160);
        show(scene, monitor, operation, true, false);
        scene.overlay().showText(150)
            .text("Right-click a train on the monitor to hold only that train from the control panel. Right-click a station to give it its own stop time. The computer holds trains at stations and slows them between stations to keep the target.")
            .pointAt(util.vector().centerOf(operation)).attachKeyFrame();
        scene.idle(160);
        scene.overlay().showText(150)
            .text("A selected train shows its active speed limit, the next signal and the state of its ATS. Railway protection takes priority over interval control.")
            .pointAt(util.vector().centerOf(operation)).attachKeyFrame();
        scene.idle(160);
        show(scene, monitor, operation, false, true);
        scene.overlay().showText(125)
            .text("A held or stopped train continues to its next scheduled stop. The normal signals and braking rules always apply.")
            .pointAt(util.vector().centerOf(monitor)).attachKeyFrame();
        scene.idle(135);
        scene.world().modifyBlockEntity(operation, DisplayBoardBlockEntity.class,
            entity -> RailDesktopApps.preview(entity, 5, 2, DispatchLayout.View.OPERATION, DispatchPanel.serviceExample()));
        scene.overlay().showText(150)
            .text("Open Services on the control panel. Add stops and mark both turnback stations. The next turnback is the destination. On the Trains tab, assign the service and check the assigned trains. Give each train a Create schedule with Follow dispatch control.")
            .pointAt(util.vector().centerOf(operation)).attachKeyFrame();
        scene.idle(160);
        scene.overlay().showText(135)
            .text("In the stop order, mark a signal cabin as Technical. Trains still stop there to meet or reverse. Passenger screens skip the stop and the automatic doors remain closed.")
            .pointAt(util.vector().centerOf(operation)).attachKeyFrame();
        scene.idle(145);
        scene.overlay().showText(160)
            .text("Use Short turn to copy a service, shorten its stop order and mark both termini. On the Trains tab, assign the full route or the short turn to each train.")
            .pointAt(util.vector().centerOf(operation)).attachKeyFrame();
        scene.idle(170);
        scene.overlay().showText(165)
            .text("To use a reversing platform, give its Create station its own platform in the same Navigator tag. In the short turn, select that platform. It needs a route in and a route back out, signals, and a cab at each end.")
            .pointAt(util.vector().centerOf(monitor)).attachKeyFrame();
        scene.idle(175);
        scene.overlay().showText(200)
            .text("For a turnback siding, add the arrival platform, the siding's Create station, then the departure platform. Mark only the siding as Reverse and Technical. To reverse on the main, mark the passenger platform as Reverse and provide a crossover to the return track.")
            .pointAt(util.vector().centerOf(operation)).attachKeyFrame();
        scene.idle(210);
        scene.overlay().showText(165)
            .text("In Track sections, select the ends and check the intermediate stations. A double arrow marks a reversal. Put that platform in the train's stop order. Use a waypoint to choose a branch, or Next section to change the track type.")
            .pointAt(util.vector().centerOf(monitor)).attachKeyFrame();
        scene.idle(175);
        scene.overlay().showText(185)
            .text("Group platforms at each end in one Navigator station tag. In Track sections, use Add start or Add end for each connected platform. At a terminus, give the tracks separate signal blocks so trains can wait and depart in priority order.")
            .pointAt(util.vector().centerOf(operation)).attachKeyFrame();
        scene.idle(195);
        scene.overlay().showText(170)
            .text("For four tracks, register each track separately in Track sections. Give a bypass track its own Create station and choose Pass only under Platforms. The diagram shows that track and its signals without a platform.")
            .pointAt(util.vector().centerOf(monitor)).attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(165)
            .text("Set which doors open in each Create station. The line monitor draws a platform on each opening side. Facing platforms with enough overlap and no track between them appear as one island.")
            .pointAt(util.vector().centerOf(monitor)).attachKeyFrame();
        scene.idle(175);
        scene.overlay().showText(150)
            .text("For through running, use Next line in the stop order to choose which computer controls the leg after that stop. Assign the train once. The receiving line controls the departure from the junction.")
            .pointAt(util.vector().centerOf(monitor)).attachKeyFrame();
        scene.idle(160);
        scene.overlay().showText(165)
            .text("For a single-track meet, group the two platforms in Railways Navigator and give them separate Create signal blocks. In Track sections, choose the alternate platform at the intermediate station. Use the corresponding platforms in each train's stop order.")
            .pointAt(util.vector().centerOf(operation)).attachKeyFrame();
        scene.idle(175);
        scene.world().modifyBlockEntity(monitor, DisplayBoardBlockEntity.class, entity -> RailDesktopApps.preview(entity, 6, 2, DispatchLayout.View.MONITOR, DispatchPanel.diagramExample(false, false, true)));
        scene.overlay().showText(160)
            .text("Sneak and right-click a signalled block to restrict trains on this dispatch line. Administrator-controlled lines can close it to all trains. Trains inside can leave. Click the same way to reopen it.")
            .pointAt(util.vector().centerOf(monitor)).attachKeyFrame();
        scene.idle(170);
        scene.overlay().showText(160)
            .text("Set platform ranks in Platforms and service priority in Stops. The controller compares journeys to the next refuge, including intermediate stops. If a priority train falls far enough behind, a waiting train can leave.")
            .pointAt(util.vector().centerOf(operation)).attachKeyFrame();
        scene.idle(170);
        scene.markAsFinished();
    }

    /** Both boards show the example line: the 6 x 2 monitor and the 5 x 2 control panel. */
    private static void show(SceneBuilder scene, net.minecraft.core.BlockPos monitor, net.minecraft.core.BlockPos operation,
                             boolean selectTrain, boolean selectStation) {
        scene.world().modifyBlockEntity(monitor, DisplayBoardBlockEntity.class,
            entity -> RailDesktopApps.preview(entity, 6, 2, DispatchLayout.View.MONITOR, DispatchPanel.example(selectTrain, selectStation)));
        scene.world().modifyBlockEntity(operation, DisplayBoardBlockEntity.class,
            entity -> RailDesktopApps.preview(entity, 5, 2, DispatchLayout.View.OPERATION, DispatchPanel.example(selectTrain, selectStation)));
    }
}
