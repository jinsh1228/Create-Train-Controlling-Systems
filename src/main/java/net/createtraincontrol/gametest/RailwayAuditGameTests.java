package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.lang.ref.WeakReference;
import com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension;
import com.simibubi.create.content.trains.graph.DimensionPalette;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class RailwayAuditGameTests {
    @GameTest(template = "test_empty")
    public static void dieselSoundCanRecoverFromAZeroSpeedLimit(GameTestHelper h) {
        if (!net.createtraincontrol.compat.Mods.DIESEL_GENERATORS) {
            h.succeed();
            return;
        }
        var data = new net.minecraft.nbt.CompoundTag();
        data.putDouble("TrainSpeed", Double.NaN);
        data.putFloat("Throttle", Float.NaN);
        net.createtraincontrol.compat.diesel.UnderfloorMovement.sanitizeSoundData(data);
        double nextAcceleration = 1 - data.getDouble("TrainSpeed");
        float nextThrottle = net.minecraft.util.Mth.lerp(.05f, data.getFloat("Throttle"), (float)nextAcceleration);
        h.assertTrue(Double.isFinite(nextAcceleration) && Float.isFinite(nextThrottle),
            "A zero-limit CDG speed normalization cannot poison all later throttle and pitch calculations");
        h.succeed();
    }

    private static BlockState motor() {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
    }

    @GameTest(template = "test_empty")
    public static void reversingCannotCrossZeroWithoutTraction(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        TrainTraction.update(h.getLevel(), rig.train());
        rig.train().speed = rig.train().acceleration() / 4;
        rig.train().targetSpeed = -1;
        rig.train().approachTargetSpeed(1);
        h.assertTrue(rig.train().speed >= 0 && rig.train().speed < 1e-9,
            "Braking into reverse must stop at zero rather than manufacture reverse movement without an engine");
        rig.train().approachTargetSpeed(1);
        h.assertTrue(Math.abs(rig.train().speed) < 1e-9, "A second reverse request still needs actual traction");
        rig.train().speed = -rig.train().acceleration() / 4;
        rig.train().targetSpeed = 1;
        rig.train().approachTargetSpeed(1);
        h.assertTrue(rig.train().speed <= 0 && rig.train().speed > -1e-9, "The reverse-to-forward transition also preserves braking without free propulsion");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void undervoltageCannotBoostAFueledDiesel(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState(),
            CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState(), motor());
        TrainTractionGameTests.mountTank(h, rig, 1000);
        TrainTraction.update(h.getLevel(), rig.train());
        var state = TrainTraction.state(rig.train());
        rig.train().targetSpeed = state.assembly.performance().nominalSpeed();
        state.demandUntil = TrainTraction.currentTick() + 3;
        state.reading = new TrainTraction.Reading(1500, 100_000, 90_000, TrainTraction.currentTick());
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(state.dieselWatts > 0 && state.mechanicalWatts == state.dieselWatts,
            "A real below-cutoff CEE input must not add electric acceleration to a fueled diesel train");
        state.reading = new TrainTraction.Reading(com.george_vi.electroenergetics.config.CEEConfigs.server().voltageValues.trainMinVoltage.get(),
            100_000, 90_000, TrainTraction.currentTick());
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(state.mechanicalWatts == state.dieselWatts, "The exact cutoff voltage follows CEE's strict greater-than activation rule");
        ((ICEETrainExtension)rig.train()).getElectricTrainData().accumulators = 1;
        ((ICEETrainExtension)rig.train()).getElectricTrainData().accumulatorCharge = 1;
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(state.mechanicalWatts > state.dieselWatts, "A charged onboard accumulator can still legitimately supply the missing traction");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void coastingDoesNotReusePreviousElectricTraction(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState(), motor());
        TrainTraction.update(h.getLevel(), rig.train());
        var state = TrainTraction.state(rig.train());
        state.demandUntil = TrainTraction.currentTick() - 1;
        state.reading = new TrainTraction.Reading(3000, 377_000, 375_000, TrainTraction.currentTick());
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(state.requestedDrive == 0 && state.mechanicalWatts == 0,
            "A previous solved traction load is not mechanical propulsion after demand stops");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void disabledDieselStaysDisabledAfterUnloading(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        var fuel = TrainTractionGameTests.mountTank(h, rig, 1000);
        var contraption = rig.entities().getFirst().getContraption();
        contraption.getDisabledActors().add(CTBlocks.UNDERFLOOR_DIESEL.get().asItem().getDefaultInstance());
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(TrainTraction.state(rig.train()).ratedDiesel == 0, "Create's real actor control disables the loaded engine");
        var carriage = rig.train().carriages.getFirst();
        carriage.write(new DimensionPalette(), h.getLevel().registryAccess());
        carriage.getDimensional(h.getLevel()).entity = new WeakReference<>(null);
        TrainTraction.invalidate(rig.train());
        TrainTraction.update(h.getLevel(), rig.train());
        var state = TrainTraction.state(rig.train());
        rig.train().targetSpeed = state.assembly.performance().nominalSpeed();
        state.demandUntil = TrainTraction.currentTick() + 3;
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(state.ratedDiesel == 0 && state.mechanicalWatts == 0 && fuel.available() == 1000,
            "An unloaded saved carriage must not restart its disabled diesel or consume its mounted fuel");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void cdgEngineControlsAlsoDisableCrtTraction(GameTestHelper h) {
        if (!net.createtraincontrol.compat.Mods.DIESEL_GENERATORS) {
            h.succeed();
            return;
        }
        var engine = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "diesel_engine"));
        var rig = TrainTractionGameTests.rig(h, 1, engine.defaultBlockState());
        var fuel = TrainTractionGameTests.mountTank(h, rig, 1000);
        rig.entities().getFirst().getContraption().getDisabledActors().add(engine.asItem().getDefaultInstance());
        TrainTraction.update(h.getLevel(), rig.train());
        var state = TrainTraction.state(rig.train());
        rig.train().targetSpeed = state.assembly.performance().nominalSpeed();
        state.demandUntil = TrainTraction.currentTick() + 3;
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(state.ratedDiesel == 0 && state.mechanicalWatts == 0 && fuel.available() == 1000,
            "Disabling the actual CDG engine actor also disables CRT's compatibility traction accounting");
        h.succeed();
    }
}
