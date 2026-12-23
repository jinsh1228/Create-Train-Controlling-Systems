package net.createtraincontrol.gametest;

import com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.infrastructure.config.AllConfigs;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.train.TrainBrakeRelease;
import net.createtraincontrol.train.TrainMascon;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** A train without this mod's power runs as Create runs it; the driving display, the LCDs and the announcements need the power. */
@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TrainFallbackGameTests {
    private static final int LAPSED = TrainTraction.POWER_GRACE + 10;

    private TrainFallbackGameTests() { }

    private static void assertNative(GameTestHelper h, Train train, String when) {
        var trains = AllConfigs.server().trains;
        train.fuelTicks = 0;
        double slow = train.maxSpeed();
        train.fuelTicks = 100;
        h.assertTrue(!TrainTraction.managed(train) && Math.abs(slow - trains.trainTopSpeed.getF() / 20) < 1e-6
                && Math.abs(train.maxSpeed() - trains.poweredTrainTopSpeed.getF() / 20) < 1e-6
                && Math.abs(train.maxTurnSpeed() - trains.poweredTrainTurningTopSpeed.getF() / 20) < 1e-6
                && Math.abs(train.acceleration() - trains.poweredTrainAcceleration.getF() / 400) < 1e-9,
            when + ": Create's own speeds and acceleration apply, solid fuel included: " + slow * 20 + " / " + train.maxSpeed() * 20);
        double speed = train.speed;
        train.speed = 0;
        train.targetSpeed = train.maxSpeed();
        train.approachTargetSpeed(1);
        h.assertTrue(Math.abs(train.speed - train.acceleration()) < 1e-9, when + ": the train gains Create's full acceleration: " + train.speed);
        train.speed = speed;
        train.targetSpeed = speed;
        train.burnFuel();
        h.assertTrue(train.fuelTicks == 99, when + ": Create burns its own fuel: " + train.fuelTicks);
        h.assertTrue(TrainBrakeRelease.doors(train) == 0 && !TrainBrakeRelease.beforeDeparture(train) && TrainMascon.session(train) == null,
            when + ": Create decides the doors and the departure");
        var view = TrainTraction.view(train);
        h.assertTrue(!TrainTraction.supplied(train) && !view.powered() && !view.managed(),
            when + ": the LCDs, the announcements and the driving display have nothing to run on");
    }

    @GameTest(template = "test_empty")
    public static void aTrainWithoutThisModsEquipmentIsCreatesOwn(GameTestHelper h) {
        var train = TrainTractionGameTests.rig(h, 2).train();
        TrainTraction.update(h.getLevel(), train);
        assertNative(h, train, "Without equipment");
        TrainTraction.invalidate(train);
        h.succeed();
    }

    @GameTest(template = "test_empty", timeoutTicks = 3 * LAPSED)
    public static void anEmptyDieselRunsAsCreatesTrainUntilItIsFuelledAndStands(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        var train = rig.train();
        Create.RAILWAYS.trains.put(train.id, train);
        TrainTraction.update(h.getLevel(), train);
        h.assertTrue(TrainTraction.managed(train) && train.maxSpeed() == 0, "A gap in the power leaves the drive to this mod for a while");
        h.runAfterDelay(LAPSED, () -> guarded(train, () -> {
            assertNative(h, train, "With an empty tank");
            train.speed = .5;
            train.targetSpeed = .5;
            TrainTractionGameTests.mountTank(h, rig, 16_000);
            TrainTraction.update(h.getLevel(), train);
            h.assertTrue(TrainTraction.supplied(train) && TrainTraction.view(train).powered() && !TrainTraction.managed(train),
                "Fuel lights the LCDs at once, but a moving train keeps the brakes its stop was planned with");
            train.speed = 0;
            train.targetSpeed = 0;
            TrainTraction.update(h.getLevel(), train);
            TrainTraction.update(h.getLevel(), train);
            h.assertTrue(TrainTraction.managed(train) && TrainTraction.view(train).managed() && train.maxSpeed() > 0
                && train.fuelTicks == 10, "A standing train with fuel is this mod's again: " + train.maxSpeed() * 72 + " km/h");
            train.speed = .5;
            TrainTraction.update(h.getLevel(), train);
            h.assertTrue(TrainTraction.managed(train), "It stays so while it runs");
        }));
        h.runAfterDelay(LAPSED + 5, () -> {
            remove(train);
            h.succeed();
        });
    }

    @GameTest(template = "test_empty", timeoutTicks = 3 * LAPSED)
    public static void motorsNeedElectricityAndABatteryIsEnough(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        var train = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState(), motor).train();
        var data = ((ICEETrainExtension) train).getElectricTrainData();
        Create.RAILWAYS.trains.put(train.id, train);
        TrainTraction.update(h.getLevel(), train);
        h.runAfterDelay(LAPSED, () -> guarded(train, () -> {
            assertNative(h, train, "Without a line or a battery");
            train.speed = 0;
            train.targetSpeed = 0;
            data.accumulators = 1;
            data.accumulatorCharge = 1;
            TrainTraction.update(h.getLevel(), train);
            TrainTraction.update(h.getLevel(), train);
            h.assertTrue(TrainTraction.managed(train) && TrainTraction.supplied(train) && train.maxSpeed() > 0, "A charged battery drives the motors");
            data.accumulatorCharge = 0;
        }));
        h.runAfterDelay(LAPSED + 20, () -> guarded(train, () -> h.assertTrue(TrainTraction.managed(train) && !TrainTraction.supplied(train),
            "An exhausted battery darkens the LCDs at once; the drive waits a moment for the power")));
        h.runAfterDelay(2 * LAPSED + 5, () -> guarded(train, () -> {
            assertNative(h, train, "After the battery ran out");
            remove(train);
            h.succeed();
        }));
    }

    /** Runs a check and takes the train out of Create's railway if it fails. */
    private static void guarded(Train train, Runnable check) {
        try {
            check.run();
        } catch (RuntimeException | Error failure) {
            remove(train);
            throw failure;
        }
    }

    private static void remove(Train train) {
        Create.RAILWAYS.trains.remove(train.id);
        TrainTraction.invalidate(train);
    }
}
