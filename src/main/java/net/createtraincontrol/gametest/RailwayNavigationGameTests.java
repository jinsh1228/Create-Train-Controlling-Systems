package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.util.List;
import java.util.UUID;
import com.george_vi.electroenergetics.config.CEEConfigs;
import com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.signal.SignalBlockEntity.SignalState;
import com.simibubi.create.content.trains.signal.SignalEdgeGroup;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.track.TrackMaterial;
import net.createtraincontrol.registry.CTTrains;
import net.createtraincontrol.train.TrainBraking;
import net.createtraincontrol.train.TrainProtection;
import net.createtraincontrol.train.TrainTraction;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class RailwayNavigationGameTests {
    private record TrackRig(TrainTractionGameTests.Rig rig, TrackGraph graph, GlobalStation station) implements AutoCloseable {
        @Override
        public void close() {
            rig.entities().forEach(entity -> entity.discard());
            Create.RAILWAYS.trains.remove(rig.train().id);
            Create.RAILWAYS.removeGraphAndGroup(graph);
        }
    }

    private static TrackRig track(GameTestHelper h, BlockState... equipment) {
        return track(h, 0, equipment);
    }

    /** A straight 120-block track that ends this many blocks higher; the train faces up it. */
    private static TrackRig track(GameTestHelper h, double rise, BlockState... equipment) {
        var rig = TrainTractionGameTests.rig(h, 1, equipment);
        var graph = place(h, rig.train(), rise);
        var car = rig.train().carriages.getFirst();
        ((CarriageContraption)rig.entities().getFirst().getContraption()).blockConductors.replace(side -> true);
        var station = EdgePointType.STATION.create();
        station.setId(UUID.randomUUID());
        station.name = "CFS audit destination " + station.id;
        station.setLocation(net.createmod.catnip.data.Couple.create(car.getLeadingPoint().node1.getLocation(), car.getLeadingPoint().node2.getLocation()), 100);
        graph.addPoint(EdgePointType.STATION, station);
        return new TrackRig(rig, graph, station);
    }

    /** Puts the train's first carriage on that track, registered with Create; the caller removes the graph again. */
    static TrackGraph place(GameTestHelper h, com.simibubi.create.content.trains.entity.Train train, double rise) {
        var graph = new TrackGraph();
        Vec3 origin = Vec3.atCenterOf(h.absolutePos(new BlockPos(4, 20, 4)));
        var first = new TrackNodeLocation.DiscoveredLocation(h.getLevel(), origin).withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        var last = new TrackNodeLocation.DiscoveredLocation(h.getLevel(), origin.add(0, rise, 120)).withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        graph.createNodeIfAbsent(first);
        graph.createNodeIfAbsent(last);
        graph.connectNodes(h.getLevel(), first, last, null);
        Create.RAILWAYS.putGraphWithDefaultGroup(graph);
        train.graph = graph;
        var n1 = graph.locateNode(first);
        var n2 = graph.locateNode(last);
        var edge = graph.getConnectionsFrom(n1).get(n2);
        var car = train.carriages.getFirst();
        for (var point : List.of(car.getLeadingPoint(), car.getTrailingPoint())) {
            point.node1 = n1;
            point.node2 = n2;
            point.edge = edge;
        }
        car.getLeadingPoint().position = 20;
        car.getTrailingPoint().position = 18;
        car.updateContraptionAnchors();
        return graph;
    }

    @GameTest(template = "test_empty")
    public static void nativeStationCreepCannotStartWithoutPower(GameTestHelper h) {
        // An engine without fuel stays under this mod's drive for a while before Create takes the train over.
        try (var fixture = track(h, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState())) {
            var train = fixture.rig().train();
            TrainTraction.update(h.getLevel(), train);
            train.carriages.getFirst().updateConductors();
            train.navigation.destination = fixture.station();
            train.navigation.distanceToDestination = -.24;
            train.navigation.distanceToSignal = 0;
            train.navigation.tick(h.getLevel());
            h.assertTrue(train.speed > 0, "The fixture reaches Create's direct station-creep path, bypassing approachTargetSpeed");
            train.speed = 0;
            train.tick(h.getLevel());
            h.assertTrue(train.speed == 0 && train.carriages.getFirst().getLeadingPoint().position == 20,
                "The actual Train tick must not manufacture movement through the station-creep path");
        }
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        try (var fixture = track(h, CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState(), motor)) {
            var train = fixture.rig().train();
            ((ICEETrainExtension)train).getElectricTrainData().hasCreativeSource = true;
            TrainTraction.update(h.getLevel(), train);
            var state = TrainTraction.state(train);
            train.targetSpeed = state.assembly.performance().nominalSpeed();
            state.demandUntil = TrainTraction.currentTick() + 3;
            TrainTraction.update(h.getLevel(), train);
            state.maximumSpeed = .001;
            train.navigation.destination = fixture.station();
            train.navigation.distanceToDestination = -.24;
            train.navigation.distanceToSignal = 0;
            train.tick(h.getLevel());
            h.assertTrue(train.speed > 0 && train.speed <= .00100001,
                "Powered station alignment also respects a lower live speed limit instead of imposing Create's fixed creep speed");
            for (int i = 0; i < 20; i++) {
                TrainTraction.update(h.getLevel(), train);
                train.navigation.distanceToDestination = -.24;
                train.tick(h.getLevel());
            }
            h.assertTrue(Math.abs(train.speed - TrainBraking.CRAWL) < 1e-9,
                "With its full speed back, the alignment still runs at the crawl rather than Create's 1/32 block a tick: " + train.speed * 72 + " km/h");
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void actualScheduleConsumesFuelAndArrivesAtTheStation(GameTestHelper h) {
        try (var fixture = track(h, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState())) {
            var rig = fixture.rig();
            TrainTractionGameTests.body(rig, 0, Blocks.IRON_BLOCK.defaultBlockState(), 50);
            var fuel = TrainTractionGameTests.mountTank(h, rig, 16_000);
            var train = rig.train();
            var destination = new DestinationInstruction();
            destination.getData().putString("Text", fixture.station().name);
            train.runtime.setSchedule(new Schedule(List.of(new ScheduleEntry(destination, List.of())), false, 0), false);
            TrainTraction.update(h.getLevel(), train);
            boolean navigated = false;
            for (int i = 0; i < 4000 && train.getCurrentStation() != fixture.station(); i++) {
                train.tick(h.getLevel());
                TrainTraction.update(h.getLevel(), train);
                navigated |= train.navigation.destination == fixture.station();
                TrainTraction.state(train).protection.watch();
            }
            h.assertTrue(navigated && train.getCurrentStation() == fixture.station() && fuel.available() < 16_000,
                "The actual schedule runtime, navigation and graph travel depart, consume fuel and arrive: position="
                    + train.carriages.getFirst().getLeadingPoint().position + ", destination=" + train.navigation.destination + ", status=" + train.status);
            h.assertTrue(train.speed == 0, "Create's station arrival and braking still stop the train");
            TrainProtection.survey(train);
            var view = TrainTraction.state(train).protection.watch();
            h.assertTrue(view.station().equals(fixture.station().name) && Math.abs(view.stationDistance()) < .01,
                "A train Create has brought into a station stands on the stop position the cab display measures: " + view.stationDistance());
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void dispatchLooksAheadWhileNativeNavigationRespectsRedAndSpeedLimits(GameTestHelper h) {
        try (var fixture = track(h, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState())) {
            var rig = fixture.rig();
            TrainTractionGameTests.mountTank(h, rig, 16_000);
            var train = rig.train();
            var lead = train.carriages.getFirst().getLeadingPoint();
            var edge = Couple.create(lead.node1.getLocation(), lead.node2.getLocation());
            var signal = EdgePointType.SIGNAL.create();
            signal.setId(UUID.randomUUID());
            signal.setLocation(edge, 48);
            boolean forward = signal.isPrimary(lead.node2);
            BlockPos control = h.absolutePos(new BlockPos(2, 2, 2));
            signal.blockEntities.get(forward).put(control, true);
            fixture.graph().addPoint(EdgePointType.SIGNAL, signal);
            var group = new SignalEdgeGroup(UUID.randomUUID());
            Create.RAILWAYS.signalEdgeGroups.put(group.id, group);
            signal.setGroup(forward, group.id);
            signal.cachedStates.set(forward, SignalState.RED);
            var limit = CTTrains.SPEED_LIMIT.create();
            limit.setId(UUID.randomUUID());
            limit.limit(10);
            limit.setLocation(edge, 74);
            fixture.graph().addPoint(CTTrains.SPEED_LIMIT, limit);
            try {
                train.speed = .2;
                TrainTraction.update(h.getLevel(), train);
                TrainProtection.survey(train);
                var protection = TrainTraction.state(train).protection;
                double normal = protection.pattern();
                TrainProtection.survey(train, true);
                var report = protection.dispatchAhead();
                h.assertTrue(protection.pattern() == normal && report.nextLimit() == 10 / 72d
                    && report.signal() == 3 && Math.abs(report.signalDistance() - 28) < 1e-6,
                    "Dispatch reports the real limit and red aspect beyond braking range without changing the brake pattern: " + report);
                train.speed = 0;
                var destination = new DestinationInstruction();
                destination.getData().putString("Text", fixture.station().name);
                train.runtime.setSchedule(new Schedule(List.of(new ScheduleEntry(destination, List.of())), false, 0), false);
                boolean stopped = false;
                for (int i = 0; i < 2000 && !stopped; i++) {
                    TrainTraction.update(h.getLevel(), train);
                    train.tick(h.getLevel());
                    stopped = train.navigation.waitingForSignal != null && train.navigation.distanceToSignal <= .03125 && train.speed == 0;
                }
                h.assertTrue(stopped && lead.position <= 48.01 && train.getCurrentStation() == null,
                    "Create keeps the scheduled train behind its forced-red signal: " + lead.position);
                signal.blockEntities.get(forward).put(control, false);
                signal.cachedStates.set(forward, SignalState.GREEN);
                boolean restricted = false;
                boolean exceededBeforeSign = false;
                for (int i = 0; i < 4000 && train.getCurrentStation() != fixture.station(); i++) {
                    // This loop ticks the train directly; Create normally resets temporary reservations before each tick.
                    group.reserved = null;
                    // The server clock stays still in this loop. Let CFS's short brake-release coasting delay elapse.
                    TrainTraction.state(train).easeUntil = TrainTraction.currentTick() - 1;
                    TrainTraction.update(h.getLevel(), train);
                    train.tick(h.getLevel());
                    exceededBeforeSign |= lead.position < 74 && Math.abs(train.speed) * 72 > 10.1;
                    if (lead.position > 74.1 && train.getCurrentStation() == null) {
                        restricted = true;
                        h.assertTrue(Math.abs(train.speed) * 72 <= 10.1, "The train stays under the 10 km/h limit after passing the sign");
                    }
                }
                h.assertTrue(exceededBeforeSign && restricted && train.getCurrentStation() == fixture.station(), "The train resumes under the signed speed after the signal clears: position=" + lead.position
                    + ", speed=" + train.speed + ", signal=" + train.navigation.waitingForSignal + ", restricted=" + restricted
                    + ", unrestricted=" + exceededBeforeSign + ", destination=" + train.navigation.destination + ", actual=" + train.getCurrentStation());
            } finally {
                Create.RAILWAYS.signalEdgeGroups.remove(group.id);
            }
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void cabDisplayReadsFurtherThanThePatternAndFollowsAStationPastItsStopPosition(GameTestHelper h) {
        h.assertTrue(TrainProtection.tracked(5, 4.5, 9) == 4.5, "A measured station is at the distance measured");
        h.assertTrue(TrainProtection.tracked(1, Double.NaN, 2.5) == -1.5 && TrainProtection.tracked(-1.5, Double.NaN, -.5) == -1,
            "Past its stop position the distance follows the train, either way");
        h.assertTrue(Double.isNaN(TrainProtection.tracked(-19.9, Double.NaN, .2)) && Double.isNaN(TrainProtection.tracked(19, Double.NaN, -2)),
            "A station no longer measured is dropped once it is more than 20 blocks away");
        try (var fixture = track(h)) {
            var train = fixture.rig().train();
            var car = train.carriages.getFirst();
            var lead = car.getLeadingPoint();
            var sign = CTTrains.SPEED_LIMIT.create();
            sign.setId(UUID.randomUUID());
            sign.limit(45);
            sign.setLocation(net.createmod.catnip.data.Couple.create(lead.node1.getLocation(), lead.node2.getLocation()), 110);
            fixture.graph().addPoint(CTTrains.SPEED_LIMIT, sign);
            TrainTraction.update(h.getLevel(), train);
            var protection = TrainTraction.state(train).protection;
            train.speed = .3;
            TrainProtection.survey(train);
            double unwatched = protection.pattern();
            h.assertTrue(unwatched == TrainProtection.NONE, "The sign lies beyond the braking distance, so nothing restricts the train yet");
            h.assertTrue(protection.watch().station().isEmpty(), "Nothing is read for a display nobody watches");
            TrainProtection.survey(train);
            var view = protection.watch();
            h.assertTrue(protection.pattern() == unwatched, "Reading further for the display leaves the pattern as it was");
            h.assertTrue(view.station().equals(fixture.station().name) && Math.abs(view.stationDistance() - 80) < 1e-9 && view.nextLimit() == 45 / 72d
                && view.signal() == 0 && Double.isNaN(view.signalDistance()),
                "The display learns the station 80 blocks on, the 45 km/h sign beyond it and that no signal faces the train: " + view);
            h.assertTrue(Double.isNaN(view.nextLimitWarning()), "A sign 90 blocks on is further than five seconds of travel at 21.6 km/h");
            lead.position = 80;
            car.getTrailingPoint().position = 78;
            TrainProtection.survey(train);
            h.assertTrue(protection.watch().nextLimitWarning() == 1,
                "30 blocks on, a second of brake lag leaves 24 blocks, 80 ticks at this speed; the flashing begins with the whole distance left: "
                    + protection.watch().nextLimitWarning());
            train.speed = .05;
            TrainProtection.survey(train);
            h.assertTrue(protection.watch().nextLimitWarning() == 1, "A train that slows down keeps the sign it was warned of");
            lead.position = 95;
            car.getTrailingPoint().position = 93;
            TrainProtection.survey(train);
            h.assertTrue(Math.abs(protection.watch().nextLimitWarning() - .5) < 1e-9,
                "Half the distance on, half is left, however slowly the train runs: " + protection.watch().nextLimitWarning());
            train.speed = .5;
            lead.position = 98.5;
            car.getTrailingPoint().position = 96.5;
            TrainProtection.survey(train);
            for (int i = 0; i < 6; i++) {
                lead.position += .5;
                car.getTrailingPoint().position += .5;
                TrainProtection.survey(train);
                h.assertTrue(Math.abs(protection.watch().stationDistance() - (100 - lead.position)) < 1e-9,
                    "The distance runs through zero at the stop position and counts the overrun below it: " + protection.watch().stationDistance() + " at " + lead.position);
            }
            h.assertTrue(Math.abs(protection.watch().nextLimitWarning() - 8.5 / 30) < 1e-9,
                "8.5 blocks short of the sign, that share is left of the 30 blocks the flashing began at: " + protection.watch().nextLimitWarning());
            train.speed = -.5;
            TrainProtection.survey(train);
            h.assertTrue(Double.isNaN(protection.watch().nextLimitWarning()), "Read the other way, no sign is warned of");
            for (int i = 0; i < 4; i++) {
                lead.position -= .5;
                car.getTrailingPoint().position -= .5;
                TrainProtection.survey(train);
                h.assertTrue(protection.watch().station().equals(fixture.station().name) && Math.abs(protection.watch().stationDistance() - (100 - lead.position)) < 1e-9,
                    "Setting back toward the stop position, the same station stays on the display: " + protection.watch().stationDistance() + " at " + lead.position);
            }
            train.speed = 0;
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void gradeChangesTheBrakingRateAndWhereAScheduledStopBegins(GameTestHelper h) {
        double slope = 30 / Math.hypot(30, 120);
        try (var fixture = track(h, 30, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState())) {
            var train = fixture.rig().train();
            TrainTraction.update(h.getLevel(), train);
            train.speed = .5;
            TrainBraking.survey(train);
            h.assertTrue(Math.abs(TrainBraking.rate(train, TrainBraking.SERVICE) - TrainBraking.SERVICE - TrainBraking.GRADE * slope) < 1e-9
                && Math.abs(TrainBraking.rate(train, TrainBraking.SERVICE / 8) - TrainBraking.SERVICE / 8 - TrainBraking.GRADE * slope) < 1e-9,
                "Climbing adds gravity along the track to every brake step");
            double level = TrainBraking.ROLLING + TrainBraking.AIR * 100;
            h.assertTrue(Math.abs(TrainBraking.coasting(train) - level - TrainBraking.GRADE * slope) < 1e-12, "Coasting uphill loses speed to gravity too");
            train.speed = -.5;
            h.assertTrue(Math.abs(TrainBraking.coasting(train) - level + TrainBraking.GRADE * slope) < 1e-12 && TrainBraking.coasting(train) < 0,
                "Coasting down this grade gains speed");
            h.assertTrue(Math.abs(TrainBraking.rate(train, TrainBraking.SERVICE) - TrainBraking.SERVICE + TrainBraking.GRADE * slope) < 1e-9
                && TrainBraking.rate(train, TrainBraking.SERVICE / 8) == 0,
                "Descending takes it away, and a weak step cannot hold the train back at all");
            h.assertTrue(Math.abs(train.acceleration() - TrainBraking.rate(train, TrainBraking.SERVICE)) < 1e-9,
                "Without a stop ahead, Create plans with the rate under the train");
            train.speed = .5;
            train.navigation.destination = fixture.station();
            train.navigation.distanceToDestination = 80;
            TrainBraking.survey(train);
            double planned = TrainBraking.planned(train);
            h.assertTrue(Math.abs(planned - TrainBraking.SERVICE - TrainBraking.GRADE * slope * 81 / 80) < 1e-9,
                "A stop is planned with the height from the middle of the train to the stop: " + planned * 400 * 3.6);
            h.assertTrue(Math.abs(.5 * .5 / 2 / train.acceleration() - .5 * .5 / 2 / (planned * .9) - .5 - TrainBraking.RESERVE) < 1e-4,
                "Create is told the stop needs the distance at 90% of that brake, a tick of travel and the reserve: " + train.acceleration() * 400 * 3.6);
        }
        double[] began = new double[3];
        double[] early = new double[3];
        for (int run = 0; run < 3; run++) {
            try (var fixture = track(h, 30 * (run - 1), CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState())) {
                var rig = fixture.rig();
                TrainTractionGameTests.mountTank(h, rig, 16_000);
                var train = rig.train();
                var destination = new DestinationInstruction();
                destination.getData().putString("Text", fixture.station().name);
                train.runtime.setSchedule(new Schedule(List.of(new ScheduleEntry(destination, List.of())), false, 0), false);
                TrainTraction.update(h.getLevel(), train);
                double last = 0;
                boolean motoredAgain = false;
                for (int i = 0; i < 4000 && train.getCurrentStation() != fixture.station(); i++) {
                    double before = train.speed;
                    train.tick(h.getLevel());
                    TrainTraction.update(h.getLevel(), train);
                    if (early[run] == 0 && train.carriages.getFirst().getLeadingPoint().position >= 40) {
                        early[run] = train.speed;
                    }
                    if (train.getCurrentStation() == fixture.station()) {
                        last = before;
                    } else if (train.speed < before && began[run] == 0) {
                        began[run] = train.carriages.getFirst().getLeadingPoint().position;
                    } else if (run > 0 && began[run] > 0 && train.speed > before + 1e-9 && before > .05) {
                        // On the descent the eased brake lets gravity speed the train up; elsewhere only motoring could.
                        motoredAgain = true;
                    }
                }
                h.assertTrue(train.getCurrentStation() == fixture.station() && train.speed == 0 && last <= TrainBraking.CRAWL + 1e-9 && !motoredAgain,
                    "The train reaches the stop at a crawl and without motoring again on rise " + 30 * (run - 1) + ": final speed " + last * 72 + " km/h"
                        + ", braked from " + began[run] + ", motored again " + motoredAgain);
            }
        }
        h.assertTrue(began[0] > 0 && began[0] < began[1] - 1 && began[1] < began[2] - 1,
            "A descent brakes earlier than level track, a climb later: " + java.util.Arrays.toString(began));
        h.assertTrue(early[0] > early[1] * 1.02 && early[1] > early[2] * 1.02,
            "After the same 20 blocks the drive has gained more speed down the grade and less up it: " + java.util.Arrays.toString(early));
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void stopsArePlannedForRainInTheDimensionAndRainAboutToStart(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        var weather = server.getWorldData().overworldData();
        var cycle = level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_WEATHER_CYCLE);
        boolean cycling = cycle.get();
        int clear = weather.getClearWeatherTime();
        int untilRain = weather.getRainTime();
        boolean raining = weather.isRaining();
        float fallen = level.getRainLevel(1);
        // No tick passes in here, so no other test sees this weather.
        try (var fixture = track(h)) {
            var train = fixture.rig().train();
            train.speed = 120 / 72d;
            train.navigation.destination = fixture.station();
            double service = TrainBraking.SERVICE;
            double dry = TrainBraking.effective(service, 1, 0, train.speed, 0);
            double wet = TrainBraking.effective(service, 1, 1, train.speed, 0);
            level.setRainLevel(0);
            weather.setRaining(false);
            weather.setClearWeatherTime(0);
            weather.setRainTime(0);
            cycle.set(true, server);
            TrainTraction.update(level, train);
            h.assertTrue(wet < dry * .8 && Math.abs(TrainBraking.planned(train) - dry) < 1e-12, "In clear weather the stop is planned on dry rails");
            weather.setRainTime(2400);
            TrainTraction.update(level, train);
            h.assertTrue(Math.abs(TrainBraking.planned(train) - wet) < 1e-12 && TrainBraking.rate(train, service) == service,
                "Rain due within two minutes plans the stop wet while the rails still carry the whole brake");
            train.navigation.destination = null;
            h.assertTrue(Math.abs(TrainBraking.planned(train) - dry) < 1e-12, "A driven train's pattern keeps to what falls on the train");
            train.navigation.destination = fixture.station();
            weather.setRainTime(2401);
            TrainTraction.update(level, train);
            h.assertTrue(Math.abs(TrainBraking.planned(train) - dry) < 1e-12, "Rain further off does not");
            weather.setRainTime(100);
            cycle.set(false, server);
            TrainTraction.update(level, train);
            h.assertTrue(Math.abs(TrainBraking.planned(train) - dry) < 1e-12, "A stopped weather cycle never starts the rain its clock shows");
            cycle.set(true, server);
            weather.setClearWeatherTime(50);
            TrainTraction.update(level, train);
            h.assertTrue(Math.abs(TrainBraking.planned(train) - dry) < 1e-12, "Nor does weather held clear");
            weather.setClearWeatherTime(0);
            weather.setRainTime(0);
            level.setRainLevel(1);
            TrainTraction.update(level, train);
            h.assertTrue(Math.abs(TrainBraking.planned(train) - wet) < 1e-12, "Rain in the train's dimension plans the stop wet, whatever stands over the train");
        } finally {
            level.setRainLevel(fallen);
            weather.setRaining(raining);
            weather.setClearWeatherTime(clear);
            weather.setRainTime(untilRain);
            cycle.set(cycling, server);
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void curvesResistCoastingAndBrakingByTheirRadius(GameTestHelper h) {
        var rig = TrainTractionGameTests.rig(h, 1);
        var train = rig.train();
        var graph = new TrackGraph();
        Vec3 origin = new Vec3(0, 20, 0);
        var first = new TrackNodeLocation.DiscoveredLocation(h.getLevel(), origin).withNormal(new Vec3(0, 1, 0));
        var last = new TrackNodeLocation.DiscoveredLocation(h.getLevel(), origin.add(32, 0, 32)).withNormal(new Vec3(0, 1, 0));
        graph.createNodeIfAbsent(first);
        graph.createNodeIfAbsent(last);
        var up = new Vec3(0, 1, 0);
        var quarter = new com.simibubi.create.content.trains.track.BezierConnection(
            net.createmod.catnip.data.Couple.create(BlockPos.ZERO, new BlockPos(32, 0, 32)),
            net.createmod.catnip.data.Couple.create(origin, origin.add(32, 0, 32)),
            net.createmod.catnip.data.Couple.create(new Vec3(1, 0, 0), new Vec3(0, 0, -1)),
            net.createmod.catnip.data.Couple.create(up, up), true, false, TrackMaterial.ANDESITE);
        var edge = new com.simibubi.create.content.trains.graph.TrackEdge(graph.locateNode(first), graph.locateNode(last), quarter, TrackMaterial.ANDESITE);
        train.graph = graph;
        var car = train.carriages.getFirst();
        for (var point : List.of(car.getLeadingPoint(), car.getTrailingPoint())) {
            point.node1 = graph.locateNode(first);
            point.node2 = graph.locateNode(last);
            point.edge = edge;
        }
        car.getLeadingPoint().position = 30;
        car.getTrailingPoint().position = 20;
        TrainTraction.update(h.getLevel(), train);
        try {
            for (double speed : new double[] {.5, -.5}) {
                train.speed = speed;
                TrainBraking.survey(train);
                double curve = TrainBraking.coasting(train) - TrainBraking.ROLLING - TrainBraking.AIR * 100;
                h.assertTrue(Math.abs(curve / (TrainBraking.GRADE * TrainBraking.CURVE / 32) - 1) < .1,
                    "A 32-block radius resists like a climb of 0.8/32 in either direction: " + curve / TrainBraking.GRADE);
                h.assertTrue(Math.abs(TrainBraking.rate(train, TrainBraking.SERVICE) - TrainBraking.SERVICE - curve) < 1e-12, "The same resistance helps the brake");
            }
        } finally {
            TrainTraction.invalidate(train);
            rig.entities().forEach(entity -> entity.discard());
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void accumulatorAccountingSurvivesNoCeeSimulationWithoutDoubleDebit(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState(), motor);
        var data = ((ICEETrainExtension)rig.train()).getElectricTrainData();
        data.accumulators = 1;
        data.accumulatorCharge = 1;
        TrainTraction.update(h.getLevel(), rig.train());
        var state = TrainTraction.state(rig.train());
        rig.train().targetSpeed = state.assembly.performance().nominalSpeed();
        state.demandUntil = TrainTraction.currentTick() + 3;
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(state.mechanicalWatts > 0 && state.usingBattery, "Actual traction can use an onboard CEE accumulator without catenary");
        TrainTraction.accountBattery(rig.train());
        double expected = 1 - 1d / CEEConfigs.server().trainValues.ticksPerAccumulatorOnTrain.get();
        h.assertTrue(Math.abs(data.accumulatorCharge - expected) < 1e-12, "The battery is not free when no CEE simulation has completed this tick");
        TrainTraction.accountBattery(rig.train());
        h.assertTrue(Math.abs(data.accumulatorCharge - expected) < 1e-12, "Repeated callbacks do not charge the same tick twice");
        state.lastBatteryAccountedTick = -1;
        state.lastCeeBatteryTick = TrainTraction.currentTick();
        TrainTraction.accountBattery(rig.train());
        h.assertTrue(Math.abs(data.accumulatorCharge - expected) < 1e-12, "CEE's own timed discharge is not debited again by CFS");
        data.accumulatorCharge = 0;
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(state.mechanicalWatts == 0 && rig.train().maxSpeed() == 0, "An exhausted battery removes both propulsion and available speed");
        h.succeed();
    }

    @GameTest(template = "test_empty", timeoutTicks = 180)
    public static void nativePantographCollectsFromRealCatenaryAndDisconnects(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        var fixture = track(h, CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState(), motor);
        var train = fixture.rig().train();
        var carriage = train.carriages.getFirst();
        var entry = new com.george_vi.electroenergetics.content.railway_electrification.pantograph.TrainPantographEntry(
            new BlockPos(0, 1, 0), new BlockPos(0, 1, 0), com.george_vi.electroenergetics.CEEPantographTypes.STANDARD.get(), true, true);
        var contacts = (com.george_vi.electroenergetics.mixin_interfaces.IPantographList)carriage;
        contacts.electroEnergetics$setElectricMotor(true);
        contacts.electroEnergetics$setPantographList(List.of(entry));
        ((ICEETrainExtension)train).getElectricTrainData().pantographs.add(entry);
        var dce = carriage.getDimensional(h.getLevel());
        Vec3 pivot = ((Vec3)dce.rotationAnchors.getFirst()).add((Vec3)dce.rotationAnchors.getSecond()).scale(.5);
        int x = net.minecraft.util.Mth.floor(pivot.x);
        int y = net.minecraft.util.Mth.floor(pivot.y + 1 + entry.type.topOffset + entry.type.reach / 2);
        int z = net.minecraft.util.Mth.floor(pivot.z);
        var first = new BlockPos(x, y, z - 4);
        var last = new BlockPos(x, y, z + 4);
        var battery = first.offset(2, -3, 0);
        var earth = battery.east();
        var holder = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "catenary_holder"));
        var source = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "creative_battery"));
        var ground = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "ground_rod"));
        for (var pos : List.of(first, last)) {
            h.getLevel().setBlock(pos, holder.defaultBlockState(), 3);
        }
        h.getLevel().setBlock(battery, source.defaultBlockState(), 3);
        h.getLevel().setBlock(earth.below(), Blocks.DIRT.defaultBlockState(), 3);
        h.getLevel().setBlock(earth, ground.defaultBlockState(), 3);
        TrainTractionGameTests.body(h, fixture.rig(), 0, Blocks.IRON_BLOCK.defaultBlockState(), 16_000d);
        TrainTraction.update(h.getLevel(), train);
        train.targetSpeed = TrainTraction.state(train).assembly.performance().nominalSpeed();
        TrainTraction.state(train).demandUntil = TrainTraction.currentTick() + 200;
        Create.RAILWAYS.trains.put(train.id, train);
        Runnable close = () -> {
            for (var pos : List.of(first, last, battery, earth, earth.below())) {
                h.getLevel().removeBlock(pos, false);
            }
            fixture.close();
        };
        h.runAfterDelay(15, new Runnable() {
            int waited;

            @Override
            public void run() {
                var sd = com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData.load(h.getLevel());
                var terminals = List.of(new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(1, battery),
                    new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(0, battery),
                    new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(0, first),
                    new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(0, earth));
                if (!sd.getNodes().containsAll(terminals)) {
                    if (++waited < 50) {
                        h.runAfterDelay(1, this);
                    } else {
                        close.run();
                        h.fail("CEE fixture terminals did not finish registering before wiring");
                    }
                    return;
                }
                try {
                    var device = com.george_vi.electroenergetics.devices.device.DevicesSavedData.load(h.getLevel()).getDevice(battery,
                        com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice.class);
                    device.voltage = 3000;
                    device.acFrequency = 0;
                    sd.connectCatenary(first, last);
                    sd.connect(new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(1, battery),
                        new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(0, first), com.george_vi.electroenergetics.CEEWireTypes.IRON_BUS.get());
                    sd.connect(new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(0, battery),
                        new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(0, earth), com.george_vi.electroenergetics.CEEWireTypes.IRON_BUS.get());
                } catch (RuntimeException | Error failure) {
                    close.run();
                    throw failure;
                }
                h.runAfterDelay(50, () -> {
                    try {
                        var state = TrainTraction.state(train);
                        h.assertTrue(entry.node != null && entry.pos != null && state.voltage > 1900 && state.electricalWatts > 300_000 && state.mechanicalWatts > 100_000,
                            "CEE's native pantograph search, catenary cut and real solver supply CFS traction: voltage=" + state.voltage + ", input=" + state.electricalWatts + ", contact=" + entry.pos);
                        h.getLevel().removeBlock(first, false);
                        h.getLevel().removeBlock(last, false);
                    } catch (RuntimeException | Error failure) {
                        close.run();
                        throw failure;
                    }
                });
                h.runAfterDelay(80, () -> {
                    try {
                        h.assertTrue(train.maxSpeed() == 0 && TrainTraction.state(train).mechanicalWatts == 0,
                            "Removing the real catenary holders stops traction without a synthetic network probe");
                        h.succeed();
                    } finally {
                        close.run();
                    }
                });
            }
        });
    }

    private static final class DisplayProbe extends net.createtraincontrol.compat.display.TrainReadingSource {
        String value(com.simibubi.create.content.redstone.displayLink.DisplayLinkContext context) {
            return provideLine(context, null).getString();
        }
    }

    @GameTest(template = "test_empty")
    public static void physicalCarriageAssemblyCapturesPowerContactsFloorAndTank(GameTestHelper h) throws com.simibubi.create.content.contraptions.AssemblyException {
        var anchor = new BlockPos(2, 2, 2);
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor"));
        var pantograph = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "pantograph"));
        h.setBlock(anchor, AllBlocks.SMALL_BOGEY.getDefaultState());
        h.setBlock(new BlockPos(3, 2, 2), CTBlocks.UNDERFLOOR_GTO.get());
        h.setBlock(new BlockPos(4, 2, 2), motor);
        h.setBlock(new BlockPos(5, 2, 2), CTBlocks.UNDERFLOOR_DIESEL.get());
        var tankPos = new BlockPos(6, 2, 2);
        h.setBlock(tankPos, CTBlocks.UNDERFLOOR_TANK.get());
        h.setBlock(new BlockPos(3, 3, 2), pantograph.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        h.setBlock(new BlockPos(4, 3, 2), AllBlocks.BLAZE_BURNER.getDefaultState()
            .setValue(com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HEAT_LEVEL,
                com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel.SMOULDERING));
        h.setBlock(new BlockPos(5, 3, 2), AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        var floor = (net.createtraincontrol.block.entity.UnderfloorBlockEntity)h.getBlockEntity(new BlockPos(3, 2, 2));
        floor.setMaterial(Blocks.IRON_BLOCK.defaultBlockState());
        floor.setConsumedItem(Blocks.IRON_BLOCK.asItem().getDefaultInstance());
        var tank = (net.createtraincontrol.block.entity.UnderfloorBlockEntity)h.getBlockEntity(tankPos);
        tank.tank().fill(TrainTractionGameTests.diesel(1000),
            net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE);
        var glue = new com.simibubi.create.content.contraptions.glue.SuperGlueEntity(h.getLevel(),
            com.simibubi.create.content.contraptions.glue.SuperGlueEntity.span(h.absolutePos(anchor), h.absolutePos(new BlockPos(6, 3, 2))));
        h.getLevel().addFreshEntity(glue);
        try (var fixture = track(h)) {
            var contraption = new CarriageContraption(Direction.EAST);
            h.assertTrue(contraption.assemble(h.getLevel(), h.absolutePos(anchor)), "Create assembles the actual glued physical carriage blocks");
            h.assertTrue(contraption.blockConductors.getFirst() || contraption.blockConductors.getSecond(),
                "The captured blaze burner faces actual train controls and can conduct a native schedule");
            var contacts = (com.george_vi.electroenergetics.mixin_interfaces.IPantographList)contraption;
            h.assertTrue(contacts.electroEnergetics$hasElectricMotor() && contacts.electroEnergetics$getPantographList().size() == 1,
                "CEE's real capture hooks discover the motor and a correctly oriented pantograph");
            contraption.removeBlocksFromWorld(h.getLevel(), BlockPos.ZERO);
            var carriage = fixture.rig().train().carriages.getFirst();
            carriage.setContraption(h.getLevel(), contraption);
            TrainTraction.update(h.getLevel(), fixture.rig().train());
            var state = TrainTraction.state(fixture.rig().train());
            h.assertTrue(state.assembly.valid() && state.assembly.cars().getFirst().motors() == 1
                && state.assembly.cars().getFirst().gto() == 1 && state.assembly.cars().getFirst().ownDiesels() == 1,
                "CFS captures the physically assembled equipment without counting the VVVF as an extra motor");
            h.assertTrue(((ICEETrainExtension)fixture.rig().train()).getElectricTrainData().pantographs.size() == 1,
                "CEE aggregates the captured pantograph into the actual train");
            h.assertTrue(carriage.storage.getFluids().storages.values().stream()
                .anyMatch(storage -> storage instanceof net.createtraincontrol.train.UnderfloorTankStorage fuel && fuel.available() == 1000),
                "Create's real assembly lifecycle mounts the dedicated tank and preserves diesel");
        } finally {
            glue.discard();
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void nativeDisplayLinkReadsKilowattsRatherThanWatts(GameTestHelper h) {
        var unit = new BlockPos(4, 2, 4);
        var linkPos = unit.north();
        h.setBlock(unit, CTBlocks.UNDERFLOOR_GTO.get());
        h.setBlock(linkPos, AllBlocks.DISPLAY_LINK.getDefaultState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, Direction.NORTH));
        var link = (com.simibubi.create.content.redstone.displayLink.DisplayLinkBlockEntity)h.getBlockEntity(linkPos);
        var context = new com.simibubi.create.content.redstone.displayLink.DisplayLinkContext(h.getLevel(), link);
        h.assertTrue(context.getSourcePos().equals(h.absolutePos(unit)), "The real display link targets the underfloor unit");
        link.getSourceConfig().putInt("Metric", net.createtraincontrol.compat.display.TrainReadingSource.KEYS.indexOf("power"));
        h.assertTrue(new DisplayProbe().value(context).equals("300"), "The kW display must show 300, not 300000, for a 300 kW GTO unit");
        h.succeed();
    }
    @GameTest(template = "test_empty", timeoutTicks = 100)
    public static void scheduledDepartureReleasesBeforeMovingAndWaitsForPower(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("electroenergetics:red_electric_motor")).defaultBlockState();
        var fixture = track(h, CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState(), motor);
        var train = fixture.rig().train();
        var origin = EdgePointType.STATION.create();
        origin.setId(UUID.randomUUID());
        origin.name = "Release origin";
        // These graph fixtures have no physical station block. Keep Navigator's optional
        // platform-side lookup on an unloaded, non-null position.
        origin.blockEntityPos = new BlockPos(29_999_990, 64, 29_999_990);
        origin.blockEntityDimension = h.getLevel().dimension();
        fixture.station().blockEntityPos = origin.blockEntityPos;
        fixture.station().blockEntityDimension = origin.blockEntityDimension;
        origin.setLocation(fixture.station().edgeLocation, 20);
        fixture.graph().addPoint(EdgePointType.STATION, origin);
        // The train is seen arriving, and its schedule sends it on at once: a stop too short for the doors to open.
        TrainTraction.update(h.getLevel(), train);
        train.setCurrentStation(origin);
        var instruction = new DestinationInstruction();
        instruction.getData().putString("Text", fixture.station().name);
        train.runtime.setSchedule(new Schedule(List.of(new ScheduleEntry(instruction, List.of())), false, 0), false);
        train.runtime.paused = false;
        train.navigation.destination = fixture.station();
        train.navigation.distanceToDestination = 80;
        train.carriages.forEach(car -> car.updateConductors());
        TrainTraction.update(h.getLevel(), train);
        train.navigation.tick(h.getLevel());
        h.assertTrue(train.speed == 0 && train.getCurrentStation() == origin
            && TrainTraction.state(train).release.releases() == 0, "No power cannot release and leave the platform");
        ((ICEETrainExtension)train).getElectricTrainData().hasCreativeSource = true;
        Create.RAILWAYS.trains.put(train.id, train);
        h.runAfterDelay(1, new Runnable() {
            long began = -1;
            @Override
            public void run() {
                try {
                    TrainTraction.update(h.getLevel(), train);
                    train.navigation.tick(h.getLevel());
                    long now = TrainTraction.currentTick();
                    if (began < 0) {
                        began = now;
                    }
                    if (now - began < net.createtraincontrol.train.TrainBrakeRelease.DEPARTURE_TICKS) {
                        h.assertTrue(train.speed == 0 && train.getCurrentStation() == origin,
                            "Create station occupancy remains held during the release delay");
                        h.assertTrue(TrainTraction.state(train).release.releases() == 1,
                            "Automatic release plays once, rather than once per tick");
                        h.assertTrue(net.createtraincontrol.train.TrainBrakeRelease.doorsShut(train),
                            "The doors of a train that leaves before they could open stay shut");
                        h.runAfterDelay(1, () -> this.run());
                    } else if (train.speed == 0 && now - began < net.createtraincontrol.train.TrainBrakeRelease.DEPARTURE_TICKS + 3) {
                        h.runAfterDelay(1, () -> this.run());
                    } else {
                        h.assertTrue(train.getCurrentStation() == null && train.speed > 0,
                            "After one second native navigation leaves the station and accelerates");
                        fixture.close();
                        h.succeed();
                    }
                } catch (RuntimeException | Error error) {
                    fixture.close();
                    throw error;
                }
            }
        });
    }

    /** The door behaviour of Create on a train door of the carriage, at a station block that opens every door. */
    @GameTest(template = "test_empty", timeoutTicks = 200)
    public static void trainDoorsOpenAfterTheStopAndCloseBeforeTheDeparture(GameTestHelper h) {
        final int open = net.createtraincontrol.train.TrainBrakeRelease.DOOR_OPEN_TICKS;
        final int close = net.createtraincontrol.train.TrainBrakeRelease.DOOR_CLOSE_TICKS;
        final int leave = close + net.createtraincontrol.train.TrainBrakeRelease.DEPARTURE_TICKS;
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("electroenergetics:red_electric_motor")).defaultBlockState();
        var fixture = track(h, CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState(), motor);
        var train = fixture.rig().train();
        BlockPos block = new BlockPos(1, 2, 1);
        h.setBlock(block, AllBlocks.TRACK_STATION.get());
        var origin = EdgePointType.STATION.create();
        origin.setId(UUID.randomUUID());
        origin.name = "Door origin";
        origin.blockEntityPos = h.absolutePos(block);
        origin.blockEntityDimension = h.getLevel().dimension();
        fixture.station().blockEntityPos = new BlockPos(29_999_990, 64, 29_999_990);
        fixture.station().blockEntityDimension = origin.blockEntityDimension;
        origin.setLocation(fixture.station().edgeLocation, 20);
        fixture.graph().addPoint(EdgePointType.STATION, origin);
        var contraption = fixture.rig().entities().getFirst().getContraption();
        BlockPos local = new BlockPos(0, 1, 0);
        var info = new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo(local,
            AllBlocks.TRAIN_DOOR.get().defaultBlockState(), null);
        contraption.getBlocks().put(local, info);
        var context = new com.simibubi.create.content.contraptions.behaviour.MovementContext(h.getLevel(), info, contraption);
        context.firstMovement = false;
        context.position = Vec3.atCenterOf(h.absolutePos(new BlockPos(4, 20, 4)));
        var door = new com.simibubi.create.content.decoration.slidingDoor.SlidingDoorMovementBehaviour();
        ((ICEETrainExtension)train).getElectricTrainData().hasCreativeSource = true;
        Create.RAILWAYS.trains.put(train.id, train);
        train.carriages.forEach(car -> car.updateConductors());
        TrainTraction.update(h.getLevel(), train);
        train.setCurrentStation(origin);
        h.runAfterDelay(1, new Runnable() {
            long arrived = -1;
            long leaving = -1;
            @Override
            public void run() {
                try {
                    long now = TrainTraction.currentTick();
                    if (arrived < 0) {
                        arrived = now;
                    }
                    if (leaving < 0 && now - arrived == open + 5) {
                        var instruction = new DestinationInstruction();
                        instruction.getData().putString("Text", fixture.station().name);
                        train.runtime.setSchedule(new Schedule(List.of(new ScheduleEntry(instruction, List.of())), false, 0), false);
                        train.runtime.paused = false;
                        train.navigation.destination = fixture.station();
                        train.navigation.distanceToDestination = 80;
                        leaving = now;
                    }
                    TrainTraction.update(h.getLevel(), train);
                    if (leaving >= 0) {
                        train.navigation.tick(h.getLevel());
                    }
                    // Create reads the motion of the block; on a carriage that is the speed of the train.
                    context.motion = new Vec3(0, 0, train.speed);
                    door.tick(context);
                    boolean opened = com.simibubi.create.content.decoration.slidingDoor.SlidingDoorBlockEntity
                        .isOpen(contraption.getBlocks().get(local).state());
                    int releases = TrainTraction.state(train).release.releases();
                    if (leaving < 0) {
                        h.assertTrue(opened == now - arrived >= open, "The doors open " + open + " ticks after the stop, at " + (now - arrived));
                    } else if (now - leaving < leave) {
                        h.assertTrue(!opened, "The doors close when the departure begins");
                        h.assertTrue(train.speed == 0 && train.getCurrentStation() == origin, "The train stands while its doors close");
                        h.assertTrue(releases == (now - leaving < close ? 0 : 1), "The brake releases once the doors have closed");
                    } else if (train.speed > 0 || now - leaving >= leave + 3) {
                        h.assertTrue(train.getCurrentStation() == null && train.speed > 0, "The train leaves once the brake has released");
                        h.assertTrue(!opened && releases == 1, "The train leaves with its doors shut, after one release");
                        fixture.close();
                        h.succeed();
                        return;
                    }
                    h.runAfterDelay(1, () -> this.run());
                } catch (RuntimeException | Error error) {
                    fixture.close();
                    throw error;
                }
            }
        });
    }

    /** A driver brakes to a stand short of a station's stop position, then leaves again under power. */
    @GameTest(template = "test_empty", timeoutTicks = 200)
    public static void aDrivenTrainThatStandsWithin250CmOfTheStopPositionArrivesAtTheStation(GameTestHelper h) {
        final int open = net.createtraincontrol.train.TrainBrakeRelease.DOOR_OPEN_TICKS;
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("electroenergetics:red_electric_motor")).defaultBlockState();
        var fixture = track(h, CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState(), motor);
        var other = TrainTractionGameTests.rig(h, 1);
        var train = fixture.rig().train();
        var entity = fixture.rig().entities().getFirst();
        var station = fixture.station();
        BlockPos controls = new BlockPos(2, 1, 0);
        entity.getContraption().getBlocks().put(controls, new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo(controls,
            AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(com.simibubi.create.content.contraptions.actors.trainControls.ControlsBlock.FACING,
                entity.getInitialOrientation().getCounterClockWise()), null));
        entity.setPos(h.absolutePos(new BlockPos(3, 3, 3)).getCenter());
        h.getLevel().addFreshEntity(entity);
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(h.getLevel(),
            new com.mojang.authlib.GameProfile(UUID.randomUUID(), "ArrivalTest"));
        player.setPos(entity.position().add(2, 1, 0));
        entity.setControllingPlayer(player.getUUID());
        ((ICEETrainExtension)train).getElectricTrainData().hasCreativeSource = true;
        // A schedule the driver has taken over, on its way to some other stop.
        var instruction = new DestinationInstruction();
        instruction.getData().putString("Text", "Somewhere else");
        train.runtime.setSchedule(new Schedule(List.of(new ScheduleEntry(instruction, List.of())), false, 0), false);
        train.runtime.paused = true;
        train.runtime.state = com.simibubi.create.content.trains.schedule.ScheduleRuntime.State.IN_TRANSIT;
        var car = train.carriages.getFirst();
        Runnable close = () -> {
            net.createtraincontrol.train.TrainMascon.remove(train.id);
            other.entities().forEach(carriage -> carriage.discard());
            TrainTraction.invalidate(other.train());
            fixture.close();
        };
        long[] sequence = {0};
        // The driver keeps the handle for a few train ticks. Each is what the train tick starts with, in its order; the
        // carriage stays where the test puts it. Under Create's whole tick this rig's driver lost the handle.
        java.util.function.IntConsumer drive = notch -> {
            for (int n = 0; n < 4; n++) {
                net.createtraincontrol.train.TrainMascon.receive(player,
                    new net.createtraincontrol.train.MasconInputPacket(entity.getId(), controls, notch, 1, false, ++sequence[0], false));
                TrainBraking.survey(train);
                TrainProtection.survey(train);
                net.createtraincontrol.train.TrainMascon.control(train);
                TrainTraction.update(h.getLevel(), train);
            }
        };
        try {
            TrainTraction.update(h.getLevel(), train);
            car.getLeadingPoint().position = 97.4;
            car.getTrailingPoint().position = 95.4;
            drive.accept(0);
            drive.accept(-8);
            h.assertTrue(net.createtraincontrol.train.TrainMascon.session(train) != null
                && Math.abs(TrainTraction.state(train).protection.watch().stationDistance() - 2.6) < 1e-9,
                "The driver holds the brake 2.6 blocks short of the stop position: " + TrainTraction.state(train).protection.watch());
            h.assertTrue(train.getCurrentStation() == null, "2.6 blocks short of the stop position is not at the station");
            station.reserveFor(other.train());
            car.getLeadingPoint().position = 97.6;
            car.getTrailingPoint().position = 95.6;
            drive.accept(-8);
            h.assertTrue(Math.abs(TrainTraction.state(train).protection.watch().stationDistance() - 2.4) < 1e-9
                && train.getCurrentStation() == null && station.getNearestTrain() == other.train(),
                "A station another train stands at stays that train's");
            station.cancelReservation(other.train());
            drive.accept(-8);
            h.assertTrue(train.getCurrentStation() == station && station.getPresentTrain() == train && train.speed == 0,
                "Standing 2.4 blocks short, the train is at the station and the station has it");
            h.assertTrue(Math.abs(car.getLeadingPoint().position - 97.6) < 1e-9, "Arriving leaves the train where it stopped");
            h.assertTrue(train.runtime.state == com.simibubi.create.content.trains.schedule.ScheduleRuntime.State.IN_TRANSIT,
                "The paused schedule is not told that it has reached its own destination");
            drive.accept(0);
            for (int n = 0; n < 15 && train.speed == 0; n++) {
                drive.accept(5);
            }
            h.assertTrue(train.speed != 0 && train.getCurrentStation() == null && station.getNearestTrain() == null,
                "Under power the train leaves the station and gives it up: " + train.speed);
            // The handle takes its second to go from power to the brake, and the brake then stops the train.
            for (int n = 0; n < 40 && (train.speed != 0 || train.getCurrentStation() == null); n++) {
                drive.accept(-8);
            }
            h.assertTrue(train.speed == 0 && train.getCurrentStation() == station && net.createtraincontrol.train.TrainBrakeRelease.doors(train) < 0,
                "Braked to a stand again, the train is back at the station with its doors still shut: " + train.speed + " "
                    + TrainTraction.state(train).protection.watch());
        } catch (RuntimeException | Error error) {
            close.run();
            throw error;
        }
        // From here the server ticks pass; a train Create knows keeps its traction state between them.
        Create.RAILWAYS.trains.put(train.id, train);
        long arrived = TrainTraction.currentTick();
        h.runAfterDelay(1, new Runnable() {
            @Override
            public void run() {
                try {
                    long now = TrainTraction.currentTick();
                    TrainTraction.update(h.getLevel(), train);
                    h.assertTrue(train.getCurrentStation() == station, "The train stays at the station while it stands, driver or not");
                    h.assertTrue(net.createtraincontrol.train.TrainBrakeRelease.doors(train) < 0 == now - arrived < open,
                        "The doors are left to the station " + open + " ticks after the stop, at " + (now - arrived));
                    if (now - arrived >= open + 3) {
                        close.run();
                        h.succeed();
                        return;
                    }
                    h.runAfterDelay(1, () -> this.run());
                } catch (RuntimeException | Error error) {
                    close.run();
                    throw error;
                }
            }
        });
    }

    /** The driver's door key on a standing train: away from a station, with the handle in power, and at a station. */
    @GameTest(template = "test_empty")
    public static void theDoorKeyOpensAndClosesTheDoorsOfAStandingTrain(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("electroenergetics:red_electric_motor")).defaultBlockState();
        try (var fixture = track(h, CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState(), motor)) {
            var train = fixture.rig().train();
            var entity = fixture.rig().entities().getFirst();
            var contraption = entity.getContraption();
            BlockPos controls = new BlockPos(2, 1, 0);
            contraption.getBlocks().put(controls, new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo(controls,
                AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(com.simibubi.create.content.contraptions.actors.trainControls.ControlsBlock.FACING,
                    entity.getInitialOrientation().getCounterClockWise()), null));
            entity.setPos(h.absolutePos(new BlockPos(3, 3, 3)).getCenter());
            h.getLevel().addFreshEntity(entity);
            var player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(h.getLevel(),
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "DoorTest"));
            player.setPos(entity.position().add(2, 1, 0));
            entity.setControllingPlayer(player.getUUID());
            ((ICEETrainExtension)train).getElectricTrainData().hasCreativeSource = true;
            BlockPos block = new BlockPos(1, 2, 1);
            h.setBlock(block, AllBlocks.TRACK_STATION.get());
            var origin = EdgePointType.STATION.create();
            origin.setId(UUID.randomUUID());
            origin.name = "Door key origin";
            origin.blockEntityPos = h.absolutePos(block);
            origin.blockEntityDimension = h.getLevel().dimension();
            origin.setLocation(fixture.station().edgeLocation, 20);
            fixture.graph().addPoint(EdgePointType.STATION, origin);
            BlockPos local = new BlockPos(0, 1, 0);
            var info = new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo(local,
                AllBlocks.TRAIN_DOOR.get().defaultBlockState(), null);
            contraption.getBlocks().put(local, info);
            var context = new com.simibubi.create.content.contraptions.behaviour.MovementContext(h.getLevel(), info, contraption);
            context.firstMovement = false;
            context.position = Vec3.atCenterOf(h.absolutePos(new BlockPos(4, 20, 4)));
            var door = new com.simibubi.create.content.decoration.slidingDoor.SlidingDoorMovementBehaviour();
            java.util.function.BooleanSupplier opened = () -> {
                context.motion = new Vec3(0, 0, train.speed);
                door.tick(context);
                return com.simibubi.create.content.decoration.slidingDoor.SlidingDoorBlockEntity.isOpen(contraption.getBlocks().get(local).state());
            };
            Runnable key = () -> net.createtraincontrol.train.TrainMascon.doors(player, entity, controls);
            TrainTraction.update(h.getLevel(), train);
            var release = TrainTraction.state(train).release;

            h.assertTrue(!opened.getAsBoolean(), "Away from a station Create leaves the doors shut");
            key.run();
            h.assertTrue(opened.getAsBoolean() && release.keptOpen(), "The key opens the doors of a standing train away from a station");

            net.createtraincontrol.train.TrainMascon.receive(player, new net.createtraincontrol.train.MasconInputPacket(entity.getId(), controls, 0, 1, false, 1, false));
            net.createtraincontrol.train.TrainMascon.receive(player, new net.createtraincontrol.train.MasconInputPacket(entity.getId(), controls, 5, 1, false, 2, false));
            h.assertTrue(net.createtraincontrol.train.TrainMascon.session(train) != null, "The driver holds the handle in P5");
            for (int n = 0; n < 40; n++) {
                net.createtraincontrol.train.TrainMascon.control(train);
                TrainTraction.update(h.getLevel(), train);
            }
            h.assertTrue(train.speed == 0 && opened.getAsBoolean(), "The drive stays off while the key holds the doors open");
            key.run();
            h.assertTrue(!opened.getAsBoolean() && !release.keptOpen(), "The key closes the doors again");
            for (int n = 0; n < 40; n++) {
                net.createtraincontrol.train.TrainMascon.control(train);
                TrainTraction.update(h.getLevel(), train);
            }
            h.assertTrue(Math.abs(train.speed) > 1e-3, "With the doors closed the same notch moves the train");
            key.run();
            h.assertTrue(!release.keptOpen() && !opened.getAsBoolean(), "The key does nothing on a moving train");
            TrainTraction.update(h.getLevel(), train);
            h.assertTrue(net.createtraincontrol.train.TrainBrakeRelease.doors(train) == 0, "A train that moves is back to Create's doors");

            train.speed = 0;
            train.setCurrentStation(origin);
            TrainTraction.update(h.getLevel(), train);
            h.assertTrue(net.createtraincontrol.train.TrainBrakeRelease.doors(train) < 0 && !opened.getAsBoolean(),
                "A train that has just stopped at a station keeps its doors shut");
            key.run();
            h.assertTrue(net.createtraincontrol.train.TrainBrakeRelease.doors(train) == 0 && opened.getAsBoolean(),
                "The key opens them at once, on the side the station block allows");
            key.run();
            h.assertTrue(net.createtraincontrol.train.TrainBrakeRelease.doors(train) < 0 && !opened.getAsBoolean(),
                "The key closes the doors of a train at a station before it leaves");
            for (int n = 0; n < 40; n++) {
                net.createtraincontrol.train.TrainMascon.control(train);
                TrainTraction.update(h.getLevel(), train);
            }
            h.assertTrue(Math.abs(train.speed) > 1e-3 && train.getCurrentStation() == null, "The train leaves the station in P5");
            h.assertTrue(!opened.getAsBoolean() && net.createtraincontrol.train.TrainBrakeRelease.doors(train) == 0,
                "The doors the key closed stay shut as the train leaves, and the key no longer holds them");

            // A train first seen standing at a station arrived long ago: the station has opened its doors.
            train.speed = 0;
            train.setCurrentStation(origin);
            TrainTraction.invalidate(train);
            TrainTraction.update(h.getLevel(), train);
            h.assertTrue(opened.getAsBoolean(), "The station opens the doors of a train that has stood there");
            key.run();
            h.assertTrue(!opened.getAsBoolean() && net.createtraincontrol.train.TrainBrakeRelease.doors(train) < 0,
                "The first press closes doors the station opened");
            net.createtraincontrol.train.TrainMascon.remove(train.id);
            h.assertTrue(net.createtraincontrol.train.TrainBrakeRelease.doors(train) < 0, "The doors stay as the key left them without the driver's session");
            h.succeed();
        }
    }

}
