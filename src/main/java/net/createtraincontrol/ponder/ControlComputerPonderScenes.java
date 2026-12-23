package net.createtraincontrol.ponder;

import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createtraincontrol.computer.RackStructure;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTItems;
import net.minecraft.core.Direction;

public final class ControlComputerPonderScenes {
    private ControlComputerPonderScenes() { }

    public static void computer(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("control_computer", "One computer for several systems");
        scene.configureBasePlate(0, 0, 8);
        scene.scaleSceneView(.8f);
        scene.showBasePlate();
        var cluster = CTItems.CPU_CLUSTER.get().getDefaultInstance();
        var clickTarget = util.vector().topOf(1, 1, 2);
        scene.overlay().showText(145)
            .text("Place an empty server rack in a clear two-by-three-by-three space. Right-click it with CPU clusters to install them. Four per tier and twelve in total are required.")
            .pointAt(clickTarget).placeNearTarget().attachKeyFrame();
        scene.world().showSection(util.select().fromTo(1, 1, 2, 2, 3, 4), Direction.DOWN);
        scene.overlay().showControls(clickTarget, Pointing.DOWN, 30).rightClick().withItem(cluster);
        scene.idle(45);
        for (int tier = 0; tier < RackStructure.TIERS; tier++) {
            for (int layers = 1; layers <= RackStructure.PER_TIER; layers++) {
                for (int part = 0; part < 6; part++) {
                    var pos = util.grid().at(1 + part % 2, 1 + tier, 2 + part / 2);
                    scene.world().setBlock(pos, RackStructure.cellState(Direction.NORTH, tier, part, layers, true), false);
                }
                scene.idle(12);
            }
        }
        scene.world().showSection(util.select().position(6, 1, 6), Direction.DOWN);
        scene.world().showSection(util.select().fromTo(3, 2, 4, 6, 3, 4), Direction.DOWN);
        scene.rotateCameraY(180);
        scene.idle(20);
        var wires = new com.george_vi.electroenergetics.ponder.WireConnectionInstructions(scene);
        for (int node = 0; node < 2; node++) {
            var source = new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, util.grid().at(6, 1, 6));
            var computer = new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, util.grid().at(1, 1, 4));
            var board = new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, util.grid().at(3, 2, 4));
            wires.createConnection(source, computer, com.george_vi.electroenergetics.CEEWireTypes.STANDARD.get());
            wires.createConnection(source, board, com.george_vi.electroenergetics.CEEWireTypes.STANDARD.get());
        }
        scene.overlay().showText(120)
            .text("Connect CEE to the two terminals on the lower rear of the rack and to the LCD terminals at its lower left when viewed from behind.")
            .pointAt(util.vector().centerOf(1, 1, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.rotateCameraY(-180);
        var tool = CTItems.INFO_LINK_TOOL.get().getDefaultInstance();
        scene.overlay().showText(140)
            .text("Register the LCD with the Info Link Tool: right-click the rack, then two opposite corners of the screen. A rack reaches screens up to 256 blocks away in the same dimension.")
            .pointAt(util.vector().centerOf(3, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.overlay().showControls(util.vector().topOf(1, 3, 3), Pointing.DOWN, 40).rightClick().withItem(tool);
        scene.idle(50);
        scene.overlay().showControls(util.vector().centerOf(3, 2, 4), Pointing.DOWN, 40).rightClick().withItem(tool);
        scene.idle(45);
        scene.overlay().showControls(util.vector().centerOf(6, 3, 4), Pointing.DOWN, 40).rightClick().withItem(tool);
        scene.idle(60);
        scene.world().modifyBlockEntity(util.grid().at(6, 2, 4), DisplayBoardBlockEntity.class,
            board -> board.previewComputerForPonder(4, 2));
        scene.overlay().showText(120)
            .text("The front power button starts or stops the computer. Use the start button on the LCD to open the desktop or shut down. The activity LEDs flash while the computer is running.")
            .pointAt(util.vector().centerOf(5, 3, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.world().modifyBlockEntity(util.grid().at(6, 2, 4), DisplayBoardBlockEntity.class,
            board -> board.previewMediaForPonder(4, 2, DisplayBoardBlockEntity.VIDEO, ""));
        scene.overlay().showText(140)
            .text("The image viewer and video player need Create: Media Systems 1.7.1 or later. Copy a URL, then right-click the address bar to paste it. CMS must allow that host.")
            .pointAt(util.vector().centerOf(5, 3, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(150);
        scene.world().modifyBlockEntity(util.grid().at(6, 2, 4), DisplayBoardBlockEntity.class,
            board -> board.previewComputerForPonder(4, 2));
        scene.overlay().showText(140)
            .text("With Create Railways Navigator, bind a rail dispatch computer to the rack block with the terminals. The rail monitor and the operation console then appear on the desktop.")
            .pointAt(util.vector().centerOf(1, 1, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(150);
        scene.markAsFinished();
    }

    /** The GPU bay of the server rack and its display slots. */
    public static void gpu(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("gpu_card", "Display slots and the GPU card");
        scene.configureBasePlate(0, 0, 8);
        scene.scaleSceneView(.8f);
        scene.showBasePlate();
        for (int tier = 0; tier < RackStructure.TIERS; tier++) {
            for (int part = 0; part < 6; part++) {
                var pos = util.grid().at(1 + part % 2, 1 + tier, 2 + part / 2);
                scene.world().setBlock(pos, RackStructure.cellState(Direction.NORTH, tier, part, RackStructure.PER_TIER, true), false);
            }
        }
        scene.world().showSection(util.select().fromTo(1, 1, 2, 2, 3, 4), Direction.DOWN);
        scene.world().showSection(util.select().position(6, 1, 6), Direction.DOWN);
        scene.world().showSection(util.select().fromTo(3, 2, 4, 6, 3, 4), Direction.DOWN);
        scene.world().modifyBlockEntity(util.grid().at(6, 2, 4), DisplayBoardBlockEntity.class,
            board -> board.previewComputerForPonder(4, 2));
        scene.idle(20);
        scene.overlay().showText(130)
            .text("Each registered screen uses one display slot, whatever its size. A GPU card gives a rack four slots; a rack without one drives no screens.")
            .pointAt(util.vector().centerOf(5, 3, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(140);
        var terminal = util.grid().at(1, 1, 4);
        scene.rotateCameraY(180);
        scene.idle(20);
        scene.overlay().showText(130)
            .text("Right-click the rack with a GPU card to put it into the bay. Sneak and right-click the rear terminal block with empty hands to take it out.")
            .pointAt(util.vector().centerOf(terminal)).placeNearTarget().attachKeyFrame();
        scene.overlay().showControls(util.vector().centerOf(terminal), Pointing.DOWN, 60).rightClick()
            .withItem(CTItems.GPU_CARD.get().getDefaultInstance());
        scene.idle(140);
        scene.rotateCameraY(-180);
        scene.overlay().showText(140)
            .text("Screens beyond the slots stay registered and show a standby screen until a slot is free. The screens registered last wait first.")
            .pointAt(util.vector().centerOf(5, 3, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(150);
        scene.markAsFinished();
    }

    public static void platform(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("computer_platform", "App slots, the start menu and linked racks");
        scene.configureBasePlate(0, 0, 10);
        scene.scaleSceneView(.7f);
        scene.showBasePlate();
        for (int x0 : new int[] {1, 6}) {
            for (int tier = 0; tier < RackStructure.TIERS; tier++) {
                for (int part = 0; part < 6; part++) {
                    var pos = util.grid().at(x0 + part % 2, 1 + tier, 2 + part / 2);
                    scene.world().setBlock(pos, RackStructure.cellState(Direction.NORTH, tier, part, RackStructure.PER_TIER, true), false);
                }
            }
        }
        scene.world().showSection(util.select().fromTo(1, 1, 2, 2, 3, 4), Direction.DOWN);
        scene.world().showSection(util.select().fromTo(3, 1, 7, 6, 2, 7), Direction.DOWN);
        var screen = util.grid().at(6, 1, 7);
        scene.world().modifyBlockEntity(screen, DisplayBoardBlockEntity.class, board -> board.previewComputerForPonder(4, 2));
        scene.idle(20);
        scene.overlay().showText(140)
            .text("Each open app uses one app slot. A rack has 16 processing slots, which give 4 app slots. When they are full, a new app does not open, and open apps never close.")
            .pointAt(util.vector().centerOf(5, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(150);
        scene.world().modifyBlockEntity(screen, DisplayBoardBlockEntity.class, board -> board.previewStartMenuForPonder(4, 2, 2, 4));
        scene.overlay().showText(130)
            .text("Right-click the button at the bottom left for the start menu: all apps, running apps with Close, system information, Shut down and Restart.")
            .pointAt(util.vector().blockSurface(util.grid().at(6, 1, 7), Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(140);
        scene.world().modifyBlockEntity(screen, DisplayBoardBlockEntity.class, board -> board.previewComputerOffForPonder(4, 2));
        scene.overlay().showText(150)
            .text("Only the owner or an administrator can shut down or restart. A shutdown or a power cut darkens every screen at once and holds the trains it dispatches at their stations.")
            .pointAt(util.vector().centerOf(5, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(160);
        var front = util.grid().at(1, 1, 2);
        scene.overlay().showText(120)
            .text("The computer never starts by itself, not even when power returns. Press the button on the front to start it.")
            .pointAt(util.vector().blockSurface(front, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.overlay().showControls(util.vector().blockSurface(front, Direction.NORTH), Pointing.DOWN, 60).rightClick();
        scene.idle(130);
        scene.world().modifyBlockEntity(screen, DisplayBoardBlockEntity.class, board -> board.previewComputerForPonder(4, 2));
        scene.world().showSection(util.select().fromTo(3, 1, 4, 5, 1, 4), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().fromTo(6, 1, 2, 7, 3, 4), Direction.DOWN);
        scene.idle(20);
        scene.overlay().showText(150)
            .text("Connect racks with optical fiber and they work as one computer: their app slots and display slots add up, whoever placed them.")
            .pointAt(util.vector().centerOf(4, 1, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(160);
        scene.markAsFinished();
    }

    /** Water cooling and the clock setting of the server rack. */
    public static void cooling(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("rack_cooling", "Water cooling of the server rack");
        scene.configureBasePlate(0, 0, 9);
        scene.scaleSceneView(.8f);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(1, 1, 2, 2, 3, 4), Direction.DOWN);
        scene.idle(20);
        scene.overlay().showText(130)
            .text("Every watt a rack draws turns into heat. Only cooling water takes it away: a rack without water gets hotter for as long as it runs.")
            .pointAt(util.vector().centerOf(1, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(140);
        scene.rotateCameraY(180);
        scene.idle(20);
        var inlet = util.grid().at(2, 1, 4);
        scene.world().showSection(util.select().fromTo(2, 1, 5, 2, 1, 8), Direction.NORTH);
        scene.idle(15);
        scene.overlay().showText(140)
            .text("Pipe water into the lower port on the rear right. Each second 5 mB passes through and carries the heat away.")
            .pointAt(util.vector().blockSurface(inlet, Direction.SOUTH)).placeNearTarget().attachKeyFrame();
        scene.idle(150);
        var outlet = util.grid().at(2, 2, 4);
        scene.world().showSection(util.select().fromTo(2, 2, 5, 4, 2, 5), Direction.NORTH);
        scene.world().showSection(util.select().position(4, 1, 5), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(140)
            .text("The water leaves the port above as warm water at the rack’s temperature. Pump it away or let it run into a drain. A full outlet stops the flow.")
            .pointAt(util.vector().blockSurface(outlet, Direction.SOUTH)).placeNearTarget().attachKeyFrame();
        scene.idle(150);
        scene.rotateCameraY(-180);
        scene.idle(20);
        scene.overlay().showText(150)
            .text("From 70 °C the rack slows by 10 percent every 5 °C. Apps opened later get fewer slots; open apps keep running. At 90 °C it stops and starts again only below 60 °C.")
            .pointAt(util.vector().centerOf(1, 2, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(160);
        scene.overlay().showText(130)
            .text("Goggles show the rack’s temperature, its water and why it is slowed. System information on the LCD shows the hottest rack.")
            .pointAt(util.vector().centerOf(1, 3, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(140);
        scene.markAsFinished();
    }
}
