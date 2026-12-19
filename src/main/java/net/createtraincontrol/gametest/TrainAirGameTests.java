package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;

import net.createfrontier.CreateFrontier;
import net.createtraincontrol.train.TrainAir;
import net.createtraincontrol.train.TrainAssembly;
import net.createtraincontrol.train.TrainPerformance;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class TrainAirGameTests {
    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 1e-6;
    }

    @GameTest(template = "test_empty")
    public static void serviceBrakeBlendsRegenerationAndAir(GameTestHelper h) {
        var air = new TrainAir();
        h.assertTrue(near(air.blend(5, false, 4, 1), 5) && near(air.regenShare(), .8), "B8 with 4 km/h/s of regeneration is 5.0 in all");
        air.tick(.05, 8, 1, true, 1);
        h.assertTrue(near(air.brakeCylinder(), 100), "The air share of 1 km/h/s fills the cylinders to 100 kPa");
        air = new TrainAir();
        h.assertTrue(near(air.blend(5, false, 0, 1), 4) && near(air.regenShare(), 0), "B8 without regeneration is the 4.0 of air alone");
        air.tick(.05, 8, 1, true, 1);
        h.assertTrue(near(air.brakeCylinder(), 400), "Full service air is 400 kPa");
        h.assertTrue(near(air.blend(5, false, 9, 2), 5), "Regeneration alone may carry the whole demand");
        air.tick(.05, 8, 1, true, 2);
        h.assertTrue(near(air.brakeCylinder(), 0), "Cylinders empty when regeneration carries it");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void emergencyIsAirOnly(GameTestHelper h) {
        var air = new TrainAir();
        h.assertTrue(near(air.blend(4.5, true, 9, 1), 4.5) && near(air.regenShare(), 0), "EB is 4.5 of air even where regeneration is available");
        air.tick(.05, 8, 1, true, 1);
        h.assertTrue(near(air.brakeCylinder(), 450), "EB fills the cylinders to 450 kPa");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void lowReservoirWeakensTheBrake(GameTestHelper h) {
        var air = new TrainAir();
        air.mainReservoir(500);
        h.assertTrue(near(air.blend(5, false, 0, 1), 3.5), "MR 500 kPa fills the cylinders to 350 kPa at most");
        air.tick(.05, 8, 0, true, 1);
        h.assertTrue(near(air.brakeCylinder(), 350), "The cylinders hold the attainable pressure");
        air.tick(.05, 8, 0, true, 4);
        h.assertTrue(near(air.brakeCylinder(), 0), "A target nobody renewed lapses");
        h.succeed();
    }

    /** A train easing into a stop renews its brake demand every other tick: that is one application, not a refill per renewal. */
    @GameTest(template = "test_empty")
    public static void brakeDemandRenewedEveryOtherTickSpendsTheReservoirOnce(GameTestHelper h) {
        var air = new TrainAir();
        // The train's tick settles the air first and then asks for the brake, as in the game.
        for (int tick = 1; tick <= 200; tick++) {
            air.tick(.05, 1, 0, true, tick);
            if (tick % 2 == 1) {
                air.blend(5, false, 0, tick);
            }
        }
        h.assertTrue(near(air.brakeCylinder(), 400), "The cylinders stay applied between renewals");
        // 400 kPa of BC from the reservoir once (24 kPa), then only the leak over 10 s.
        double spent = TrainAir.FULL - air.mainReservoir();
        double expected = 400 * TrainAir.BC_VOLUME / TrainAir.MR_VOLUME + TrainAir.LEAK * 10 / TrainAir.MR_VOLUME;
        h.assertTrue(Math.abs(spent - expected) < 1, "The reservoir pays for one application, not one per renewal: " + spent + " vs " + expected);
        air.tick(.05, 1, 0, true, 204);
        h.assertTrue(near(air.brakeCylinder(), 0), "A demand nobody renews still lapses");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void governorKeepsTheReservoirBetween780And880(GameTestHelper h) {
        var air = new TrainAir();
        air.mainReservoir(790);
        air.tick(.05, 8, 1, true, 1);
        h.assertTrue(!air.compressorRunning(), "Above 780 the compressor stays off");
        air.mainReservoir(770);
        air.tick(.05, 8, 1, true, 2);
        h.assertTrue(air.compressorRunning() && near(air.compressorWatts(), 11_000), "Below 780 it starts and draws 11 kW");
        for (int i = 3; i < 2000 && air.compressorRunning(); i++) {
            air.tick(.05, 8, 1, true, i);
        }
        h.assertTrue(!air.compressorRunning() && near(air.mainReservoir(), 880), "It stops at 880");
        air.mainReservoir(700);
        air.tick(.05, 8, 1, false, 3000);
        h.assertTrue(!air.compressorRunning(), "Without power it does not run");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void withoutCompressorTheReservoirRunsDownAndCutsTraction(GameTestHelper h) {
        var air = new TrainAir();
        long now = 0;
        int applications = 0;
        while (!air.powerCut() && applications < 100) {
            air.blend(5, false, 0, ++now);
            air.tick(.05, 8, 0, true, now);
            air.tick(.05, 8, 0, true, now + 5);
            now += 5;
            applications++;
        }
        h.assertTrue(air.powerCut() && air.mainReservoir() < 640 && applications > 3, "Repeated applications drain MR below 640 and cut traction");
        h.assertTrue(air.mainReservoir() < TrainAir.FULL, "Air is spent");
        double low = air.mainReservoir();
        air.tick(10, 8, 0, true, now + 10);
        h.assertTrue(air.powerCut() && air.mainReservoir() <= low, "Without a compressor the traction stays cut");
        air.mainReservoir(600);
        for (int i = 0; i < 4000; i++) {
            air.tick(.05, 8, 1, true, now + 20 + i);
            if (i == 0) {
                h.assertTrue(air.powerCut(), "Starting to refill does not restore traction below 690");
            }
            if (air.mainReservoir() >= 689 && air.mainReservoir() < 690) {
                h.assertTrue(air.powerCut(), "Still cut just below 690");
            }
        }
        h.assertTrue(!air.powerCut() && air.mainReservoir() > 870, "A compressor refills the reservoir and restores traction");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void carSavesCompressorsAndLoadsLegacyTables(GameTestHelper h) {
        var car = new TrainAssembly.Car(1000, 1, 1, 2, 3, 4, 5, 6, 7, "igbt");
        var saved = new TrainAssembly(java.util.List.of(car), TrainPerformance.assemble(1000, 0), 0, .8, true, "test").save();
        var equipment = saved.getList("Cars", 10).getCompound(0);
        h.assertTrue(equipment.getIntArray("Equipment").length == 9, "Nine counts are saved");
        h.assertTrue(TrainAssembly.load(saved).cars().getFirst().compressors() == 7, "The compressors survive a round trip");
        equipment.putIntArray("Equipment", new int[] {1, 1, 2, 3, 4, 5, 6});
        var legacy = TrainAssembly.load(saved).cars().getFirst();
        h.assertTrue(legacy.compressors() == 0 && legacy.ats() == 6, "Seven counts load without a compressor");
        h.succeed();
    }
}
