package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.UUID;
import com.george_vi.electroenergetics.config.CEEConfigs;
import com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension;
import net.createfrontier.CreateFrontier;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.TrainBraking;
import net.createtraincontrol.train.TrainMonitorData;
import net.createtraincontrol.train.TrainTraction;
import net.createtraincontrol.train.sound.DriveSoundState;
import net.createtraincontrol.train.sound.TrainSoundPacket;
import net.createtraincontrol.train.sound.VvvfProfile;
import net.createtraincontrol.train.sound.VvvfSynth;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class TrainBrakingGameTests {
    private static TrainTractionGameTests.Rig rig(GameTestHelper h, Block controller) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor"));
        var rig = TrainTractionGameTests.rig(h, 1, controller.defaultBlockState(), motor.defaultBlockState(), motor.defaultBlockState());
        var data = ((ICEETrainExtension)rig.train()).getElectricTrainData();
        data.accumulators = 2;
        data.accumulatorCharge = 1;
        TrainTraction.update(h.getLevel(), rig.train());
        return rig;
    }

    @GameTest(template = "test_empty")
    public static void nativeControlledBrakingRecoversWithoutChangingTheBrakeForce(GameTestHelper h) {
        var rig = rig(h, CTBlocks.UNDERFLOOR_IGBT.get());
        var train = rig.train();
        var data = ((ICEETrainExtension)train).getElectricTrainData();
        var state = TrainTraction.state(train);
        train.speed = .75;
        train.targetSpeed = 0;
        double expected = train.speed - train.acceleration();
        double before = train.speed;
        state.brakes.beforeNative(train);
        data.accumulatorCharge -= 1d / CEEConfigs.server().trainValues.ticksPerAccumulatorOnTrain.get();
        state.brakes.afterNative(train);
        train.approachTargetSpeed(1);
        h.assertTrue(Math.abs(train.speed - expected) < 1e-8, "The composed native braking call retains Create's deceleration exactly");
        state.brakes.settle(train, state);
        h.assertTrue(data.accumulatorCharge > 1 && data.accumulatorCharge <= 2, "Measured CEE driving debit is corrected and real braking increases SOC");
        double loss = .5 * state.assembly.performance().kilograms() * 400 * (before * before - train.speed * train.speed);
        h.assertTrue(state.brakes.recoveredWatts() > 0 && state.brakes.recoveredWatts() / 20 <= loss * state.efficiency + 1e-7,
            "Recovered work cannot exceed lost kinetic energy after inverter efficiency");
        double once = data.accumulatorCharge;
        state.brakes.settle(train, state);
        h.assertTrue(data.accumulatorCharge == once, "A server tick cannot settle regenerative work twice");
        h.assertTrue(DriveSoundState.decode(state.soundCode).mode() == DriveSoundState.BRAKE, "Actual braking has its own sound mode");
        var view = TrainTraction.view(train);
        h.assertTrue(view.regenerationWatts() > 0 && TrainMonitorData.load(TrainMonitorData.save(view)).equals(view), "Monitor snapshot preserves actual battery recovery power");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void reverseBrakingRecoversButAccelerationAndUncommandedStopsDoNot(GameTestHelper h) {
        var reverse = rig(h, CTBlocks.UNDERFLOOR_GTO.get());
        reverse.train().speed = -.7;
        reverse.train().targetSpeed = 1;
        reverse.train().approachTargetSpeed(2);
        var state = TrainTraction.state(reverse.train());
        state.brakes.settle(reverse.train(), state);
        h.assertTrue(state.brakes.recoveredWatts() > 0 && reverse.train().speed < 0, "Counter-braking in reverse recovers before reaching zero");
        var coast = rig(h, CTBlocks.UNDERFLOOR_GTO.get());
        var data = ((ICEETrainExtension)coast.train()).getElectricTrainData();
        coast.train().speed = .7;
        coast.train().speed = 0;
        var coastState = TrainTraction.state(coast.train());
        coastState.brakes.settle(coast.train(), coastState);
        h.assertTrue(data.accumulatorCharge == 1 && coastState.brakes.recoveredWatts() == 0, "External speed resets, collisions and passive slowdown are not treated as controlled electrical braking");
        var accelerating = rig(h, CTBlocks.UNDERFLOOR_GTO.get());
        accelerating.train().speed = .2;
        accelerating.train().targetSpeed = 1;
        accelerating.train().approachTargetSpeed(1);
        var accelerationState = TrainTraction.state(accelerating.train());
        accelerationState.brakes.settle(accelerating.train(), accelerationState);
        h.assertTrue(accelerationState.brakes.recoveredWatts() == 0, "Traction cannot simultaneously mint regenerative charge");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void fullAndAbsentBatteriesKeepBrakingSoundAndMechanicalBrakes(GameTestHelper h) {
        for (boolean full : new boolean[] {true, false}) {
            var rig = rig(h, CTBlocks.UNDERFLOOR_SIC.get());
            var data = ((ICEETrainExtension)rig.train()).getElectricTrainData();
            data.accumulatorCharge = full ? 2 : 0;
            data.accumulators = full ? 2 : 0;
            var state = TrainTraction.state(rig.train());
            state.voltage = 3000;
            rig.train().speed = .6;
            rig.train().targetSpeed = 0;
            rig.train().approachTargetSpeed(1);
            state.brakes.settle(rig.train(), state);
            h.assertTrue(rig.train().speed < .6 && state.brakes.recoveredWatts() == 0, "A full or absent receiver does not change braking or claim recovered power");
            h.assertTrue(DriveSoundState.decode(state.soundCode).mode() == DriveSoundState.BRAKE, "Powered inverter run-down remains audible without a charge receiver");
            h.assertTrue(data.accumulatorCharge == (full ? 2 : 0), "No capacity overflow or phantom battery is created");
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void regenerationRespectsPowerChargeRateAndControlAvailability(GameTestHelper h) {
        for (Block controller : new Block[] {CTBlocks.UNDERFLOOR_GTO.get(), CTBlocks.UNDERFLOOR_IGBT.get(), CTBlocks.UNDERFLOOR_SIC.get()}) {
            var rig = rig(h, controller);
            var state = TrainTraction.state(rig.train());
            rig.train().speed = 1.5;
            rig.train().targetSpeed = 0;
            rig.train().approachTargetSpeed(1000);
            state.brakes.settle(rig.train(), state);
            h.assertTrue(state.brakes.recoveredWatts() <= state.ratedElectric * state.efficiency + 1e-7,
                "Even an abrupt controlled stop is bounded by installed electric rating and efficiency");
            var data = ((ICEETrainExtension)rig.train()).getElectricTrainData();
            h.assertTrue(data.accumulatorCharge - 1 <= 1d / CEEConfigs.server().trainValues.ticksPerAccumulatorChargeOnTrain.get() + 1e-8,
                "Regeneration respects CEE's configured timed charge rate");
        }
        var empty = rig(h, CTBlocks.UNDERFLOOR_IGBT.get());
        var emptyData = ((ICEETrainExtension)empty.train()).getElectricTrainData();
        emptyData.accumulatorCharge = 0;
        empty.train().speed = .7;
        empty.train().targetSpeed = 0;
        empty.train().approachTargetSpeed(1);
        var emptyState = TrainTraction.state(empty.train());
        emptyState.brakes.settle(empty.train(), emptyState);
        h.assertTrue(emptyData.accumulatorCharge == 0 && emptyState.brakes.recoveredWatts() == 0,
            "A dead controller with no catenary or stored control power cannot bootstrap free electricity");
        h.assertTrue(TrainTraction.view(empty.train()).braking(), "A dead inverter does not hide the remaining mechanical braking state on the monitor");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void derailedStalledCreativeAndDieselDoNotGenerateBatteryCharge(GameTestHelper h) {
        for (int mode = 0; mode < 4; mode++) {
            var rig = rig(h, mode == 3 ? CTBlocks.UNDERFLOOR_DIESEL.get() : CTBlocks.UNDERFLOOR_IGBT.get());
            var data = ((ICEETrainExtension)rig.train()).getElectricTrainData();
            rig.train().derailed = mode == 0;
            rig.train().carriages.getFirst().stalled = mode == 1;
            data.hasCreativeSource = mode == 2;
            rig.train().speed = .6;
            rig.train().targetSpeed = 0;
            rig.train().approachTargetSpeed(1);
            var state = TrainTraction.state(rig.train());
            state.brakes.settle(rig.train(), state);
            h.assertTrue(data.accumulatorCharge == 1 && state.brakes.recoveredWatts() == 0,
                "Derailment, stall, onboard creative and diesel-only motion cannot farm regenerative charge");
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void nativeGridChargeAndRegenerationShareTheChargeRateBudget(GameTestHelper h) {
        var rig = rig(h, CTBlocks.UNDERFLOOR_IGBT.get());
        var data = ((ICEETrainExtension)rig.train()).getElectricTrainData();
        var state = TrainTraction.state(rig.train());
        state.voltage = 3000;
        double credit = 1d / CEEConfigs.server().trainValues.ticksPerAccumulatorChargeOnTrain.get();
        state.brakes.beforeNative(rig.train());
        data.accumulatorCharge += credit;
        state.brakes.afterNative(rig.train());
        rig.train().speed = .7;
        rig.train().targetSpeed = 0;
        rig.train().approachTargetSpeed(1);
        state.brakes.settle(rig.train(), state);
        h.assertTrue(Math.abs(data.accumulatorCharge - 1 - credit) < 1e-10 && state.brakes.recoveredWatts() == 0,
            "Native CEE charging cannot be duplicated by a second full-speed regeneration path");
        var late = rig(h, CTBlocks.UNDERFLOOR_IGBT.get());
        var lateData = ((ICEETrainExtension)late.train()).getElectricTrainData();
        var lateState = TrainTraction.state(late.train());
        lateState.voltage = 3000;
        late.train().speed = .7;
        late.train().targetSpeed = 0;
        late.train().approachTargetSpeed(1);
        lateState.brakes.settle(late.train(), lateState);
        h.assertTrue(lateState.brakes.recoveredWatts() > 0, "There is regenerative credit before a late charging result");
        lateState.brakes.beforeNative(late.train());
        lateData.accumulatorCharge += credit;
        lateState.brakes.afterNative(late.train());
        h.assertTrue(Math.abs(lateData.accumulatorCharge - 1 - credit) < 1e-10 && lateState.brakes.recoveredWatts() < 1e-5,
            "Late native grid charge replaces earlier regenerative credit instead of using the same charging rate twice");
        h.succeed();
    }

    @GameTest(template = "test_empty", batch = "regeneration_dispatch")
    public static void actualCeeCompletionEventAccountsAllNativeBatteryDebits(GameTestHelper h) {
        var rig = rig(h, CTBlocks.UNDERFLOOR_IGBT.get());
        var train = rig.train();
        var data = ((ICEETrainExtension)train).getElectricTrainData();
        var state = TrainTraction.state(train);
        var sd = com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData.load(h.getLevel());
        var builder = new com.george_vi.electroenergetics.simulation.CircuitBuilder(java.util.Set.of());
        var results = new com.george_vi.electroenergetics.simulation.SimulationResults(new double[0], 1,
            new it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap<>(), builder, sd);
        train.speed = .75;
        train.targetSpeed = 0;
        com.simibubi.create.Create.RAILWAYS.trains.put(train.id, train);
        try {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(
                new com.george_vi.electroenergetics.events.FinishElectricSimulationEvent(results, h.getLevel(), sd));
            h.assertTrue(data.accumulatorCharge < 1, "The real CEE event dispatcher performs its timed driving debit");
            train.approachTargetSpeed(1);
            state.brakes.settle(train, state);
            h.assertTrue(data.accumulatorCharge > 1, "Public-event settlement restores actual CEE debit and recovers charge without relying on a mocked event order");
        } finally {
            com.simibubi.create.Create.RAILWAYS.trains.remove(train.id);
        }
        h.succeed();
    }

    @GameTest(template = "test_empty", batch = "regeneration_dispatch")
    public static void asynchronousCeeCompletionDoesNotDoubleBillOrOvercharge(GameTestHelper h) {
        for (boolean braking : new boolean[] {false, true}) {
            var rig = rig(h, CTBlocks.UNDERFLOOR_IGBT.get());
            var train = rig.train();
            var data = ((ICEETrainExtension)train).getElectricTrainData();
            var state = TrainTraction.state(train);
            var sd = com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData.load(h.getLevel());
            var builder = new com.george_vi.electroenergetics.simulation.CircuitBuilder(java.util.Set.of());
            var results = new com.george_vi.electroenergetics.simulation.SimulationResults(new double[0], 1,
                new it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap<>(), builder, sd);
            train.speed = .75;
            train.targetSpeed = braking ? 0 : .75;
            if (braking) {
                train.approachTargetSpeed(1);
            } else {
                state.usingBattery = true;
            }
            TrainTraction.accountBattery(train);
            state.brakes.settle(train, state);
            com.simibubi.create.Create.RAILWAYS.trains.put(train.id, train);
            try {
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(
                    new com.george_vi.electroenergetics.events.FinishElectricSimulationEvent(results, h.getLevel(), sd));
                double expected = 1 - 1d / CEEConfigs.server().trainValues.ticksPerAccumulatorOnTrain.get();
                h.assertTrue(braking ? data.accumulatorCharge > 1 : Math.abs(data.accumulatorCharge - expected) < 1e-10,
                    "A real CEE callback after Post refunds only duplicate drive debit, including a brake already settled this tick");
                double once = data.accumulatorCharge;
                state.brakes.settle(train, state);
                TrainTraction.accountBattery(train);
                h.assertTrue(data.accumulatorCharge == once, "Late completion cannot replay work or timed consumption");
            } finally {
                com.simibubi.create.Create.RAILWAYS.trains.remove(train.id);
            }
        }
        h.succeed();
    }

    /** Create Threaded Trains ticks trains from the head of the server tick, before the tick counter moves. */
    @GameTest(template = "test_empty")
    public static void brakingMeasuredBeforeTheTickCounterMovesIsSettledByTheNextServerTick(GameTestHelper h) {
        var rig = rig(h, CTBlocks.UNDERFLOOR_IGBT.get());
        var train = rig.train();
        var data = ((ICEETrainExtension)train).getElectricTrainData();
        var state = TrainTraction.state(train);
        train.speed = .75;
        train.targetSpeed = 0;
        train.approachTargetSpeed(1);
        h.runAfterDelay(1, () -> {
            state.brakes.settle(train, state);
            h.assertTrue(state.brakes.recoveredWatts() > 0 && data.accumulatorCharge > 1,
                "Braking measured during the previous server tick still recovers charge");
            h.assertTrue(DriveSoundState.decode(state.soundCode).mode() == DriveSoundState.BRAKE && state.brakes.sounding(),
                "Braking measured during the previous server tick is audible");
            double once = data.accumulatorCharge;
            state.brakes.settle(train, state);
            h.assertTrue(data.accumulatorCharge == once, "Handed-over work is settled only once");
            h.runAfterDelay(1, () -> {
                state.brakes.settle(train, state);
                h.assertTrue(data.accumulatorCharge == once && state.brakes.recoveredWatts() == 0 && state.brakes.sounding(),
                    "One settlement without work recovers nothing and keeps the brake sound");
                h.runAfterDelay(1, () -> {
                    state.brakes.settle(train, state);
                    h.assertTrue(!state.brakes.sounding() && !state.brakes.measuredNow(), "The brake sound ends once braking has stopped");
                    h.succeed();
                });
            });
        });
    }

    @GameTest(template = "test_empty")
    public static void brakeAudioSurvivesCodecBufferSplitsAndRunsDownForAllGenerations(GameTestHelper h) {
        var state = DriveSoundState.decode(DriveSoundState.braking(.8));
        var packet = new TrainSoundPacket(UUID.randomUUID(), 30, state);
        var wire = new RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), h.getLevel().registryAccess());
        try {
            TrainSoundPacket.CODEC.encode(wire, packet);
            h.assertTrue(wire.readableBytes() == 36 && TrainSoundPacket.CODEC.decode(wire).equals(packet), "Brake mode uses the same bounded sound packet including speed");
        } finally {
            wire.release();
        }
        for (var profile : java.util.List.of(VvvfProfile.GTO, VvvfProfile.IGBT, VvvfProfile.SIC)) {
            var whole = new VvvfSynth(profile, 73);
            var divided = new VvvfSynth(profile, 73);
            var a = ByteBuffer.allocate(160000).order(ByteOrder.LITTLE_ENDIAN);
            var b = ByteBuffer.allocate(160000).order(ByteOrder.LITTLE_ENDIAN);
            for (double speed : new double[] {24, 18, 12, 4}) {
                var control = VvvfSynth.Control.from(speed, state);
                h.assertTrue(control.powered() && control.braking(), "The actual client control conversion enables braking audio");
                whole.render(a, 20000, control);
                for (int frames : new int[] {17, 9983, 10000}) {
                    divided.render(b, frames, control);
                }
            }
            h.assertTrue(Arrays.equals(a.array(), b.array()), "Braking preserves continuous oscillator state through arbitrary audio buffers");
            long energy = 0;
            for (int i = a.position() - 10000; i < a.position(); i += 2) {
                energy += Math.abs(a.getShort(i));
            }
            h.assertTrue(energy > 100000, "Motor audio remains non-silent during the low-speed run-down");
            h.assertTrue(!VvvfSynth.Control.from(12, DriveSoundState.of(true, false, 0, 1)).powered(), "Coasting stays distinct from braking");
        }
        h.succeed();
    }
}
