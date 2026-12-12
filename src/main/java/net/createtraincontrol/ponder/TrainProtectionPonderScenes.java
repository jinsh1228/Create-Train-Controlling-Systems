package net.createtraincontrol.ponder;

import net.createtraincontrol.registry.CTBlocks;

import com.simibubi.create.content.trains.signal.SignalBlockEntity.SignalState;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createfrontier.registry.FSBlocks;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.element.ElementLink;
import net.createmod.ponder.api.element.WorldSectionElement;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The carriage runs east along x; the 45 km/h sign stands at x = 4 and the end of the section, or a signal, at x = 9. */
public final class TrainProtectionPonderScenes {
    private TrainProtectionPonderScenes() { }

    private static CreateSceneBuilder setup(SceneBuilder builder, SceneBuildingUtil util) {
        var scene = new CreateSceneBuilder(builder);
        scene.configureBasePlate(0, 0, 13);
        scene.scaleSceneView(.7f);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(0, 1, 6, 12, 1, 6), Direction.DOWN);
        scene.idle(10);
        return scene;
    }

    /** Moves the carriage this many blocks east in this many ticks. */
    private static void run(CreateSceneBuilder scene, SceneBuildingUtil util, ElementLink<WorldSectionElement> train, int blocks, int ticks) {
        scene.world().moveSection(train, util.vector().of(blocks, 0, 0), ticks);
        scene.world().animateBogey(util.grid().at(1, 2, 6), -blocks, ticks);
    }

    public static void signs(SceneBuilder builder, SceneBuildingUtil util) {
        builder.title("speed_limit_sign", "Starting and lifting a speed limit");
        var scene = setup(builder, util);
        BlockPos limit = util.grid().at(4, 1, 4);
        BlockPos end = util.grid().at(9, 1, 4);
        Vec3 marker = util.vector().topOf(4, 0, 6).add(0, 3 / 16f, 0);
        AABB spot = new AABB(marker, marker);
        scene.overlay().showControls(marker, Pointing.DOWN, 40).rightClick().withItem(new ItemStack(CTBlocks.SPEED_LIMIT_SIGN.get()));
        scene.idle(6);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.GREEN, spot, spot.move(0, -1 / 16f, 0).inflate(.45f, 1 / 16f, .45f), 110);
        scene.overlay().showText(120).text("Hold the sign, face the way trains run and click the track where the limit starts. Then place the sign nearby, as you would a Create signal.")
            .pointAt(marker).placeNearTarget().attachKeyFrame();
        scene.idle(40);
        scene.world().showSection(util.select().position(limit), Direction.DOWN);
        scene.idle(90);
        scene.overlay().showControls(util.vector().blockSurface(limit, Direction.WEST).add(0, .2, 0), Pointing.LEFT, 60).rightClick();
        scene.overlay().showText(120).text("Hold right-click on the plate to open Value Settings and choose 5 to 400 km/h in steps of 5. The plate shows the figure.")
            .pointAt(util.vector().centerOf(limit).add(0, .2, 0)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        var train = scene.world().showIndependentSection(util.select().fromTo(0, 2, 5, 2, 2, 7), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110).text("A train under a schedule or a TASC stop brakes ahead of the sign and passes it at the limit. No equipment is needed on the train.")
            .pointAt(util.vector().topOf(1, 2, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(30);
        // Quick up to the sign, then at the limit until the last carriage has cleared the end of the section.
        run(scene, util, train, 2, 8);
        scene.idle(8);
        run(scene, util, train, 7, 100);
        scene.idle(30);
        scene.world().showSection(util.select().position(end), Direction.DOWN);
        scene.overlay().showText(90).text("Where the limit ends, place a second sign and set it to End. Its plate turns black and white. The limit holds until the last carriage has passed it.")
            .pointAt(util.vector().centerOf(end).add(0, .2, 0)).placeNearTarget().attachKeyFrame();
        scene.idle(70);
        run(scene, util, train, 1, 4);
        scene.idle(4);
        scene.world().hideIndependentSection(train, Direction.EAST);
        scene.idle(30);
        scene.overlay().showText(110).text("A sign speaks only to trains running the way it was aimed. On track used in both directions, place a pair for each direction.")
            .pointAt(util.vector().topOf(6, 1, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(110).text("A driven train is not slowed by the sign alone: its driving HUD shows the limit. Fit an ATS unit to have the train brake itself.")
            .pointAt(util.vector().centerOf(limit).add(0, .2, 0)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.markAsFinished();
    }

    public static void ats(SceneBuilder builder, SceneBuildingUtil util) {
        builder.title("train_ats", "ATS: braking a driven train by pattern");
        var scene = setup(builder, util);
        BlockPos limit = util.grid().at(4, 1, 4);
        BlockPos signal = util.grid().at(9, 1, 4);
        BlockPos unit = util.grid().at(0, 2, 6);
        scene.world().modifyBlockEntity(unit, UnderfloorBlockEntity.class, be -> {
            be.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
            be.setConsumedItem(Blocks.OAK_PLANKS.asItem().getDefaultInstance());
        });
        var train = scene.world().showIndependentSection(util.select().fromTo(0, 2, 5, 2, 2, 7), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110).text("Fit the underfloor ATS unit to any carriage, then assemble the train again. One unit covers the whole train.")
            .pointAt(util.vector().topOf(unit)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.world().showSection(util.select().position(limit), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(150).text("While you drive, the unit reads the track ahead: the next lower speed limit and the next signal at stop. From the distance left it works out the speed you may still have. That is the pattern.")
            .pointAt(util.vector().centerOf(limit).add(0, .2, 0)).placeNearTarget().attachKeyFrame();
        scene.idle(160);
        scene.overlay().showText(100).text("The limit marker on the driving HUD follows the pattern, so it falls as you near a restriction.")
            .pointAt(util.vector().topOf(1, 2, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(120).text("Run past the pattern and the unit cuts the power and applies the full service brake, B8. It lets go once you are 3 km/h under the pattern.")
            .pointAt(util.vector().topOf(4, 0, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(20);
        run(scene, util, train, 2, 8);
        scene.idle(8);
        run(scene, util, train, 1, 30);
        scene.idle(100);
        scene.world().showSection(util.select().position(signal), Direction.DOWN);
        scene.world().changeSignalState(signal, SignalState.RED);
        scene.idle(10);
        scene.overlay().showText(130).text("Before a signal at stop the pattern reaches zero three blocks short of it. The train is held there until the signal clears.")
            .pointAt(util.vector().centerOf(signal)).placeNearTarget().attachKeyFrame();
        scene.idle(20);
        // The leading end stops at x = 6, three blocks short of the signal at x = 9.
        run(scene, util, train, 1, 40);
        scene.idle(120);
        scene.world().changeSignalState(signal, SignalState.GREEN);
        scene.idle(20);
        run(scene, util, train, 5, 40);
        scene.idle(40);
        scene.world().hideIndependentSection(train, Direction.EAST);
        scene.idle(20);
        scene.overlay().showText(140).text("The ATS lamp on the HUD is green while the unit stands by and red while it brakes. The unit works while the train has power of its own: catenary, a charged battery or a fuelled diesel.")
            .pointAt(util.vector().topOf(6, 1, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(150);
        scene.overlay().showText(130).text("P cuts the unit out, for passing a signal at stop to couple up. The lamp turns amber and nothing brakes for you until you press P again or leave the cab.")
            .pointAt(util.vector().topOf(6, 1, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(140);
        scene.overlay().showText(120).text("Schedules follow speed limits without the unit and obey signals as Create has them. E still applies the emergency brake at any time.")
            .pointAt(util.vector().centerOf(signal)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.markAsFinished();
    }

    public static void compressor(SceneBuilder builder, SceneBuildingUtil util) {
        builder.title("train_compressor", "Underfloor air compressor");
        var scene = setup(builder, util);
        BlockPos unit = util.grid().at(0, 2, 6);
        scene.world().modifyBlockEntity(unit, UnderfloorBlockEntity.class, be -> {
            be.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
            be.setConsumedItem(Blocks.OAK_PLANKS.asItem().getDefaultInstance());
        });
        scene.world().showIndependentSection(util.select().fromTo(0, 2, 5, 2, 2, 7), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110).text("Fit the underfloor compressor to a carriage, then assemble the train again. It refills the main reservoir, the air supply for the brakes and doors.")
            .pointAt(util.vector().topOf(unit)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(130).text("While the train has power, a compressor starts below 780 kPa and stops at 880 kPa. Power is the line, the battery or a running diesel. Each one draws 11 kW.")
            .pointAt(util.vector().topOf(unit)).placeNearTarget().attachKeyFrame();
        scene.idle(140);
        scene.overlay().showText(110).text("A train without a compressor starts with a full reservoir but can never refill it, and every brake application uses air up.")
            .pointAt(util.vector().topOf(1, 2, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(120).text("Below 640 kPa the traction is cut. Lower still, the air brake weakens. Fit one to every train you drive.")
            .pointAt(util.vector().topOf(1, 2, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.markAsFinished();
    }

    public static void resistance(SceneBuilder builder, SceneBuildingUtil util) {
        builder.title("train_resistance_controller", "Resistance controller");
        var scene = setup(builder, util);
        BlockPos unit = util.grid().at(0, 2, 6);
        scene.world().modifyBlockEntity(unit, UnderfloorBlockEntity.class, be -> {
            be.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
            be.setConsumedItem(Blocks.OAK_PLANKS.asItem().getDefaultInstance());
        });
        scene.world().showIndependentSection(util.select().fromTo(0, 2, 5, 2, 2, 7), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110).text("The resistance controller is a cam-switched controller: 300 kW rated, 2,500 kg, and cheap enough for an early train. Pair it with traction motors and assemble again.")
            .pointAt(util.vector().topOf(unit)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(130).text("Its efficiency is 50 percent. Half the line power is burned in the starting resistors, so it draws twice the power it delivers.")
            .pointAt(util.vector().topOf(unit)).placeNearTarget().attachKeyFrame();
        scene.idle(140);
        scene.overlay().showText(110).text("It cannot regenerate. Its share of the train brakes with air only, and a train with inverters and resistors regenerates with the inverter share alone.")
            .pointAt(util.vector().topOf(1, 2, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(120).text("Replace it with a GTO, IGBT or SiC VVVF inverter for efficiency and regenerative braking.")
            .pointAt(util.vector().topOf(1, 2, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.markAsFinished();
    }
}
