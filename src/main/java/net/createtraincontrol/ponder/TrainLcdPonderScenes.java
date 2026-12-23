package net.createtraincontrol.ponder;

import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.Direction;

public final class TrainLcdPonderScenes {
    private TrainLcdPonderScenes() { }

    public static void stationSign(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("station_sign", "A printed station name sign");
        scene.configureBasePlate(0, 0, 5);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(1, 1, 3, 3, 3, 3), Direction.DOWN);
        scene.idle(15);
        scene.world().showSection(util.select().position(2, 2, 2), Direction.DOWN);
        scene.idle(20);
        scene.overlay().showText(100)
                .text("Place the sign in the middle of three clear spaces. The printed panel needs no power or LCD display.")
                .pointAt(util.vector().of(2.5, 2.5, 2.75)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100)
                .text("Right-click with an empty hand. In Station sign, choose a line and station to fill the fields, or enter them manually.")
                .pointAt(util.vector().of(2.5, 2.5, 2.75)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100)
                .text("Choose a design from Station name signs in the screen list. Apply the draft and press Done in the designer.")
                .pointAt(util.vector().of(2.5, 2.5, 2.75)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.markAsFinished();
    }

    public static void display(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("train_lcd", "Showing HTML screens on a train LCD");
        scene.configureBasePlate(0, 0, 5);
        scene.showBasePlate();
        scene.idle(5);
        scene.world().showSection(util.select().fromTo(1, 1, 2, 3, 1, 2), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().fromTo(1, 2, 2, 3, 2, 2), Direction.DOWN);
        scene.idle(20);
        // The mount is 4/16 deep at the back of its block, so the pointers aim at its front, z = 2.75.
        scene.overlay().showText(100)
            .text("Place a train LCD, or an LCD mount, and right-click it with an LCD display to stick another display on where you click. Sneak and right-click with an empty hand to pull the selected display off again.")
            .pointAt(util.vector().of(1.5, 2.5, 2.75)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100)
            .text("Right-click with an empty hand to open the LCD designer. Drag displays, edit their size and angles, and choose screens, station boards or presets. Done applies the draft; Cancel leaves the LCD unchanged.")
            .pointAt(util.vector().of(1.5, 2.5, 2.75)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100)
            .text("Right-click with any block to use its texture as the casing. A clipboard copies a finished LCD and pastes it onto another; pasting costs the LCD displays it adds. Finish the layout before assembling the train.")
            .pointAt(util.vector().of(1.5, 2.5, 2.75)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100)
            .text("On a train the LCD needs catenary supply, battery charge or a fuelled underfloor diesel engine; without them it goes dark. To show a departure board, select a station name, or select a Navigator tag and enter its platform. A Display Link can supply the station name.")
            .pointAt(util.vector().of(3.5, 2.5, 2.75)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.markAsFinished();
    }
}
