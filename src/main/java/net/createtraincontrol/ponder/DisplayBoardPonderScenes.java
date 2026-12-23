package net.createtraincontrol.ponder;

import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.minecraft.core.Direction;

public final class DisplayBoardPonderScenes {
    private DisplayBoardPonderScenes() { }

    public static void board(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("lcd_display_board", "A screen for the control computer");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.8f);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(0, 1, 0, 6, 5, 6), Direction.DOWN);
        scene.world().modifyBlockEntity(util.grid().at(4, 2, 3), DisplayBoardBlockEntity.class, board -> board.previewForPonder(3, 2, true));
        scene.overlay().showText(120)
            .text("Craft each panel from two LCD modules, a display board, redstone, copper and iron sheets. Align panels in a complete rectangle, up to 16 by 16.")
            .pointAt(util.vector().centerOf(4, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.rotateCameraY(180);
        var wires = new com.george_vi.electroenergetics.ponder.WireConnectionInstructions(scene);
        for (int node = 0; node < 2; node++) {
            wires.createConnection(new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, util.grid().at(5, 1, 5)),
                new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, util.grid().at(2, 2, 3)), com.george_vi.electroenergetics.CEEWireTypes.STANDARD.get());
        }
        scene.overlay().showText(120)
            .text("Plain boards have no terminals. Place one power board in the rectangle and wire its two CEE terminals on the back. It feeds every board of the screen: at 120 V each panel uses 20 W, and no rotation is needed.")
            .pointAt(util.vector().centerOf(2, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.rotateCameraY(-180);
        scene.overlay().showText(120)
            .text("On its own the powered board shows only the logo. Display Link text, books and other computers do nothing here.")
            .pointAt(util.vector().centerOf(4, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.world().modifyBlockEntity(util.grid().at(4, 2, 3), DisplayBoardBlockEntity.class, board -> board.previewComputerForPonder(3, 2));
        scene.overlay().showText(120)
            .text("Register the screen with a computer using the Info Link Tool. That computer's desktop or app then runs on this screen. A power board with a microcomputer needs no tool: it registers its own screen.")
            .pointAt(util.vector().centerOf(4, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.world().modifyBlockEntity(util.grid().at(4, 2, 3), DisplayBoardBlockEntity.class, board -> board.previewForPonder(3, 2, false));
        scene.overlay().showText(120)
            .text("Without 90 to 150 V the screen goes dark and video stops at its saved position. Restore power to resume. Missing panels or unloaded parts stop the whole rectangle; rebuild it to restore the screen.")
            .pointAt(util.vector().centerOf(4, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.world().modifyBlockEntity(util.grid().at(4, 2, 3), DisplayBoardBlockEntity.class, board -> board.previewForPonder(3, 2, true));
        scene.idle(40);
        scene.markAsFinished();
    }

    /** The power board: the board of a screen that carries the two CEE terminals. */
    public static void powerBoard(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("lcd_power_board", "A power board for the screen");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.8f);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(0, 1, 0, 6, 5, 6), Direction.DOWN);
        scene.world().modifyBlockEntity(util.grid().at(4, 2, 3), DisplayBoardBlockEntity.class, board -> board.previewForPonder(3, 2, true));
        scene.rotateCameraY(180);
        var wires = new com.george_vi.electroenergetics.ponder.WireConnectionInstructions(scene);
        for (int node = 0; node < 2; node++) {
            wires.createConnection(new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, util.grid().at(5, 1, 5)),
                new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, util.grid().at(2, 2, 3)), com.george_vi.electroenergetics.CEEWireTypes.STANDARD.get());
        }
        scene.overlay().showText(120)
            .text("The power board is a LCD board with the two CEE terminals on its back. Place it in the rectangle and wire the terminals; the plain LCD boards around it are powered through it.")
            .pointAt(util.vector().centerOf(2, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.rotateCameraY(-180);
        scene.overlay().showText(120)
            .text("A screen takes its power from one power board. Extra power boards lose their terminals; a screen without one is valid but stays dark.")
            .pointAt(util.vector().centerOf(4, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.markAsFinished();
    }

    /** The power board with a microcomputer built in: a screen that runs by itself. */
    public static void microPowerBoard(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("micro_lcd_power_board", "A screen that runs on its own");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.8f);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(0, 1, 0, 6, 5, 6), Direction.DOWN);
        scene.world().modifyBlockEntity(util.grid().at(4, 2, 3), DisplayBoardBlockEntity.class,
            board -> board.previewMicroForPonder(3, 2, java.util.List.of(net.minecraft.network.chat.Component.literal("64 RPM"))));
        scene.rotateCameraY(180);
        var wires = new com.george_vi.electroenergetics.ponder.WireConnectionInstructions(scene);
        for (int node = 0; node < 2; node++) {
            wires.createConnection(new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, util.grid().at(5, 1, 5)),
                new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, util.grid().at(2, 2, 3)), com.george_vi.electroenergetics.CEEWireTypes.STANDARD.get());
        }
        scene.overlay().showText(120)
            .text("The power board with a microcomputer has a microcomputer built in. Wire its terminals and the screen it belongs to runs one app by itself.")
            .pointAt(util.vector().centerOf(2, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.overlay().showControls(util.vector().centerOf(2, 2, 3), net.createmod.catnip.math.Pointing.DOWN, 60).rightClick();
        scene.overlay().showText(120)
            .text("Right-click the back with an empty hand to choose the next app. Register information sources with the Info Link Tool. A simple GPU installs from any side; sneak and right-click the back to take it out.")
            .pointAt(util.vector().centerOf(2, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.rotateCameraY(-180);
        scene.markAsFinished();
    }
}
