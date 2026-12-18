package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.util.UUID;
import net.createfrontier.CreateFrontier;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.SpeedLimitPoint;
import net.createtraincontrol.train.TrainAssembly;
import net.createtraincontrol.train.TrainAssemblyData;
import net.createtraincontrol.train.TrainBraking;
import net.createtraincontrol.train.TrainProtection;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class TrainProtectionGameTests {
    @GameTest(template = "test_empty")
    public static void patternFallsTowardARestrictionAndAtsHoldsUntilClearlyUnderIt(GameTestHelper h) {
        double rate = TrainBraking.SERVICE * TrainProtection.MARGIN;
        double limit = 45 / 72d;
        h.assertTrue(TrainProtection.curve(limit, rate, 0) == limit && TrainProtection.curve(limit, rate, -5) == limit, "At the sign and past it the pattern is the limit");
        double far = TrainProtection.curve(limit, rate, 100);
        h.assertTrue(far > limit && Math.abs(far * far - 2 * rate * 100 - limit * limit) < 1e-12, "Braking at the pattern's rate from the pattern arrives at the limit");
        h.assertTrue(TrainProtection.curve(0, rate, 0) == 0 && TrainProtection.curve(TrainProtection.NONE, rate, 10) == TrainProtection.NONE,
            "A stop ends at zero, and a sign that lifts the limit never lowers the pattern");
        h.assertTrue(!TrainProtection.brakes(false, limit, limit) && TrainProtection.brakes(false, limit + .001, limit), "ATS applies only past the pattern");
        h.assertTrue(TrainProtection.brakes(true, limit - TrainProtection.RELEASE / 2, limit) && !TrainProtection.brakes(true, limit - TrainProtection.RELEASE, limit),
            "It lets go 3 km/h under the pattern");
        h.assertTrue(TrainProtection.bell(1, 2) && TrainProtection.bell(2, 1) && !TrainProtection.bell(0, 2) && !TrainProtection.bell(2, 0)
            && !TrainProtection.bell(0, 1) && !TrainProtection.bell(2, 2) && TrainProtection.bell(3, 2) && !TrainProtection.bell(2, 3)
            && !TrainProtection.bell(1, 3) && !TrainProtection.bell(3, 1),
            "the bell rings when ATS applies or lets go, not when the unit appears or goes or the driver cuts it out");
        h.assertTrue(TrainProtection.brakes(true, 0, 0) && !TrainProtection.brakes(false, 0, 0) && !TrainProtection.brakes(true, 0, TrainProtection.NONE),
            "A train stopped at a signal stays held until the signal clears; a train that stopped by itself is not braked");
        var sign = new SpeedLimitPoint();
        h.assertTrue(sign.speed() == TrainProtection.NONE, "A sign set to END lifts the limit");
        sign.limit(45);
        h.assertTrue(sign.speed() == limit, "Signs count in km/h; trains in blocks per tick");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void atsUnitsAndPassedLimitsSurviveSaving(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_ATS.get().defaultBlockState());
        try {
            TrainTraction.update(h.getLevel(), rig.train());
            var state = TrainTraction.state(rig.train());
            h.assertTrue(state.ats && state.assembly.cars().getFirst().ats() == 1, "An ATS unit aboard is counted at assembly");
            var saved = state.assembly.save();
            h.assertTrue(TrainAssembly.load(saved).cars().getFirst().ats() == 1, "The count is kept in the saved table");
            saved.getList("Cars", 10).getCompound(0).putIntArray("Equipment", new int[] {0, 0, 0, 0, 0, 0});
            h.assertTrue(TrainAssembly.load(saved).cars().getFirst().ats() == 0, "Tables saved before ATS units load without one");
            // Limits are saved on the train's row of the assembly table.
            var data = new TrainAssemblyData();
            UUID limited = rig.train().id;
            data.getOrCapture(h.getLevel(), rig.train());
            data.limits(limited, new double[] {45 / 72d, TrainProtection.NONE});
            var restored = TrainAssemblyData.load(data.save(new CompoundTag(), h.getLevel().registryAccess()), h.getLevel().registryAccess());
            h.assertTrue(Math.abs(restored.limits(limited)[0] - 45 / 72d) < 1e-12 && restored.limits(limited)[1] == TrainProtection.NONE,
                "Limits a train is under are restored, at their value in km/h");
            h.assertTrue(restored.limits(UUID.randomUUID())[0] == TrainProtection.NONE, "A train that has passed no sign is under no limit");
        } finally {
            TrainTraction.invalidate(rig.train());
            rig.entities().forEach(entity -> entity.discard());
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void limitsHoldOnTrainsTickedOffTheServerThread(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        var train = rig.train();
        TrainTraction.update(h.getLevel(), train);
        double limit = 10 / 72d;
        TrainTraction.state(train).protection.restore(new double[] {limit, limit});
        var station = com.simibubi.create.content.trains.graph.EdgePointType.STATION.create();
        station.setId(java.util.UUID.randomUUID());
        train.navigation.destination = station;
        com.simibubi.create.Create.RAILWAYS.trains.put(train.id, train);
        double[] target = {Double.NaN};
        try {
            // Create Threaded Trains moves trains on its own threads, outside NeoForge's server thread group.
            var worker = new Thread(new ThreadGroup("threaded trains"), () -> {
                TrainProtection.survey(train);
                target[0] = TrainProtection.target(train, 1);
            }, "train worker");
            worker.start();
            worker.join(10_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            train.navigation.destination = null;
            com.simibubi.create.Create.RAILWAYS.trains.remove(train.id);
        }
        h.assertTrue(Math.abs(target[0] - limit) < 1e-9, "A scheduled train ticked off the server thread still keeps to the passed limit: " + target[0]);
        h.succeed();
    }
}
