package net.createtraincontrol.ponder;

import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTWires;

import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import com.george_vi.electroenergetics.CEEWireTypes;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNode;
import com.george_vi.electroenergetics.ponder.WireConnectionInstructions;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;

public final class RailwayPowerPonderScenes {
    private RailwayPowerPonderScenes() { }

    public static void monorail(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("monorail_feed", "Monorail track power");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(1, 2, 3, 5, 2, 3), Direction.DOWN);
        scene.overlay().showText(90).text("Lay ordinary monorail track and put a feed track on a straight, level section.")
            .pointAt(util.vector().topOf(2, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.world().showSection(util.select().position(3, 1, 1), Direction.DOWN);
        var feed = util.grid().at(2, 2, 3);
        var source = util.grid().at(3, 1, 1);
        var wires = new WireConnectionInstructions(scene);
        var upperSupply = wires.createConnection(new InWorldNode(1, source), new InWorldNode(0, feed), CEEWireTypes.IRON_BUS.get());
        var upperReturn = wires.createConnection(new InWorldNode(0, source), new InWorldNode(1, feed), CEEWireTypes.IRON_BUS.get());
        scene.overlay().showText(120).text("Connect CEE DC positive to the copper-ring contact and negative to the dark-ring contact.")
            .pointAt(util.vector().topOf(2, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        wires.removeConnection(upperSupply);
        wires.removeConnection(upperReturn);
        wires.createConnection(new InWorldNode(1, source), new InWorldNode(2, feed), CEEWireTypes.IRON_BUS.get());
        wires.createConnection(new InWorldNode(0, source), new InWorldNode(3, feed), CEEWireTypes.IRON_BUS.get());
        scene.overlay().showText(110).text("The same pair is available below the beam. Choose the side that clears the train.")
            .pointAt(util.vector().of(2.5, 2, 3.1)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showLine(PonderPalette.RED, util.vector().centerOf(2, 2, 3), util.vector().centerOf(5, 2, 3), 110);
        scene.overlay().showText(110).text("Electric bogeys pick up power along the connected monorail. The line loses voltage with distance and load.")
            .pointAt(util.vector().topOf(4, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(130).text("Touching the powered beam or an exposed live wire causes a shock. Cut the power before working on the line.")
            .colored(PonderPalette.RED).pointAt(util.vector().topOf(4, 2, 3)).placeNearTarget().attachKeyFrame();
    }

    private static void setup(SceneBuilder scene, SceneBuildingUtil util) {
        scene.configureBasePlate(0, 0, 15);
        scene.scaleSceneView(.7f);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(0, 1, 0, 14, 7, 8), Direction.DOWN);
        var wires = new WireConnectionInstructions(scene);
        wires.createCatenaryConnection(util.grid().at(4, 6, 7), util.grid().at(12, 6, 7), CEEWireTypes.STANDARD.get(), 1);
        wires.createConnection(new InWorldNode(1, util.grid().at(1, 1, 4)), new InWorldNode(0, util.grid().at(4, 6, 7)), CEEWireTypes.IRON_BUS.get());
        wires.createConnection(new InWorldNode(0, util.grid().at(1, 1, 4)), new InWorldNode(0, util.grid().at(1, 1, 6)), CEEWireTypes.IRON_BUS.get());
        wires.createCurrentVisualization(new InWorldNode(1, util.grid().at(1, 1, 4)), new InWorldNode(0, util.grid().at(4, 6, 7)), 0, .5f, true);
        floor(scene, util);
    }

    private static void floor(SceneBuilder scene, SceneBuildingUtil util) {
        scene.world().modifyBlockEntity(util.grid().at(6, 2, 7), UnderfloorBlockEntity.class, be -> {
            be.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
            be.setConsumedItem(Blocks.OAK_PLANKS.asItem().getDefaultInstance());
        });
    }

    public static void flow(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("train_power_flow", "From a CEE supply to train traction");
        setup(scene, util);
        scene.world().setBlocks(util.select().fromTo(5, 2, 6, 9, 2, 6), Blocks.AIR.defaultBlockState(), false);
        scene.overlay().showText(160).text("This is a DC railway example, nominally 3000 V. The demonstration source stands for your generators and substation; it does not provide free survival power.")
            .pointAt(util.vector().topOf(1, 1, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(170);
        scene.overlay().showLine(PonderPalette.RED, util.vector().centerOf(1, 1, 4), util.vector().of(4.5, 7.375, 7.5), 160);
        scene.overlay().showLine(PonderPalette.RED, util.vector().of(4.5, 6, 7.5), util.vector().of(7.5, 6, 7.5), 160);
        scene.overlay().showText(160).text("Feed the CEE catenary and raise the pantograph into contact with it. Connect the supply return to a ground rod on suitable earth. Voltage needs a complete circuit.")
            .pointAt(util.vector().topOf(7, 3, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(170);
        scene.overlay().showLine(PonderPalette.RED, util.vector().centerOf(1, 1, 4), util.vector().of(4.5, 7.375, 7.5), 160);
        scene.overlay().showLine(PonderPalette.RED, util.vector().of(4.5, 6, 7.5), util.vector().of(7.5, 6, 7.5), 160);
        scene.overlay().showLine(PonderPalette.BLUE, util.vector().centerOf(8, 2, 7), util.vector().centerOf(1, 1, 6), 160);
        scene.overlay().showText(160).text("Red shows the supply path, blue the return. CEE supplies the train ground return automatically; do not try to attach a wire terminal to a bogey.")
            .pointAt(util.vector().topOf(1, 1, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(170);
        scene.overlay().showText(160).text("The pantograph collects electricity. The VVVF drive controls the CEE motors; each motor permits up to 500 kW. A drive with no motor cannot propel the train.")
            .pointAt(util.vector().centerOf(6, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(170);
        scene.overlay().showText(160).text("Volts describe voltage, amps describe current. Electrical input is volts times amps: 3000 V times 100 A is 300 kW. A voltage reading alone does not prove that enough power is available.")
            .pointAt(util.vector().topOf(7, 3, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(170);
        scene.overlay().showText(160).text("Assemble the carriage at a Create station. Manual controls and schedules use the same power limits. Five seconds after the power is lost the train runs as an ordinary Create train, without the driving HUD, LCDs and announcements.")
            .pointAt(util.vector().topOf(5, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(170);
        scene.markAsFinished();
    }

    public static void budget(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("train_power_budget", "Rated output, electrical input and efficiency");
        setup(scene, util);
        scene.world().setBlocks(util.select().fromTo(5, 2, 6, 9, 2, 6), Blocks.AIR.defaultBlockState(), false);
        scene.overlay().showText(160).text("The drive rating is mechanical output, not electricity drawn from the wire. Input equals output divided by efficiency. The example has one carriage, two motors and no battery charging.")
            .pointAt(util.vector().centerOf(6, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(170);
        scene.overlay().showText(180).text("At 3000 V, a 300 kW GTO drive at 80 percent efficiency needs 375 kW for traction. Add 2 kW carriage auxiliaries: 377 kW total, about 125.7 A.")
            .pointAt(util.vector().centerOf(6, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(190);
        scene.overlay().showText(200).text("Toggle TASC with T, then hold the jump key near a station to use Create's precise stop. Rebind every mascon key, including exit and TASC, in Minecraft's Controls settings.")
            .pointAt(util.vector().topOf(5, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(210);
        scene.overlay().showText(200).text("Returning from a service brake to N, or EB to B8, plays the air-brake release. EB uses air brakes only; service braking can regenerate, and scheduled departures wait one second after release.")
            .pointAt(util.vector().topOf(6, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(210);
        scene.world().setBlock(util.grid().at(6, 2, 7), CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState(), false);
        floor(scene, util);
        scene.overlay().showText(180).text("IGBT: 600 kW at 92 percent. With two motors, full traction and auxiliaries need about 654.2 kW, or 218.1 A at 3000 V.")
            .pointAt(util.vector().centerOf(6, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(190);
        scene.world().setBlock(util.grid().at(6, 2, 7), CTBlocks.UNDERFLOOR_SIC.get().defaultBlockState(), false);
        floor(scene, util);
        scene.overlay().showText(180).text("SiC: 1000 kW at 98 percent. Two motors permit the full rating: about 1022.4 kW including auxiliaries, or 340.8 A at 3000 V. One motor would limit output to 500 kW.")
            .pointAt(util.vector().centerOf(8, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(190);
        scene.overlay().showText(170).text("Higher efficiency saves electricity for equal output. A higher-rated drive at full power can still draw more. At an equal 300 kW output, traction input would be 375, 326.1 and 306.1 kW.")
            .pointAt(util.vector().centerOf(6, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("CTCS requests only the work needed for acceleration or powered cruising. Stronger acceleration adds losses; coasting and parking remove traction demand. Auxiliaries and battery charging remain separate.")
            .pointAt(util.vector().topOf(7, 3, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(170).text("These are ideal examples at the train terminals, before feeder losses. More time at a given power uses more energy; 377 kW for ten seconds is 3.77 MJ.")
            .pointAt(util.vector().topOf(1, 1, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.markAsFinished();
    }

    public static void dynamics(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("train_dynamics", "Acceleration, braking and manufacturer sound selection");
        setup(scene, util);
        scene.overlay().showText(180).text("Aim for 3.0 km/h per second. More motors and VVVF capacity can accelerate the same mass faster, up to 5.0 km/h per second.")
            .pointAt(util.vector().centerOf(6, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(190);
        scene.overlay().showText(180).text("Faster acceleration costs more electricity per unit of acceleration. CTCS stores mass and performance tables at assembly; it does not rescan the moving train.")
            .pointAt(util.vector().topOf(8, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(190);
        scene.overlay().showText(180).text("Schedules brake at up to 4.0 km/h per second. An overloaded train or rain weakens the brake, a descent lengthens the stop and a climb shortens it. Manual mascon control has eight service steps of the same brake, plus a separate emergency brake. Braking still works without traction power.")
            .pointAt(util.vector().topOf(5, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(190);
        scene.overlay().showText(200).text("Z/Q move the handle, and holding one keeps it moving as far as N; E selects EB and X selects N. From EB, Z or X first selects B8, which releases EB even while moving.")
            .pointAt(util.vector().topOf(5, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(210);
        scene.overlay().showText(200).text("The lower-left driving HUD shows the accepted notch, speed, voltage and electrical input. Connect a ZUIKI handle and return it to N. F8 captures its fifteen positions in order while stopped.")
            .pointAt(util.vector().topOf(5, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(210);
        scene.overlay().showText(200).text("Toggle TASC with T, then hold the jump key near a station to use Create's precise stop. Rebind every mascon key, including exit and TASC, in Minecraft's Controls settings.")
            .pointAt(util.vector().topOf(5, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(210);
        scene.overlay().showText(200).text("Returning from a service brake to N, or EB to B8, plays the air-brake release. EB uses air brakes only; service braking can regenerate, and scheduled departures wait one second after release.")
            .pointAt(util.vector().topOf(6, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(210);
        scene.world().setBlock(util.grid().at(6, 2, 7), CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState(), false);
        floor(scene, util);
        scene.overlay().showText(200).text("On a placed IGBT unit, hold a wrench at a side face to select a researched manufacturer and series. Reassemble to use it. Sound selection never upgrades power, efficiency or the hardware generation.")
            .pointAt(util.vector().centerOf(6, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(210);
        scene.markAsFinished();
    }

    public static void capacity(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("train_high_capacity", "High-capacity catenary and feeder wiring");
        setup(scene, util);
        scene.overlay().showText(180).text("Select two CEE catenary-holder terminals with a high-capacity wire spool. The new catenary uses the same pantographs. CEE still limits the length of each individual span.")
            .pointAt(util.vector().of(4.5, 7.375, 7.5)).placeNearTarget().attachKeyFrame();
        scene.idle(190);
        var wires = new WireConnectionInstructions(scene);
        wires.createCatenaryConnection(util.grid().at(4, 6, 7), util.grid().at(12, 6, 7), CTWires.HIGH_CAPACITY.get(), 1);
        scene.overlay().showText(180).text("High-capacity wire has half the resistance of CEE copper, a 2000 A continuous rating and a 30 kV operating limit. It is still a live bare conductor and can overheat or break.")
            .pointAt(util.vector().of(8, 6, 7.5)).placeNearTarget().attachKeyFrame();
        scene.idle(190);
        scene.overlay().showText(200).text("The same spool connects feeder terminals. Upgrade the complete path: generation, high-voltage feeders, transformer capacity, cooling and return wiring. A stronger contact wire alone cannot fix every voltage drop.")
            .pointAt(util.vector().topOf(1, 1, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(210);
        scene.overlay().showText(200).text("The test route feeds a 512-block section from both ends. Substation spacing and wire-span length are different. Match source voltage and polarity, then measure train voltage and current under simultaneous load.")
            .pointAt(util.vector().topOf(7, 3, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(210);
        scene.overlay().showText(180).text("Use CEE's empty spool to recover this wire with its type intact. Breaking a holder drops the matching conductor. Excess current or voltage destroys the wire instead of refunding it.")
            .pointAt(util.vector().of(12.5, 7.375, 7.5)).placeNearTarget().attachKeyFrame();
        scene.idle(190);
        scene.markAsFinished();
    }

    public static void sag(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("train_grid_sag", "Shared feeders, voltage sag and recovery");
        setup(scene, util);
        scene.scaleSceneView(.55f);
        scene.overlay().showText(160).text("CEE calculates real circuit voltage and current. Wires and sources have resistance: more current causes a larger voltage drop. A long or weak feeder can sag even with only one train.")
            .pointAt(util.vector().of(4.5, 7.375, 7.5)).placeNearTarget().attachKeyFrame();
        scene.idle(170);
        scene.world().showSection(util.select().fromTo(4, 1, 9, 12, 7, 14), Direction.DOWN);
        var wires = new WireConnectionInstructions(scene);
        wires.createCatenaryConnection(util.grid().at(4, 6, 11), util.grid().at(12, 6, 11), CEEWireTypes.STANDARD.get(), 1);
        wires.createConnection(new InWorldNode(0, util.grid().at(4, 6, 7)), new InWorldNode(0, util.grid().at(4, 6, 11)), CEEWireTypes.IRON_BUS.get());
        scene.overlay().showText(160).text("A second train on the same feeder adds another load. The shared wire carries both currents, so both trains can lose voltage. A separate, independent supply is not penalized by the global train count.")
            .pointAt(util.vector().topOf(7, 3, 11)).placeNearTarget().attachKeyFrame();
        scene.idle(170);
        scene.overlay().showText(180).text("CTCS uses a resistive load: at 2400 V instead of 3000 V, available electric output is 0.8 squared, or 64 percent. A 300 kW GTO drive then permits about 192 kW, so acceleration and the attainable speed fall.")
            .pointAt(util.vector().centerOf(6, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(190);
        scene.overlay().showText(170).text("At or below CEE's minimum train voltage, normally 1900 V, catenary traction cuts out. Diesel or a charged CEE onboard accumulator can provide backup. The accumulator uses CEE's timed charge system, not an unlimited source.")
            .pointAt(util.vector().topOf(7, 3, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.world().showSection(util.select().fromTo(12, 1, 12, 14, 3, 14), Direction.DOWN);
        wires.createConnection(new InWorldNode(1, util.grid().at(13, 1, 13)), new InWorldNode(0, util.grid().at(12, 6, 11)), CEEWireTypes.IRON_BUS.get());
        wires.createConnection(new InWorldNode(0, util.grid().at(13, 1, 13)), new InWorldNode(0, util.grid().at(14, 1, 13)), CEEWireTypes.IRON_BUS.get());
        wires.createCurrentVisualization(new InWorldNode(1, util.grid().at(13, 1, 13)), new InWorldNode(0, util.grid().at(12, 6, 11)), 0, .5f, true);
        scene.overlay().showLine(PonderPalette.GREEN, util.vector().centerOf(13, 1, 13), util.vector().of(12.5, 7.375, 11.5), 170);
        scene.overlay().showText(170).text("Add a powered substation near the busy section, with matching voltage and polarity. Improve generation, transformer cooling and feeder wiring as needed. An unpowered transformer cannot restore voltage.")
            .pointAt(util.vector().topOf(13, 1, 13)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.overlay().showText(180).text("Read CEE train voltage and current under load. Right-click an assembled CTCS unit for electrical input and the current speed limit. Stationary unit goggles and display links show rated output, not live train consumption.")
            .pointAt(util.vector().centerOf(6, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(190);
        scene.overlay().showText(170).text("Mass and design performance stay saved from assembly; live supply changes usable power. Reassemble after structural changes. Stagger departures or lighten trains to reduce demand; increasing drive rating alone does not strengthen the grid.")
            .pointAt(util.vector().topOf(7, 2, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(180);
        scene.markAsFinished();
    }
}
