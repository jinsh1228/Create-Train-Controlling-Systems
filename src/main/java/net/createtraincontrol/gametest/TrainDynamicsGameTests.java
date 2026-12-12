package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import net.createfrontier.CreateFrontier;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.MasconNotch;
import net.createtraincontrol.train.TrainBraking;
import net.createtraincontrol.train.TrainPerformance;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class TrainDynamicsGameTests {
    @GameTest(template = "test_empty")
    public static void assemblyCalibratesReferenceAccelerationAndLimitsAdditionalPower(GameTestHelper h) {
        var normal = TrainPerformance.assemble(40000, 300000);
        double normalRate = normal.accelerationAt(300000, 0) * 400 * 3.6;
        var strong = TrainPerformance.assemble(40000, 1200000);
        double strongRate = strong.accelerationAt(1200000, 0) * 400 * 3.6;
        h.assertTrue(normalRate > 2.8 && normalRate < 3.1, "40 t / 300 kW starts around the 3 km/h/s reference: " + normalRate);
        h.assertTrue(strongRate > normalRate && strongRate > 4.99 && strongRate <= 5.000001,
            "More installed output raises acceleration up to 5 km/h/s: " + strongRate);
        for (int p = 0; p <= 32; p++) {
            for (int v = 0; v <= 32; v++) {
                double rate = strong.accelerationAt(1200000d * p / 32, strong.nominalSpeed() * v / 32) * 400 * 3.6;
                h.assertTrue(rate >= 0 && rate <= 5.000001, "All interpolated operating points respect the acceleration limit");
            }
        }
        double requested = strong.requestedWatts(1200000, 0, strong.nominalSpeed());
        h.assertTrue(requested > 300000 && requested < 1200000,
            "Capped acceleration does not request unused installed power: " + requested);
        h.assertTrue(strong.requestedWatts(1200000, .5, 0) == 0, "Braking has no positive traction demand");
        h.assertTrue(strong.requestedWatts(1200000, 0, 0) == 0, "A stopped train has no positive traction demand");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void accelerationCostPerUnitOfAccelerationIncreasesAndLegacyMassIsKept(GameTestHelper h) {
        double atOne = TrainPerformance.accelerationLoss(1d / 3.6);
        double atThree = TrainPerformance.accelerationLoss(3d / 3.6);
        double atFive = TrainPerformance.accelerationLoss(5d / 3.6);
        h.assertTrue(atOne < atThree && atThree < atFive && atFive / atThree > 1.5,
            "Power per unit acceleration grows with acceleration, rather than adding a fixed hotel load");
        var original = TrainPerformance.assemble(40000, 300000);
        var legacy = original.save();
        legacy.remove("Version");
        var migrated = TrainPerformance.load(legacy);
        h.assertTrue(migrated.kilograms() == original.kilograms() && migrated.ratedWatts() == original.ratedWatts(),
            "One-time legacy table migration retains saved block mass and installed rating");
        var restored = TrainPerformance.load(migrated.save());
        h.assertTrue(restored.accelerationAt(300000, .3) == migrated.accelerationAt(300000, .3)
            && restored.secondsTo95() == migrated.secondsTo95(), "Updated tables load without recomputing the train");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void pairedDrivesRaiseNativeTopSpeedWithoutWeightOrFixedSpeedCaps(GameTestHelper h) {
        var motor = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        for (var block : java.util.List.of(CTBlocks.UNDERFLOOR_GTO, CTBlocks.UNDERFLOOR_IGBT, CTBlocks.UNDERFLOOR_SIC)) {
            double previous = 0;
            for (int count : new int[] {1, 2, 4, 8}) {
                var equipment = new java.util.ArrayList<net.minecraft.world.level.block.state.BlockState>();
                for (int i = 0; i < count; i++) {
                    equipment.add(block.get().defaultBlockState());
                    equipment.add(motor);
                    equipment.add(motor);
                }
                var states = equipment.toArray(net.minecraft.world.level.block.state.BlockState[]::new);
                var light = TrainTractionGameTests.rig(h, 1, states);
                var heavy = TrainTractionGameTests.rig(h, 1, states);
                TrainTractionGameTests.body(light, 0, net.minecraft.world.level.block.Blocks.OAK_PLANKS.defaultBlockState(), 100);
                TrainTractionGameTests.body(h, heavy, 0, net.minecraft.world.level.block.Blocks.IRON_BLOCK.defaultBlockState(), 400_000d);
                for (var rig : java.util.List.of(light, heavy)) {
                    ((com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension)rig.train()).getElectricTrainData().hasCreativeSource = true;
                    net.createtraincontrol.train.TrainTraction.update(h.getLevel(), rig.train());
                }
                var a = net.createtraincontrol.train.TrainTraction.state(light.train()).assembly.performance();
                var b = net.createtraincontrol.train.TrainTraction.state(heavy.train()).assembly.performance();
                h.assertTrue(a.kilograms() < b.kilograms() && a.nominalSpeed() == b.nominalSpeed()
                    && light.train().maxSpeed() == heavy.train().maxSpeed(),
                    "Equal VVVF/motor counts keep both saved and native speed identical across body weights");
                h.assertTrue(a.nominalSpeed() > previous && a.accelerationAt(a.ratedWatts(), .5) > b.accelerationAt(b.ratedWatts(), .5),
                    "Every paired expansion raises top speed while the heavier train accelerates more slowly");
                h.assertTrue(a.maximumSpeed(a.ratedWatts() / 2) == b.maximumSpeed(b.ratedWatts() / 2)
                    && a.maximumSpeed(a.ratedWatts() / 2) < a.nominalSpeed(),
                    "Reduced supply still lowers speed without reintroducing a weight penalty");
                previous = a.nominalSpeed();
                if (count == 8) {
                    double oldCap = Math.max(160d / 72,
                        com.simibubi.create.infrastructure.config.AllConfigs.server().trains.poweredTrainTopSpeed.getF() / 20);
                    h.assertTrue(light.train().maxSpeed() > oldCap, "Installed equipment can exceed both former fixed speed caps");
                    light.train().speed = oldCap;
                    light.train().targetSpeed = light.train().maxSpeed();
                    for (int i = 0; i < 20; i++) {
                        light.train().approachTargetSpeed(1);
                        net.createtraincontrol.train.TrainTraction.update(h.getLevel(), light.train());
                    }
                    h.assertTrue(light.train().speed > oldCap, "Actual native acceleration crosses the old cap, not only the displayed maximum");
                }
            }
        }
        var single = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_SIC.get().defaultBlockState(), motor, motor);
        var unmatched = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_SIC.get().defaultBlockState(), CTBlocks.UNDERFLOOR_SIC.get().defaultBlockState(), motor, motor);
        net.createtraincontrol.train.TrainTraction.update(h.getLevel(), single.train());
        net.createtraincontrol.train.TrainTraction.update(h.getLevel(), unmatched.train());
        h.assertTrue(net.createtraincontrol.train.TrainTraction.state(single.train()).assembly.performance().nominalSpeed()
            == net.createtraincontrol.train.TrainTraction.state(unmatched.train()).assembly.performance().nominalSpeed(),
            "An inverter without matching motor capacity does not invent usable output or top speed");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void oldWeightLimitedSpeedTablesMigrateOnceFromSavedMeasurements(GameTestHelper h) {
        var current = TrainPerformance.assemble(800_000, 2_400_000);
        var old = current.save();
        old.putInt("Version", 2);
        var speeds = old.getIntArray("SpeedTable");
        java.util.Arrays.fill(speeds, Float.floatToIntBits(.5f));
        old.putIntArray("SpeedTable", speeds);
        var migrated = TrainPerformance.load(old);
        h.assertTrue(migrated.kilograms() == 800_000 && migrated.ratedWatts() == 2_400_000
            && migrated.nominalSpeed() == current.nominalSpeed() && migrated.nominalSpeed() > 160d / 72,
            "Version 2 migration discards the old weight and fixed speed ceiling while keeping saved mass and equipment rating");
        h.assertTrue(migrated.save().getInt("Version") == 3, "Migrated tables persist the new model version");
        var restored = TrainPerformance.load(migrated.save());
        h.assertTrue(restored.nominalSpeed() == migrated.nominalSpeed() && restored.secondsTo95() == migrated.secondsTo95(),
            "Subsequent loads retain the exact precomputed tables");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void underfloorAndNativeCeeMotorsSumWithoutCountingInvertersTwice(GameTestHelper h) {
        var nativeMotor = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
            net.minecraft.resources.ResourceLocation.parse("electroenergetics:red_electric_motor")).defaultBlockState();
        var underfloor = CTBlocks.UNDERFLOOR_MOTOR.get().defaultBlockState();
        h.assertTrue(underfloor.is(com.george_vi.electroenergetics.CEETags.TRAIN_ELECTRIC_MOTOR), "Native CEE also recognizes the underfloor motor");
        double speed = -1;
        for (var pair : java.util.List.of(new net.minecraft.world.level.block.state.BlockState[]{nativeMotor, nativeMotor},
            new net.minecraft.world.level.block.state.BlockState[]{underfloor, underfloor},
            new net.minecraft.world.level.block.state.BlockState[]{nativeMotor, underfloor})) {
            var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_SIC.get().defaultBlockState(), pair[0], pair[1]);
            TrainTraction.update(h.getLevel(), rig.train());
            var assembly = TrainTraction.state(rig.train()).assembly;
            h.assertTrue(assembly.cars().getFirst().motors() == 2 && assembly.ratedElectric() == 1_000_000,
                "Either two native, two underfloor or a mixed pair supplies 1000 kW without counting the VVVF as a motor");
            double current = assembly.performance().nominalSpeed();
            h.assertTrue(speed < 0 || speed == current, "All equivalent motor pairs have the same equipment-based top speed");
            speed = current;
            h.assertTrue(net.createtraincontrol.train.TrainAssembly.load(assembly.save()).cars().getFirst().motors() == 2,
                "Mixed motor counts persist across assembly-data reload");
        }
        var single = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_SIC.get().defaultBlockState(), underfloor);
        TrainTraction.update(h.getLevel(), single.train());
        h.assertTrue(TrainTraction.state(single.train()).ratedElectric == 500_000
            && TrainTraction.state(single.train()).assembly.performance().nominalSpeed() < speed,
            "One underfloor motor has the same 500 kW limit as one native motor");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void overloadAndAdhesionLimitTheBrakes(GameTestHelper h) {
        double perBogey = net.createtraincontrol.train.TractionConfig.BRAKE_BOGEY_KG.get();
        double service = TrainBraking.SERVICE;
        h.assertTrue(TrainBraking.grip(perBogey * 4, 4) == 1 && TrainBraking.grip(perBogey, 4) == 1,
            "Trains up to the rated load per bogey keep the full rate, and lighter ones do not exceed it");
        h.assertTrue(Math.abs(TrainBraking.grip(perBogey * 5, 4) - .8) < 1e-12 && TrainBraking.grip(perBogey * 100, 4) == TrainBraking.OVERLOAD_FLOOR,
            "An overloaded train brakes in proportion to its load, down to the floor");
        h.assertTrue(TrainBraking.rate(service, 1, 0, 80 / 72d, 0) == service && TrainBraking.rate(service, 1, 0, 160 / 72d, 0) < service
            && TrainBraking.rate(MasconNotch.brake(MasconNotch.EMERGENCY), 1, 0, 140 / 72d, 0) < MasconNotch.brake(MasconNotch.EMERGENCY),
            "Dry rails carry the full service brake at 80 km/h, but not at 160 km/h, and not the emergency brake at 140 km/h");
        double wet = TrainBraking.rate(service, 1, 1, 80 / 72d, 0) * 400 * 3.6;
        h.assertTrue(Math.abs(wet - 2.911) < .001 && TrainBraking.rate(service, 1, 1, 20 / 72d, 0) == service
            && Math.abs(TrainBraking.rate(service, 1, .5, 80 / 72d, 0) * 400 * 3.6 - 4) < 1e-9,
            "Rain or snow under every carriage halves the adhesion, which matters at speed and not at 20 km/h: " + wet + " km/h/s at 80 km/h");
        h.assertTrue(TrainBraking.rate(service, TrainBraking.OVERLOAD_FLOOR, 1, 0, -Math.sqrt(.5)) > 0
            && TrainBraking.rate(service, 1, 1, 300 / 72d, -Math.sqrt(.5)) == 0,
            "Full service braking holds an overloaded train on the steepest wet descent, but cannot slow one at 300 km/h there");
        h.assertTrue(Math.abs(TrainBraking.effective(service, 1, 0, 80 / 72d, 0) - service) < 1e-12, "A brake that does not change with speed is planned as it is");
        for (double climb : new double[] {0, -.2}) {
            double speed = 120 / 72d;
            double distance = 0;
            while (speed > 0) {
                double next = Math.max(0, speed - TrainBraking.rate(service, 1, 1, speed, climb));
                distance += (speed + next) / 2;
                speed = next;
            }
            double planned = 120 / 72d * 120 / 72d / 2 / TrainBraking.effective(service, 1, 1, 120 / 72d, climb);
            h.assertTrue(Math.abs(planned / distance - 1) < .01,
                "The rate given to Create stops in the distance the speed-dependent brake needs: " + planned + " / " + distance);
        }
        var train = TrainTractionGameTests.rig(h, 2, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState()).train();
        TrainTraction.update(h.getLevel(), train);
        h.assertTrue(Math.abs(train.acceleration() - service) < 1e-9, "A light train on no track keeps the common 4.0 km/h/s");
        var heavy = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        TrainTractionGameTests.body(h, heavy, 0, net.minecraft.world.level.block.Blocks.IRON_BLOCK.defaultBlockState(), 40_000d);
        TrainTraction.update(h.getLevel(), heavy.train());
        double kilograms = TrainTraction.state(heavy.train()).assembly.performance().kilograms();
        h.assertTrue(kilograms > perBogey && Math.abs(heavy.train().acceleration() - service * TrainBraking.grip(kilograms, 1)) < 1e-9,
            "The assembled weight sets the rate Create brakes and plans with: " + kilograms + " kg");
        h.succeed();
    }

    /** Steps the stop the way Create's navigation does: full speed until its v²/2a reaches the stop, then the brake. */
    @GameTest(template = "test_empty")
    public static void navigationStopsAreDownToACrawlBeforeTheStopInAnyWeather(GameTestHelper h) {
        double service = TrainBraking.SERVICE;
        // The wetness the stop is planned with, the wetness of the rails far from the stop, and that of the last 150 blocks.
        double[][] weather = {{0, 0, 0}, {1, 1, 1}, {1, 0, 0}, {1, 0, 1}};
        for (double[] wet : weather) {
            for (int kmh : new int[] {40, 80, 120, 160}) {
                for (int phase = 0; phase < 8; phase++) {
                    double speed = kmh / 72d;
                    double distance = 3000 + speed * phase / 8;
                    double least = 1;
                    boolean braked = false;
                    boolean released = false;
                    while (distance > 0) {
                        double planned = TrainBraking.effective(service, 1, wet[0], speed, 0);
                        if (distance + .25 <= speed * speed / 2 / TrainBraking.scheduled(planned, speed)) {
                            double rails = distance > 150 ? wet[1] : wet[2];
                            double now = TrainBraking.rate(service, 1, rails, speed, 0);
                            double lost = TrainBraking.approach(now, TrainBraking.rate(service, 1, wet[0], speed, 0), planned,
                                TrainBraking.ROLLING, speed, distance);
                            if (speed > 10 / 72d) {
                                least = Math.min(least, lost / now);
                            }
                            speed -= lost;
                            braked = true;
                        } else {
                            released |= braked;
                        }
                        distance -= speed;
                    }
                    String run = kmh + " km/h, planned wet " + wet[0] + ", rails " + wet[1] + " then " + wet[2];
                    h.assertTrue(speed <= TrainBraking.CRAWL + 1e-12 && speed > TrainBraking.CRAWL * .5,
                        "The train passes the stop at a crawl: " + speed * 72 + " km/h from " + run);
                    h.assertTrue(!released, "Create never finds room to power again once the stop has begun: " + run);
                    h.assertTrue(wet[0] != wet[1] || least > .85, "A stop in the planned weather keeps most of the brake on: " + least + " from " + run);
                }
            }
        }
        h.assertTrue(Math.abs(TrainBraking.scheduled(service, 0) - TrainBraking.scheduled(service, TrainBraking.CRAWL)) < 1e-15
            && TrainBraking.scheduled(service, 0) > 0, "A standing train still gets a rate Create can divide by");
        h.assertTrue(TrainBraking.approach(service, service, service, 0, TrainBraking.CRAWL, 5) == 0
            && TrainBraking.approach(service, service, service, 0, 2 * TrainBraking.CRAWL, 0) == service
            && Math.abs(TrainBraking.approach(service, service, service, 0, TrainBraking.CRAWL + service / 2, 0) - service / 2) < 1e-15,
            "The brake leaves the crawl alone, and a train late at the stop takes the whole brake down to the crawl and no further");
        double climbing = TrainBraking.approach(service, service, service, service / 2, 40 / 72d, 4000);
        h.assertTrue(climbing == service / 2, "With distance to spare the train loses what it would with the brake off, not less: " + climbing);
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void manualReverseAndAutomaticBrakeUseTheSameSlowerStoppingRate(GameTestHelper h) {
        for (boolean reverse : new boolean[] {false, true}) {
            var train = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState()).train();
            train.speed = reverse ? -80d / 72 : 80d / 72;
            train.targetSpeed = reverse ? 1 : 0;
            int ticks = 0;
            double distance = 0;
            while (Math.abs(train.speed) > 1e-9 && ticks < 500) {
                double before = Math.abs(train.speed);
                train.approachTargetSpeed(reverse ? 2 : 1);
                double after = Math.abs(train.speed);
                h.assertTrue(before - after <= TrainPerformance.BRAKING_ACCELERATION / 400 + 1e-8,
                    "Manual reverse input cannot double service braking");
                distance += (before + after) / 2;
                ticks++;
            }
            h.assertTrue(ticks >= 399 && ticks <= 401 && distance > 221 && distance < 224,
                "80 km/h stops in about 20 s / 222 m in either direction: " + ticks + " ticks, " + distance + " m");
        }
        h.succeed();
    }
}
