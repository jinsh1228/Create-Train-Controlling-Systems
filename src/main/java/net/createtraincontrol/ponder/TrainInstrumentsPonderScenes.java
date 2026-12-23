package net.createtraincontrol.ponder;

import com.george_vi.electroenergetics.CEEWireTypes;
import com.george_vi.electroenergetics.ponder.WireConnectionInstructions;
import net.createtraincontrol.block.entity.TrainMonitorBlockEntity;
import net.createtraincontrol.train.TrainTraction;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;

public final class TrainInstrumentsPonderScenes {
    private TrainInstrumentsPonderScenes() { }

    public static TrainTraction.View example(boolean grid, double charge, double speed, boolean battery) {
        return new TrainTraction.View(grid ? 120d / 72 : charge > 0 ? 90d / 72 : 0, 300000, 0, grid ? 377000 : 0,
            grid ? 3000 : 0, true, 18562.5, 120d / 72, 25, speed / 72, charge, 1, battery, true, 1, false, grid, 0);
    }

    private static void display(SceneBuilder scene, SceneBuildingUtil util, TrainTraction.View view) {
        scene.world().modifyBlockEntity(util.grid().at(5, 3, 3), TrainMonitorBlockEntity.class, be -> be.preview(view));
    }

    private static void setup(SceneBuilder scene, SceneBuildingUtil util) {
        scene.configureBasePlate(0, 0, 9);
        scene.scaleSceneView(.75f);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(0, 1, 0, 8, 8, 8), Direction.DOWN);
        for (int x : new int[] {3, 4}) {
            scene.world().modifyBlockEntity(util.grid().at(x, 2, 4), net.createtraincontrol.block.entity.UnderfloorBlockEntity.class, be -> {
                be.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
                be.setConsumedItem(Blocks.OAK_PLANKS.asItem().getDefaultInstance());
            });
        }
    }

    public static void battery(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("train_accumulator", "Underfloor batteries beyond the catenary");
        setup(scene, util);
        var wires = new WireConnectionInstructions(scene);
        var wire = wires.createCatenaryConnection(util.grid().at(1, 6, 4), util.grid().at(7, 6, 4), CEEWireTypes.STANDARD.get(), 1);
        scene.overlay().showText(170).text("Fit the underfloor accumulator to the same glued carriage as the electrical equipment. Its upper face accepts Copycat floor materials, just like the other CTCS underfloor units.")
            .pointAt(util.vector().topOf(4, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("A battery is not a motor. Assemble a train with a CEE electric motor and a VVVF drive; a pantograph and powered CEE catenary are needed to recharge it. A newly crafted battery is empty.")
            .pointAt(util.vector().centerOf(5, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        display(scene, util, example(true, .4, 0, false));
        scene.overlay().showText(170).text("Leave the assembled train under valid CEE power to charge. CEE sets the charging and running times in its config. This demonstration compresses charging time; the monitor shows the shared train charge.")
            .pointAt(util.vector().centerOf(5, 3, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        display(scene, util, example(true, 1, 0, false));
        scene.idle(80);
        wires.removeConnection(wire);
        display(scene, util, example(false, .8, 48, true));
        scene.overlay().showText(170).text("When catenary traction is unavailable, charged batteries automatically supply the electric drive. Each accumulator permits at most 500 kW; the VVVF and motor ratings still limit the train.")
            .pointAt(util.vector().centerOf(4, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        display(scene, util, example(false, .1, 30, true));
        scene.overlay().showText(170).text("CEE uses timed charge units, not a new kWh capacity. CTCS and native CEE accumulators share one pool. At zero charge electric traction stops: fuelled diesels take over, or the train runs as an ordinary Create train.")
            .pointAt(util.vector().centerOf(5, 3, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        display(scene, util, example(false, 0, 0, false));
        scene.overlay().showText(170).text("The CTCS battery retains its share when the train is saved, disassembled or rebuilt. Breaking and placing the battery also preserves charge. It has no stationary charging terminals: recharge it on the assembled train.")
            .pointAt(util.vector().centerOf(4, 2, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        var braking = new TrainTraction.View(90d / 72, 0, 0, 0, 0, true, 18562.5, 120d / 72, 25,
            42d / 72, .4, 1, false, true, 1, true, false, 80000);
        display(scene, util, braking);
        scene.overlay().showText(190).text("During service braking, the VVVF motor tone follows the falling speed and spare onboard battery capacity can receive recovered energy. Emergency braking uses air brakes only and never regenerates. Full or absent batteries never weaken braking; catenary regeneration is not included.")
            .pointAt(util.vector().centerOf(5, 3, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        display(scene, util, new TrainTraction.View(90d / 72, 0, 0, 0, 0, true, 18562.5, 120d / 72, 25,
            24d / 72, .42, 1, false, true, 1, true, false, 40000));
        scene.idle(100);
        scene.markAsFinished();
    }

    public static void monitor(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("train_monitor", "Reading the train instrument monitor");
        setup(scene, util);
        new WireConnectionInstructions(scene).createCatenaryConnection(util.grid().at(1, 6, 4), util.grid().at(7, 6, 4), CEEWireTypes.STANDARD.get(), 1);
        display(scene, util, example(true, .7, 0, false));
        scene.overlay().showText(170).text("Glue this monitor into a carriage facing the driver. It automatically reads that train, including manual and scheduled operation. An unconnected monitor stays dark; it does not open a separate GUI.")
            .pointAt(util.vector().centerOf(5, 3, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        display(scene, util, example(true, .7, 72, false));
        scene.overlay().showText(170).text("The large dial shows current speed in km/h. MAX is the present power-dependent speed limit; the saved design speed and mass come from assembly. A needle above MAX can occur while coasting or braking.")
            .pointAt(util.vector().centerOf(5, 3, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("The right side shows catenary voltage in kV, actual grid input in kW and remaining charge as a percent of all CEE-compatible batteries. Battery operation correctly shows zero catenary voltage, not invented battery terminal voltage.")
            .pointAt(util.vector().centerOf(5, 3, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        display(scene, util, example(false, .6, 48, true));
        scene.overlay().showText(170).text("The header identifies CEE supply, battery traction, battery standby or diesel power, plus automatic or manual operation. The lower row shows live MAX, train mass and traction or deceleration state. No fictitious ATS or brake pressure is displayed.")
            .pointAt(util.vector().centerOf(5, 3, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("For a platform display, place a monitor directly beside a Create station. It reads the train stopped at that station. Attach a standard Display Link to select speed, voltage, current, charge, output, mass or carriage count.")
            .pointAt(util.vector().centerOf(5, 3, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("The monitor needs catenary power, stored battery charge or a fuelled underfloor diesel engine. A train without them runs as an ordinary Create train with a dark screen. Missing or stale telemetry is never shown as a measured zero.")
            .pointAt(util.vector().centerOf(5, 3, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.markAsFinished();
    }
}
