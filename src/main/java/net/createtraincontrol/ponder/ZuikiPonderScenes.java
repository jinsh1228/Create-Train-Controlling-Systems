package net.createtraincontrol.ponder;

import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.Direction;

public final class ZuikiPonderScenes {
    private ZuikiPonderScenes() { }

    public static void connection(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("zuiki_mascon", "Connecting and calibrating a ZUIKI controller");
        scene.configureBasePlate(0, 0, 9);
        scene.scaleSceneView(.8f);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(0, 1, 0, 8, 4, 8), Direction.DOWN);
        scene.overlay().showText(170).text("Put the handle in Neutral before connecting USB. Check that the operating system recognises a game controller, then start Minecraft. CTCS reads GLFW joystick axes directly.").pointAt(util.vector().topOf(3, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("Outside the cab, run /cfsmascon devices. Move the handle and run it again: note the device ID and the axis whose raw value changes. Recheck after reconnecting USB.").pointAt(util.vector().topOf(3, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("If no device appears, first check the USB connection and OS recognition. A device that exposes buttons but no joystick axis cannot use this axis calibration.").pointAt(util.vector().topOf(3, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("For example, /cfsmascon axis 0 1 selects device 0, axis 1. Those numbers are examples, not universal ZUIKI settings. /cfsmascon auto restores automatic name-based selection.").pointAt(util.vector().topOf(3, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("Assemble a powered train, pause its schedule and stop. Right-click the Create train controls. Commands must be entered outside the cab because normal GUI keys are captured while driving.").pointAt(util.vector().topOf(3, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("Press the calibration key, F8 by default, once to start. Move the physical handle to EB and press it again to record the first sample. The starting press does not record EB.").pointAt(util.vector().topOf(3, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("Record fifteen positions in this order: EB, B8 through B1, N, then P1 through P5. Move the handle fully to each detent, wait for it to settle and press the calibration key once.").pointAt(util.vector().topOf(3, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("Calibration validates distinct ordered centres and handles either axis direction. It is stored on this client. A failed calibration keeps the previous valid settings; correct the axis and retry.").pointAt(util.vector().topOf(3, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("Return the handle to N to arm control. Check the HUD before trying P1 and B1 at low speed. Disconnection or invalid hardware input requests B8 rather than leaving power applied.").pointAt(util.vector().topOf(3, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("EB stays latched while moving. After a complete stop, explicitly select N to reset it. On the keyboard, Z first requests N after stopping; a second press can select P1.").pointAt(util.vector().topOf(3, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("Default keys are Q for braking, Z for power, E for EB and Escape to leave. All bindings, including calibration and exit, can be changed in the normal Controls menu.").pointAt(util.vector().topOf(3, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("While driving, CTCS captures ordinary keyboard hotkeys so inventory and other gameplay actions do not compete with the handle. Leave the cab to use them again. T toggles TASC; hold the Create jump key for assisted stopping.").pointAt(util.vector().topOf(3, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.markAsFinished();
    }
}
