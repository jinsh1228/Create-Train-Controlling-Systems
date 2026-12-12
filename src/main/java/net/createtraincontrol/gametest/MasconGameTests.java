package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.util.UUID;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.actors.trainControls.ControlsBlock;
import net.createfrontier.CreateFrontier;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.MasconInputPacket;
import net.createtraincontrol.train.MasconNotch;
import net.createtraincontrol.train.TrainMascon;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class MasconGameTests {
    private record Driver(TrainTractionGameTests.Rig rig, ServerPlayer player, BlockPos controls) {
        void input(int notch, int direction, long sequence) {
            TrainMascon.receive(player, new MasconInputPacket(rig.entities().getFirst().getId(), controls, notch, direction, false, sequence, false));
        }

        void close() {
            TrainMascon.remove(rig.train().id);
            TrainTraction.invalidate(rig.train());
            rig.entities().forEach(entity -> entity.discard());
        }
    }

    private static Driver driver(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("electroenergetics:red_electric_motor"));
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_SIC.get().defaultBlockState(), motor.defaultBlockState(), motor.defaultBlockState());
        TrainTractionGameTests.body(rig, 0, Blocks.IRON_BLOCK.defaultBlockState(), 2000);
        var entity = rig.entities().getFirst();
        BlockPos controls = new BlockPos(2, 1, 0);
        entity.getContraption().getBlocks().put(controls, new StructureBlockInfo(controls,
            AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(ControlsBlock.FACING, entity.getInitialOrientation().getCounterClockWise()), null));
        entity.setPos(h.absolutePos(new BlockPos(3, 3, 3)).getCenter());
        h.getLevel().addFreshEntity(entity);
        var player = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "MasconTest"));
        player.setPos(entity.position().add(2, 1, 0));
        entity.setControllingPlayer(player.getUUID());
        ((com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension)rig.train()).getElectricTrainData().hasCreativeSource = true;
        rig.train().targetSpeed = 2;
        TrainTraction.update(h.getLevel(), rig.train());
        Driver driver = new Driver(rig, player, controls);
        driver.input(0, 1, 1);
        h.assertTrue(TrainMascon.session(rig.train()) != null, "A real nearby controlling player can acquire N");
        return driver;
    }

    @GameTest(template = "test_empty")
    public static void statePacketCarriesLiveSpeedAndCurvesUseTheSameLimit(GameTestHelper h) {
        var buf = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), h.getLevel().registryAccess());
        try {
            var expected = new net.createtraincontrol.train.MasconStatePacket(UUID.randomUUID(), -8, 1, true, false, 42, 1.4, -.375, .625, 2,
                45 / 72d, Double.POSITIVE_INFINITY, .625f, "東京", -1.25, -2.5f, 3, 84.5);
            net.createtraincontrol.train.MasconStatePacket.CODEC.encode(buf, expected);
            h.assertTrue(expected.equals(net.createtraincontrol.train.MasconStatePacket.CODEC.decode(buf)), "Live signed speed survives the acknowledgement codec");
        } finally {
            buf.release();
        }
        Driver driver = driver(h);
        try {
            var train = driver.rig.train();
            h.assertTrue(train.maxTurnSpeed() == train.maxSpeed(), "Manual, schedule and TASC share the same live speed limit on curves");
            try {
                var limit = TrainMascon.class.getDeclaredMethod("speedLimit", com.simibubi.create.content.trains.entity.Train.class, int.class);
                limit.setAccessible(true);
                double straight = (double)limit.invoke(null, train, 1);
                var graph = new com.simibubi.create.content.trains.graph.TrackGraph();
                var origin = new net.minecraft.world.phys.Vec3(0, 20, 0);
                var first = new com.simibubi.create.content.trains.graph.TrackNodeLocation.DiscoveredLocation(h.getLevel(), origin)
                    .withNormal(new net.minecraft.world.phys.Vec3(0, 1, 0));
                var last = new com.simibubi.create.content.trains.graph.TrackNodeLocation.DiscoveredLocation(h.getLevel(), origin.add(32, 0, 32))
                    .withNormal(new net.minecraft.world.phys.Vec3(0, 1, 0));
                graph.createNodeIfAbsent(first);
                graph.createNodeIfAbsent(last);
                var curve = new com.simibubi.create.content.trains.track.BezierConnection(
                    net.createmod.catnip.data.Couple.create(BlockPos.ZERO, new BlockPos(32, 0, 32)),
                    net.createmod.catnip.data.Couple.create(origin, origin.add(32, 0, 32)),
                    net.createmod.catnip.data.Couple.create(new net.minecraft.world.phys.Vec3(1, 0, 0), new net.minecraft.world.phys.Vec3(0, 0, -1)),
                    net.createmod.catnip.data.Couple.create(new net.minecraft.world.phys.Vec3(0, 1, 0), new net.minecraft.world.phys.Vec3(0, 1, 0)),
                    true, false, com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE);
                var point = train.carriages.getFirst().getLeadingPoint();
                point.edge = new com.simibubi.create.content.trains.graph.TrackEdge(graph.locateNode(first), graph.locateNode(last), curve,
                    com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE);
                h.assertTrue((double)limit.invoke(null, train, 1) == straight && (double)limit.invoke(null, train, -1) == straight / 4,
                    "Curve edges never reapply a lower mascon cap, including a custom manual speed multiplier and reverse");
                TrainMascon.remove(train.id);
                h.assertTrue(driver.rig.entities().getFirst().control(driver.controls, java.util.List.of(0), driver.player), "Native manual control is exercised");
                h.assertTrue(Math.abs(train.targetSpeed - straight) < 1e-6, "Native Create manual control uses the same scaled curve limit: " + train.targetSpeed + " / " + straight);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
        } finally {
            driver.close();
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void zuikiDecodesEveryDetentAndRejectsUnknownInput(GameTestHelper h) {
        for (int i = 0; i < 15; i++) {
            float axis = MasconNotch.ZUIKI_SWITCH.get(i) / 127.5f - 1;
            h.assertTrue(MasconNotch.decode(axis, MasconNotch.ZUIKI_SWITCH, false) == i - 9, "Direct hardware detent " + i);
            h.assertTrue(MasconNotch.decode(-axis, MasconNotch.ZUIKI_SWITCH, true) == i - 9, "Inverted hardware detent " + i);
        }
        h.assertTrue(MasconNotch.decode(Float.NaN, MasconNotch.ZUIKI_SWITCH, false) == Integer.MIN_VALUE, "Disconnected/invalid axes are not power");
        h.assertTrue(MasconNotch.decode(2 / 127.5f - 1, MasconNotch.ZUIKI_SWITCH, false) == Integer.MIN_VALUE,
            "A value between B8 and EB never rounds into emergency");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void handleSoundFollowsTheDirectionAndTheEndStops(GameTestHelper h) {
        h.assertTrue(MasconNotch.handleSound(0, 0) == null, "A handle that stays put is silent");
        int[][] moves = {{0, 1}, {4, 5}, {3, 2}, {1, 0}, {0, -1}, {-3, -9}, {-9, -8}, {-1, 0}, {2, -3}, {-2, 3}};
        String[] expected = {"power_up", "power_max", "power_down", "power_min", "brake_apply", "brake_max", "brake_release", "brake_min",
            "brake_apply", "power_up"};
        for (int i = 0; i < moves.length; i++) {
            String sound = MasconNotch.handleSound(moves[i][0], moves[i][1]);
            h.assertTrue(expected[i].equals(sound), MasconNotch.label(moves[i][0]) + " to " + MasconNotch.label(moves[i][1]) + " plays " + sound);
            h.assertTrue(net.createtraincontrol.registry.CTTrains.HANDLE.containsKey(sound), "Registered sound event for " + sound);
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void heldKeyStopsAtNeutralAndNeverReachesEmergency(GameTestHelper h) {
        int notch = 5;
        for (int step = 0; step < 20; step++) {
            notch = MasconNotch.hold(notch, -1);
        }
        h.assertTrue(notch == 0, "Holding brake from P5 comes to rest at N, not " + MasconNotch.label(notch));
        notch = -1;
        for (int step = 0; step < 20; step++) {
            notch = MasconNotch.hold(notch, -1);
        }
        h.assertTrue(notch == -8, "Holding brake stops at B8, not " + MasconNotch.label(notch));
        notch = -8;
        for (int step = 0; step < 20; step++) {
            notch = MasconNotch.hold(notch, 1);
        }
        h.assertTrue(notch == 0, "Holding power from B8 comes to rest at N, not " + MasconNotch.label(notch));
        h.assertTrue(MasconNotch.hold(1, 1) == 2 && MasconNotch.hold(5, 1) == 5, "Holding power climbs to P5 and stays");
        h.assertTrue(MasconNotch.hold(MasconNotch.EMERGENCY, 1) == MasconNotch.EMERGENCY, "A held key does not release EB");
        int steps = 0;
        for (int held = 1; held <= 20; held++) {
            steps += MasconNotch.repeats(held, 8, 3) ? 1 : 0;
        }
        h.assertTrue(!MasconNotch.repeats(8, 8, 3) && MasconNotch.repeats(9, 8, 3) && steps == 4, "Repeats start after the delay, then every interval: " + steps);
        h.assertTrue(!MasconNotch.repeats(100, 8, 0), "Interval 0 turns the repeat off");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void powerNotchesChangeAccelerationAndConsumptionOncePerTick(GameTestHelper h) {
        Driver low = driver(h), high = driver(h);
        try {
            low.input(1, 1, 2);
            high.input(5, 1, 2);
            TrainMascon.control(high.rig.train());
            TrainTraction.update(h.getLevel(), high.rig.train());
            h.assertTrue(Math.abs(TrainMascon.power(high.rig.train()) - TrainMascon.RESPONSE) < 1e-12,
                "The drive follows the handle over a second instead of jumping to P5");
            // The drive takes up to a second to reach the notch, and the power it asks for arrives a server tick later.
            for (int i = 0; i < 25; i++) {
                TrainMascon.control(low.rig.train());
                TrainMascon.control(high.rig.train());
                TrainTraction.update(h.getLevel(), low.rig.train());
                TrainTraction.update(h.getLevel(), high.rig.train());
            }
            h.assertTrue(high.rig.train().speed > low.rig.train().speed && low.rig.train().speed > 0,
                "P5 accelerates more strongly than P1: " + low.rig.train().speed + "/" + high.rig.train().speed
                + " watts=" + TrainTraction.state(low.rig.train()).mechanicalWatts + "/" + TrainTraction.state(high.rig.train()).mechanicalWatts);
            h.assertTrue(TrainTraction.state(high.rig.train()).mechanicalWatts > TrainTraction.state(low.rig.train()).mechanicalWatts,
                "A higher notch consumes more actual mechanical output");
            double once = high.rig.train().speed;
            high.rig.train().approachTargetSpeed(1);
            h.assertTrue(high.rig.train().speed == once, "Create's native control call cannot apply a second acceleration in the same tick");
            TrainMascon.control(high.rig.train());
            h.assertTrue(high.rig.train().speed > once,
                "Every train tick applies the notch, even when Create Threaded Trains fits two between the server tick events");
        } finally {
            low.close();
            high.close();
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void neutralRollsDownAGradeUntilTheBrakeOrTheDriveHoldsIt(GameTestHelper h) {
        Driver driver = driver(h);
        var train = driver.rig.train();
        var graph = RailwayNavigationGameTests.place(h, train, 30);
        try {
            double gravity = net.createtraincontrol.train.TrainBraking.GRADE * 30 / Math.hypot(30, 120);
            net.createtraincontrol.train.TrainBraking.survey(train);
            TrainMascon.control(train);
            h.assertTrue(Math.abs(train.speed + gravity - net.createtraincontrol.train.TrainBraking.ROLLING) < 1e-12,
                "At rest in N the train starts rolling back down the grade: " + train.speed);
            driver.input(-1, 1, 2);
            for (int i = 0; i < 60; i++) {
                TrainMascon.control(train);
            }
            h.assertTrue(train.speed < -.001, "B1 is weaker than this grade and does not stop the roll: " + train.speed);
            driver.input(-8, 1, 3);
            for (int i = 0; i < 200; i++) {
                TrainMascon.control(train);
            }
            h.assertTrue(train.speed == 0, "B8 stops the roll and holds the train on the grade: " + train.speed);
            var performance = TrainTraction.state(train).assembly.performance();
            double available = performance.ratedWatts();
            h.assertTrue(performance.requestedWatts(available, .2, .2, gravity) > performance.requestedWatts(available, .2, .2, 0)
                && performance.requestedWatts(available, .2, .2, 0) > 0 && performance.requestedWatts(available, .2, .2, -gravity) == 0,
                "Holding a speed takes more power up the grade and none down it");
            train.speed = -.05;
            driver.input(0, 1, 4);
            driver.input(5, 1, 5);
            for (int i = 0; i < 80; i++) {
                TrainMascon.control(train);
                TrainTraction.update(h.getLevel(), train);
            }
            h.assertTrue(train.speed > 0, "P5 arrests the roll back and climbs: " + train.speed);
            double climbing = train.speed;
            Driver level = driver(h);
            try {
                level.rig.train().speed = -.05;
                level.input(5, 1, 2);
                for (int i = 0; i < 80; i++) {
                    TrainMascon.control(level.rig.train());
                    TrainTraction.update(h.getLevel(), level.rig.train());
                }
                h.assertTrue(level.rig.train().speed > climbing + .02, "The same notch gains more speed on level track: " + level.rig.train().speed + " / " + climbing);
            } finally {
                level.close();
            }
        } finally {
            driver.close();
            com.simibubi.create.Create.RAILWAYS.removeGraphAndGroup(graph);
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void serviceBrakesAndEmergencyAreDistinctAndDoNotReverse(GameTestHelper h) {
        double previous = 0;
        for (int notch : new int[]{-1, -9, -8}) {
            Driver driver = driver(h);
            try {
                var train = driver.rig.train();
                train.speed = .7;
                driver.input(notch, 1, 2);
                double grip = net.createtraincontrol.train.TrainBraking.grip(TrainTraction.state(train).assembly.performance().kilograms(), 1);
                TrainMascon.control(train);
                h.assertTrue(Math.abs(.7 - train.speed - Math.min(TrainMascon.RESPONSE, -notch / 8d) * net.createtraincontrol.train.TrainBraking.SERVICE * grip) < 1e-8,
                    "The brake builds up over a second instead of jumping to the notch");
                for (int i = 0; i < 40; i++) {
                    train.speed = .7;
                    TrainMascon.control(train);
                }
                double reduction = .7 - train.speed;
                h.assertTrue(grip < 1 && Math.abs(reduction - MasconNotch.brake(notch) * grip) < 1e-8 && reduction > previous,
                    "B1 < EB (air only, 4.5) < B8 (regeneration and air, 5.0) once applied, each weakened alike by the overloaded test body");
                previous = reduction;
                if (notch == -9) {
                    driver.input(5, 1, 3);
                    h.assertTrue(TrainMascon.session(train).notch() == -9, "Emergency remains latched while moving");
                    driver.input(-8, 1, 4);
                    h.assertTrue(TrainMascon.session(train).notch() == -8 && train.speed > 0,
                        "B8 resets emergency immediately while the train is still moving");
                    h.assertTrue(TrainTraction.state(train).release.releases() == 1, "Releasing EB vents the air brake");
                }
            } finally {
                driver.close();
            }
        }
        Driver backwards = driver(h);
        try {
            backwards.input(0, -1, 2);
            backwards.rig.train().speed = -.00001;
            backwards.input(-8, -1, 3);
            TrainMascon.control(backwards.rig.train());
            h.assertTrue(backwards.rig.train().speed == 0, "Braking clamps to zero instead of reversing");
        } finally {
            backwards.close();
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void emergencyUsesAirOnlyAndB8RestoresServiceRegeneration(GameTestHelper h) {
        Driver driver = driver(h);
        try {
            var train = driver.rig.train();
            var state = TrainTraction.state(train);
            var data = ((com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension)train).getElectricTrainData();
            data.hasCreativeSource = false;
            data.accumulators = 1;
            data.accumulatorCharge = .5;
            train.speed = .7;
            driver.input(-8, 1, 2);
            TrainMascon.control(train);
            h.assertTrue(state.brakes.measuredNow(), "Service braking records real recoverable work");
            driver.input(-9, 1, 3);
            state.brakes.settle(train, state);
            h.assertTrue(!state.brakes.measuredNow() && !state.brakes.sounding() && state.brakes.recoveredWatts() == 0
                && data.accumulatorCharge == .5 && state.soundCode == 0,
                "EB discards pending service regeneration and never charges the battery or synthesizes regenerative torque");
            driver.input(0, 1, 4);
            driver.input(5, 1, 5);
            h.assertTrue(TrainMascon.session(train).notch() == -9, "A direct jump to neutral or power cannot skip the B8 release");
            driver.input(-8, 1, 6);
            h.assertTrue(TrainMascon.session(train).notch() == -8 && state.release.releases() == 1,
                "Moving EB to B8 emits one release sound without waiting for zero speed");
            double before = train.speed;
            train.speed -= MasconNotch.brake(-8);
            net.createtraincontrol.train.TrainBraking.afterControl(train, before, 0);
            state.brakes.settle(train, state);
            h.assertTrue(state.brakes.recoveredWatts() > 0 && data.accumulatorCharge > .5,
                "Service braking can regenerate again after EB has been released");
        } finally {
            driver.close();
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void forgedInputsAndDriverLossCannotKeepTractionApplied(GameTestHelper h) {
        Driver driver = driver(h);
        try {
            var train = driver.rig.train();
            var entity = driver.rig.entities().getFirst();
            var intruder = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "OtherDriver"));
            intruder.setPos(driver.player.position());
            TrainMascon.receive(intruder, new MasconInputPacket(entity.getId(), driver.controls, 5, 1, false, 999, false));
            h.assertTrue(TrainMascon.session(train).notch() == 0, "Another nearby player cannot drive the train");
            driver.input(127, 1, 2);
            h.assertTrue(TrainMascon.session(train).notch() == 0, "Out-of-range notches are rejected rather than clamped to power");
            driver.input(5, 1, 3);
            driver.input(0, 1, 2);
            h.assertTrue(TrainMascon.session(train).notch() == 5, "An old input cannot override a newer notch");
            train.speed = .5;
            entity.setControllingPlayer(null);
            TrainMascon.prepare(train);
            h.assertTrue(TrainMascon.session(train).failsafe() && TrainMascon.session(train).notch() == -8, "Losing control immediately applies B8");
            TrainMascon.control(train);
            h.assertTrue(train.speed < .5 && TrainMascon.power(train) == 0, "Fail-safe braking consumes no traction power");
        } finally {
            driver.close();
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void neutralCoastsWithoutRegenerationAndAutomaticControlReleasesTheHandle(GameTestHelper h) {
        Driver driver = driver(h);
        try {
            var train = driver.rig.train();
            train.speed = .6;
            TrainTraction.update(h.getLevel(), train);
            TrainMascon.control(train);
            h.assertTrue(Math.abs(.6 - train.speed - net.createtraincontrol.train.TrainBraking.ROLLING - net.createtraincontrol.train.TrainBraking.AIR * 144) < 1e-12
                && .6 - train.speed < MasconNotch.brake(-1) / 4,
                "N on level track loses only the running resistance, which does not depend on the weight: " + (.6 - train.speed) * 400 * 3.6 + " km/h/s");
            train.speed = 0;
            TrainMascon.control(train);
            h.assertTrue(train.speed == 0, "A train at rest in N stays at rest");
            train.speed = .6;
            h.assertTrue(TrainTraction.state(train).mechanicalWatts == 0 && !TrainTraction.state(train).brakes.measuredNow(),
                "Coasting requests neither traction nor regenerative work");
            driver.input(0, -1, 2);
            driver.input(5, -1, 3);
            h.assertTrue(TrainMascon.session(train).notch() == 0, "A moving train cannot reverse its handle direction");
            train.runtime.setSchedule(new com.simibubi.create.content.trains.schedule.Schedule(java.util.List.of(), false, 0), false);
            train.runtime.paused = false;
            driver.input(-9, 1, 1);
            h.assertTrue(!train.runtime.paused, "An old emergency packet cannot pause a resumed schedule");
            TrainMascon.prepare(train);
            h.assertTrue(TrainMascon.session(train) == null, "Resuming a schedule releases the manual handle");
        } finally {
            driver.close();
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void emergencyWorksBeforeNeutralHandshakeAndDuringAssistance(GameTestHelper h) {
        Driver driver = driver(h);
        try {
            var train = driver.rig.train();
            TrainMascon.remove(train.id);
            train.speed = -.4;
            train.runtime.setSchedule(new com.simibubi.create.content.trains.schedule.Schedule(java.util.List.of(), false, 0), false);
            train.runtime.paused = false;
            driver.input(-9, 1, 1);
            h.assertTrue(TrainMascon.session(train) != null && TrainMascon.session(train).notch() == -9
                && train.runtime.paused, "An authorized emergency input can take over before N and does not depend on the reverser");
            TrainMascon.control(train);
            h.assertTrue(Math.abs(train.speed) < .4, "Emergency brakes the real reverse motion");
            driver.input(0, 1, 2);
            h.assertTrue(TrainMascon.session(train).notch() == -9, "A moving emergency cannot be reset by a neutral handshake");
            train.speed = 0;
            TrainMascon.receive(driver.player, new MasconInputPacket(driver.rig.entities().getFirst().getId(), driver.controls, -8, 1, true, 3, false));
            TrainMascon.prepare(train);
            h.assertTrue(TrainMascon.session(train) != null && TrainMascon.session(train).notch() == -9,
                "Losing the input link while stopped does not silently clear an emergency latch");
            driver.input(-8, 1, 4);
            h.assertTrue(TrainMascon.session(train).notch() == -8 && !TrainMascon.session(train).failsafe(),
                "Explicit B8 clears an emergency after reconnection without demanding a neutral handshake");
        } finally {
            driver.close();
        }
        h.succeed();
    }
    @GameTest(template = "test_empty")
    public static void stationAssistanceKeepsReportingSpeedAndAnEquivalentNotchToTheCab(GameTestHelper h) {
        Driver driver = driver(h);
        var train = driver.rig.train();
        try {
            var state = TrainTraction.state(train);
            var input = new MasconInputPacket(driver.rig.entities().getFirst().getId(), driver.controls, 0, 1, false, 7, false);
            train.navigation.destination = com.simibubi.create.content.trains.graph.EdgePointType.STATION.create();
            TrainMascon.receive(driver.player, input);
            TrainMascon.prepare(train);
            h.assertTrue(TrainMascon.session(train) == null, "Station assistance takes the train from the handle");
            train.speed = .5;
            train.targetSpeed = 0;
            state.mechanicalWatts = 0;
            var braking = TrainMascon.assistance(train, input);
            h.assertTrue(braking.speed() == .5 && braking.notch() == -8, "An assisted stop reports the live speed and the full service brake");
            h.assertTrue(!braking.active() && !braking.failsafe() && braking.sequence() == 7 && braking.speedLimit() > 0,
                "The report answers the input it came from and is neither an accepted handle nor a fail-safe");
            train.speed = .25;
            train.targetSpeed = .25;
            var coasting = TrainMascon.assistance(train, input);
            h.assertTrue(coasting.speed() == .25 && coasting.notch() == 0, "The speed follows the train, and holding it is N");
            train.targetSpeed = 1;
            state.mechanicalWatts = (state.ratedDiesel + state.ratedElectric) * .5;
            h.assertTrue(TrainMascon.assistance(train, input).notch() == 3, "Half of the rated drive is what P3 allows");
        } finally {
            train.navigation.destination = null;
            driver.close();
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void aStandingTrainIsReadTheWayItsDriverHasSetItToLeave(GameTestHelper h) {
        Driver driver = driver(h);
        var train = driver.rig.train();
        try {
            var protection = TrainTraction.state(train).protection;
            train.speed = 0;
            net.createtraincontrol.train.TrainProtection.survey(train);
            double forward = protection.heading();
            h.assertTrue(forward == TrainMascon.facing(train), "With the reverser forward the track is read the way the cab faces");
            driver.input(0, -1, 2);
            net.createtraincontrol.train.TrainProtection.survey(train);
            h.assertTrue(protection.heading() == -forward, "Turning the reverser of a standing train turns the reading round");
            train.speed = forward * .2;
            net.createtraincontrol.train.TrainProtection.survey(train);
            h.assertTrue(protection.heading() == forward, "A train that rolls is read the way it rolls, whatever the reverser says");
        } finally {
            train.speed = 0;
            driver.close();
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void atsCutsPowerAndBrakesPastThePatternThenLetsGo(GameTestHelper h) {
        Driver driver = driver(h);
        var train = driver.rig.train();
        try {
            var state = TrainTraction.state(train);
            var protection = state.protection;
            var input = new MasconInputPacket(driver.rig.entities().getFirst().getId(), driver.controls, 5, 1, false, 9, false);
            double limit = 30 / 72d;
            state.ats = true;
            protection.restore(new double[] {limit, net.createtraincontrol.train.TrainProtection.NONE});
            driver.input(5, 1, 2);
            train.speed = 40 / 72d;
            net.createtraincontrol.train.TrainProtection.survey(train);
            h.assertTrue(protection.guarded() && protection.braking() && protection.pattern() == limit, "Past the limit of its section, a driven train with a working unit is braked");
            TrainMascon.control(train);
            h.assertTrue(train.speed < 40 / 72d && TrainMascon.power(train) == 0, "ATS cuts the power at P5 and the brake starts to build");
            var report = TrainMascon.assistance(train, input);
            h.assertTrue(report.ats() == 2 && report.pattern() == limit, "The cab is told that ATS brakes and what the track allows");
            h.assertTrue(report.limit() == limit && report.station().isEmpty() && report.signal() == 0,
                "The cab is told the limit in force, and off the track neither a station nor a signal");
            train.speed = 28 / 72d;
            net.createtraincontrol.train.TrainProtection.survey(train);
            h.assertTrue(protection.braking(), "The brake stays on within 3 km/h under the pattern");
            train.speed = 26.9 / 72d;
            net.createtraincontrol.train.TrainProtection.survey(train);
            h.assertTrue(!protection.braking() && TrainMascon.assistance(train, input).ats() == 1, "Clearly under the pattern, ATS lets go and stands by");
            TrainMascon.control(train);
            TrainMascon.control(train);
            h.assertTrue(TrainMascon.power(train) > 0, "The handle drives again once ATS has let go");
            train.speed = 40 / 72d;
            TrainMascon.receive(driver.player, new MasconInputPacket(driver.rig.entities().getFirst().getId(), driver.controls, 5, 1, false, 10, true));
            net.createtraincontrol.train.TrainProtection.survey(train);
            h.assertTrue(!protection.braking() && TrainMascon.assistance(train, input).ats() == 3 && protection.pattern() == limit,
                "Cut out by its driver, ATS lets the train run past the pattern and the cab shows that");
            driver.input(5, 1, 11);
            net.createtraincontrol.train.TrainProtection.survey(train);
            h.assertTrue(protection.braking() && TrainMascon.assistance(train, input).ats() == 2, "Cut back in, it brakes at once");
            TrainMascon.receive(driver.player, new MasconInputPacket(driver.rig.entities().getFirst().getId(), driver.controls, 5, 1, false, 12, true));
            net.createtraincontrol.train.TrainProtection.survey(train);
            TrainMascon.remove(train.id);
            boolean released = !protection.braking();
            net.createtraincontrol.train.TrainProtection.survey(train);
            h.assertTrue(released && protection.braking(), "Cutting out lets go of the brake, and the cut-out ends with the driver's hold on the handle");
            driver.input(0, 1, 13);
            train.navigation.destination = com.simibubi.create.content.trains.graph.EdgePointType.STATION.create();
            net.createtraincontrol.train.TrainProtection.survey(train);
            h.assertTrue(net.createtraincontrol.train.TrainProtection.target(train, 2) == limit && net.createtraincontrol.train.TrainProtection.target(train, -2) == -limit,
                "Navigation may steer for no more than the pattern, either way along the track");
            train.navigation.destination = null;
            state.ats = false;
            train.speed = 40 / 72d;
            net.createtraincontrol.train.TrainProtection.survey(train);
            h.assertTrue(!protection.braking() && TrainMascon.assistance(train, input).ats() == 0 && protection.pattern() == limit,
                "Without a unit the driver is shown the limit and nothing brakes the train");
        } finally {
            train.navigation.destination = null;
            driver.close();
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void releaseSoundsOnlyOnAcceptedBrakeToNeutralAndTascRejectsOtherDrivers(GameTestHelper h) {
        Driver driver = driver(h);
        try {
            var train = driver.rig.train();
            var entity = driver.rig.entities().getFirst();
            var release = TrainTraction.state(train).release;
            driver.input(-4, 1, 2);
            driver.input(-2, 1, 3);
            h.assertTrue(release.releases() == 0, "Reducing a service notch does not vent the whole brake");
            driver.input(0, 1, 4);
            driver.input(0, 1, 5);
            h.assertTrue(release.releases() == 1, "Brake to N produces one release; held N never repeats it");
            TrainMascon.tasc(driver.player, entity, driver.controls, false);
            h.assertTrue(!TrainMascon.tascEnabled(entity), "The real driver can disable native station assistance");
            var intruder = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "TascIntruder"));
            intruder.setPos(driver.player.position());
            TrainMascon.tasc(intruder, entity, driver.controls, true);
            h.assertTrue(!TrainMascon.tascEnabled(entity), "Another player cannot change the driver's TASC selection");
            train.navigation.destination = com.simibubi.create.content.trains.graph.EdgePointType.STATION.create();
            entity.control(driver.controls, java.util.List.of(4), driver.player);
            h.assertTrue(train.navigation.destination == null, "TASC OFF removes native held-space navigation without replacing manual control");
            TrainMascon.tasc(driver.player, entity, driver.controls, true);
            h.assertTrue(TrainMascon.tascEnabled(entity), "TASC can be re-enabled for native station approach");
            TrainMascon.tasc(driver.player, entity, driver.controls, false);
            entity.setControllingPlayer(null);
            TrainMascon.retain(java.util.Set.of(train.id));
            entity.setControllingPlayer(driver.player.getUUID());
            h.assertTrue(TrainMascon.tascEnabled(entity), "A released cab cannot retain an old driver's TASC OFF state");
        } finally {
            driver.close();
        }
        h.succeed();
    }

}
