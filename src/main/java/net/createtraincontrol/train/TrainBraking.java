package net.createtraincontrol.train;

import com.george_vi.electroenergetics.config.CEEConfigs;
import com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;
import net.createtraincontrol.train.sound.DriveSoundState;
import net.createmod.catnip.data.Couple;

/**
 * Sets the braking rate from the train's weight, the weather and the grade, and measures controlled braking.
 * Create's navigation still decides when to brake.
 *
 * Train ticks hand their work to the next settlement instead of matching it by tick number:
 * Create Threaded Trains runs them on another thread, outside the server tick events.
 */
public final class TrainBraking {
    public static final double SERVICE = TrainPerformance.BRAKING_ACCELERATION / 400;
    /** Game scale: Create grades are far steeper than real ones, so gravity along the track counts for 1/16. */
    public static final double GRADE = 9.81 / 16 / 400;
    /** A curve of radius R resists like a climb of 0.8/R, the shape of the usual approximation for real track. */
    public static final double CURVE = .8;
    /** Coasting resistance per unit of mass, blocks/tick²: rolling, and air drag by the speed in m/s squared. */
    public static final double ROLLING = 9.81 * .0025 / 400;
    public static final double AIR = .00005 / 400;
    /** Wheel-rail adhesion at rest, dry and wet. It falls with speed as 85 / (85 + km/h), the shape of planning curves for real track. */
    public static final double DRY = .32;
    public static final double WET = .16;
    public static final double OVERLOAD_FLOOR = .6;
    /** After braking for a stop, Create's request for power is answered by coasting for this long. */
    public static final int EASING_TICKS = 20;
    private static final int STEPS = 8;
    /** A train under navigation runs the last CRAWL_DISTANCE blocks to its stop at 1 km/h. */
    public static final double CRAWL = 1 / 72d;
    public static final double CRAWL_DISTANCE = .25;
    /** Blocks a stop is planned to need beyond the brake's own distance: Create's quarter block of overshoot, the crawl and half a block. */
    public static final double RESERVE = 1;
    /** Rain the weather cycle starts within this many ticks counts for a planned stop: longer than a fast train brakes for. */
    private static final int SOON = 2400;
    private volatile double grip = 1;
    /** Share of the carriages standing in rain or snow. */
    private volatile double wetness;
    /** The wetness a stop is planned with: all of it while rain falls in the train's dimension or is about to, whatever covers the train now. */
    private volatile double forecast;
    /** Rise per block along the train, toward the first carriage. */
    private volatile double slope;
    /** Turn in radians per block along the train: one over the radius of the curve it is on. */
    private volatile double curve;
    /** Climb per block, curves included, from the train to the point Create is stopping it at; NaN without one. */
    private volatile double ahead = Double.NaN;

    /** Brake force left of the nominal: the equipment is sized for a load per bogey. */
    public static double grip(double kilograms, int bogeys) {
        return Math.clamp(bogeys * TractionConfig.BRAKE_BOGEY_KG.get() / Math.max(1, kilograms), OVERLOAD_FLOOR, 1);
    }

    /** The most the rails can transmit at this speed, braking or driving, in blocks/tick². */
    public static double adhesion(double speed, double wetness) {
        return 9.81 / 400 * (DRY + (WET - DRY) * wetness) * 85 / (85 + Math.abs(speed) * 72);
    }

    /**
     * Deceleration in blocks/tick²: the nominal brake, as far as its load and the adhesion at this speed allow,
     * plus the climb per block in the direction of travel.
     */
    public static double rate(double nominal, double grip, double wetness, double speed, double climb) {
        return Math.max(0, Math.min(nominal * grip, adhesion(speed, wetness)) + GRADE * climb);
    }

    /**
     * The constant rate that stops from this speed in the same distance, which is what Create's v²/2a expects.
     * A fixed sum over the speeds on the way down; nothing is solved.
     */
    public static double effective(double nominal, double grip, double wetness, double speed, double climb) {
        double top = Math.abs(speed);
        double sum = 0;
        for (int i = 0; i < STEPS; i++) {
            sum += (i + .5) / Math.max(SERVICE / 16, rate(nominal, grip, wetness, top * (i + .5) / STEPS, climb));
        }
        return STEPS * STEPS / 2d / sum;
    }

    /**
     * The rate Create is given for a stop under navigation. Its v²/2a then starts the stop where a brake held at
     * MARGIN of the planned one would, a tick of travel and RESERVE blocks earlier.
     */
    public static double scheduled(double planned, double speed) {
        double v = Math.max(Math.abs(speed), CRAWL);
        return v * v / (v * v / (planned * TrainProtection.MARGIN) + 2 * (v + RESERVE));
    }

    /**
     * What a train braking for its stop loses in a tick. It takes the share of the brake the stop was planned with
     * that the distance left calls for, so it is down to a crawl CRAWL_DISTANCE short of the stop, and crawls the rest.
     * It gets no more than the rails carry now, and loses no less than it would with the brake off.
     *
     * @param now      the full brake on the rails as they are
     * @param expected the full brake on the rails as the stop was planned
     * @param planned  the constant rate the stop was planned with
     * @param coasting what the train loses with neither power nor brake
     */
    public static double approach(double now, double expected, double planned, double coasting, double speed, double distance) {
        double v = Math.abs(speed);
        if (v <= CRAWL) {
            return 0;
        }
        // Create slows the train before it moves it, which takes half the speed lost off the distance.
        double needed = (v * v - CRAWL * CRAWL) / Math.max(1e-9, 2 * (distance - CRAWL_DISTANCE) + v - CRAWL);
        return Math.min(v - CRAWL, Math.max(Math.min(now, expected * needed / planned), Math.min(now, coasting)));
    }

    /** What this train loses in a tick while Create brakes it for the stop it is navigating to. */
    public static double approach(Train train) {
        var state = TrainTraction.state(train);
        double now = rate(train, SERVICE);
        if (state == null) {
            return now;
        }
        var navigation = train.navigation;
        return approach(now, rate(SERVICE, state.brakes.grip, state.brakes.forecast, train.speed, state.brakes.climb(train.speed)),
            planned(train), coasting(train), train.speed,
            navigation.waitingForSignal == null ? navigation.distanceToDestination : navigation.distanceToSignal);
    }

    /** The climb per block that resists a train moving this way: the grade under it, plus the curve it is on. */
    private double climb(double direction) {
        return direction == 0 ? 0 : slope * Math.signum(direction) + CURVE * curve;
    }

    /** What a nominal brake rate takes off this train's speed where it is now. */
    public static double rate(Train train, double nominal) {
        var state = TrainTraction.state(train);
        return state == null ? nominal : rate(nominal, state.brakes.grip, state.brakes.wetness, train.speed, state.brakes.climb(train.speed));
    }

    /** The rise per block of the track under the train, positive where the first carriage stands higher. */
    public static double grade(Train train) {
        var state = TrainTraction.state(train);
        return state == null ? 0 : state.brakes.slope;
    }

    /** Acceleration from gravity alone, positive toward the first carriage. */
    public static double gravity(Train train) {
        var state = TrainTraction.state(train);
        return state == null ? 0 : -GRADE * state.brakes.slope;
    }

    /** What the curve holds a moving train back with. */
    public static double curveDrag(Train train, double speed) {
        var state = TrainTraction.state(train);
        return state == null || speed == 0 ? 0 : GRADE * CURVE * state.brakes.curve;
    }

    /** What the brake and the curve hold the train with, moving or at rest; gravity is not part of it. */
    public static double friction(Train train, double nominal, double speed) {
        var state = TrainTraction.state(train);
        return (state == null ? nominal : Math.min(nominal * state.brakes.grip, adhesion(speed, state.brakes.wetness))) + curveDrag(train, speed);
    }

    /**
     * What holds a train back with neither power nor brake. The resistance is per unit of mass, so a light train
     * does not stop sooner; the tables' drag only sets the top speed.
     */
    public static double running(Train train, double speed) {
        double metres = Math.abs(speed) * 20;
        return ROLLING + AIR * metres * metres + curveDrag(train, speed);
    }

    /** Speed a moving train loses per tick while coasting. Negative when a descent outweighs the resistance. */
    public static double coasting(Train train) {
        return running(train, train.speed) - Math.signum(train.speed) * gravity(train);
    }

    /** What the grade and the curve take from a train driving this way, in blocks/tick². Negative on a descent. */
    public static double resistance(Train train, double direction) {
        var state = TrainTraction.state(train);
        return state == null ? 0 : GRADE * state.brakes.climb(direction);
    }

    /** The most the rails let this train accelerate by. */
    public double adhesion(double speed) {
        return adhesion(speed, wetness);
    }

    /**
     * The full service rate a stop is planned with. Gravity's work depends only on the height left to the stop,
     * so the mean climb to it stands in for the grades on the way. A train under navigation counts the rails as wet
     * by the forecast; a driven one by what falls on it, as its ATS pattern always has.
     */
    public static double planned(Train train) {
        var state = TrainTraction.state(train);
        if (state == null) {
            return SERVICE;
        }
        double ahead = state.brakes.ahead;
        return effective(SERVICE, state.brakes.grip, train.navigation.destination == null ? state.brakes.wetness : state.brakes.forecast, train.speed,
            Double.isNaN(ahead) ? state.brakes.climb(train.speed) : ahead);
    }

    /** Server thread, once a tick. */
    void condition(net.minecraft.server.level.ServerLevel level, Train train, double kilograms) {
        int bogeys = 0;
        int wet = 0;
        for (var car : train.carriages) {
            bogeys += car.isOnTwoBogeys() ? 2 : 1;
            boolean[] here = new boolean[1];
            car.forEachPresentEntity(entity -> here[0] |= precipitation(entity.level(), entity.blockPosition().above()));
            wet += here[0] ? 1 : 0;
        }
        grip = grip(kilograms, bogeys);
        wetness = (double)wet / train.carriages.size();
        // The carriages say what falls on them now, and a train outside loaded chunks says nothing. The stop is planned
        // by the weather of the dimension instead: a roof, a tunnel or an unloaded chunk ends before the stop does.
        var node = train.carriages.getFirst().getLeadingPoint().node1;
        var world = node == null ? null : level.getServer().getLevel(node.getLocation().dimension);
        forecast = world != null && (world.isRaining() || world.dimensionType().hasSkyLight() && rainSoon(level)) ? 1 : wetness;
    }

    /** Whether the weather cycle starts rain within SOON ticks. The overworld keeps the clock for every dimension. */
    private static boolean rainSoon(net.minecraft.server.level.ServerLevel level) {
        var weather = level.getServer().getWorldData().overworldData();
        return level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_WEATHER_CYCLE) && !weather.isRaining()
            && weather.getClearWeatherTime() == 0 && weather.getRainTime() > 0 && weather.getRainTime() <= SOON;
    }

    /** Rain or snow falling on this block: Level.isRainingAt without its rain-only biome test. */
    private static boolean precipitation(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        return level.isRaining() && level.canSeeSky(pos)
            && level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, pos).getY() <= pos.getY()
            && level.getBiome(pos).value().getPrecipitationAt(pos) != net.minecraft.world.level.biome.Biome.Precipitation.NONE;
    }

    /** Reads the track once per train tick, on the thread that moves the train. */
    public static void survey(Train train) {
        var state = TrainTraction.state(train);
        if (state == null || !TrainTraction.enabled() || net.neoforged.fml.util.thread.EffectiveSide.get().isClient()) {
            return;
        }
        double slope = 0;
        double curve = 0;
        double ahead = Double.NaN;
        var graph = train.graph;
        var head = train.carriages.getFirst().getLeadingPoint();
        var tail = train.carriages.getLast().getTrailingPoint();
        if (graph != null && !train.derailed && head.edge != null && tail.edge != null
            && head.node1.getLocation().dimension == tail.node1.getLocation().dimension) {
            var front = head.edge.getPosition(graph, head.position / head.edge.getLength());
            var rear = tail.edge.getPosition(graph, tail.position / tail.edge.getLength());
            double length = front.distanceTo(rear);
            slope = length > 1 ? (front.y - rear.y) / length : 0;
            var heading = head.edge.getDirectionAt(head.position).multiply(1, 0, 1).normalize();
            double turned = Math.acos(Math.clamp(heading.dot(tail.edge.getDirectionAt(tail.position).multiply(1, 0, 1).normalize()), -1, 1));
            curve = length > 1 && Double.isFinite(turned) ? turned / length : 0;
            var signal = train.navigation.waitingForSignal;
            TrackEdgePoint stop = signal == null ? train.navigation.destination : graph.getPoint(EdgePointType.SIGNAL, signal.getFirst());
            double distance = signal == null ? train.navigation.distanceToDestination : train.navigation.distanceToSignal;
            if (stop != null && distance > 1 && stop.edgeLocation.getFirst().dimension == head.node1.getLocation().dimension) {
                var first = graph.locateNode(stop.edgeLocation.getFirst());
                var second = graph.locateNode(stop.edgeLocation.getSecond());
                var edge = first == null || second == null ? null : graph.getConnection(Couple.create(first, second));
                if (edge != null) {
                    // The train is taken to stand level and straight at the stop, so its middle has this far to climb.
                    double rise = edge.getPosition(graph, stop.position / edge.getLength()).y - (front.y + rear.y) / 2;
                    // Curves on the way resist too. They turn the train at least as far as its heading differs from the stop's,
                    // whichever way that edge runs.
                    double turn = Math.acos(Math.clamp(Math.abs(heading.dot(edge.getDirectionAt(stop.position).multiply(1, 0, 1).normalize())), 0, 1));
                    ahead = Math.clamp((rise + (Double.isFinite(turn) ? CURVE * turn : 0)) / distance, -1, 1);
                }
            }
        }
        state.brakes.slope = slope;
        state.brakes.curve = curve;
        state.brakes.ahead = ahead;
    }

    private static final long WAITING = Long.MIN_VALUE;
    private double pendingJoules;
    private double pendingSpeed;
    /** The server tick that settled the pending work, or WAITING until one does. */
    private long pendingTick = -100;
    private long settledTick = -100;
    private long brakedTick = -100;
    private long feeTick = -100;
    private double nativeBefore;
    private double nativeDebit;
    private double nativeCredit;
    private double brakeWatts;
    private double soundWatts;
    private double recoveredWatts;

    public static boolean reducing(double speed, double target) {
        return Double.isFinite(speed) && Double.isFinite(target) && Math.abs(speed) > 1e-4
            && (Math.signum(speed) != Math.signum(target) || Math.abs(target) < Math.abs(speed) - 1e-6);
    }

    public static void afterControl(Train train, double before, double target) {
        if (!TrainTraction.enabled() || net.neoforged.fml.util.thread.EffectiveSide.get().isClient()) {
            return;
        }
        var state = TrainTraction.state(train);
        if (state != null && TrainMascon.emergency(train)) {
            state.brakes.airBrake();
            state.soundCode = 0;
            return;
        }
        if (state == null || !state.ownVvvf || state.ratedElectric <= 0
            || !state.assembly.valid() || state.assembly.cars().size() != train.carriages.size()
            || train.derailed || train.carriageWaitingForChunks != -1 || !reducing(before, target)
            || !Double.isFinite(train.speed) || Math.abs(train.speed) >= Math.abs(before)
            || train.carriages.stream().anyMatch(car -> car.stalled)) {
            return;
        }
        if (!powered(train, state)) {
            return;
        }
        // The grade and the curve did part of this, or worked against the brake on a descent; only the brake's own work is recoverable.
        double braked = Math.max(0, 1 - GRADE * state.brakes.climb(before) / (Math.abs(before) - Math.abs(train.speed)));
        // Air brakes the share the regeneration did not take.
        double joules = .5 * state.assembly.performance().kilograms() * 400 * (before * before - train.speed * train.speed) * braked
            * state.air.regenShare();
        if (Double.isFinite(joules) && joules > 0) {
            state.brakes.measure(joules, Math.abs(before) * 20);
            state.demandUntil = TrainTraction.currentTick() - 1;
        }
    }

    private static boolean powered(Train train, TrainTraction.State state) {
        var data = ((ICEETrainExtension)train).getElectricTrainData();
        return data.hasCreativeSource || data.accumulatorCharge > .001
            || state.voltage > CEEConfigs.server().voltageValues.trainMinVoltage.get();
    }

    /** Whether the drive can regenerate now: the conditions {@link #afterControl} measures under, before the speed has changed. */
    public static boolean regenAvailable(Train train, TrainTraction.State state) {
        return TrainTraction.enabled() && state.ownVvvf && state.ratedElectric > 0 && state.assembly.valid()
            && state.assembly.cars().size() == train.carriages.size() && !train.derailed && train.carriageWaitingForChunks == -1
            && train.carriages.stream().noneMatch(car -> car.stalled) && powered(train, state);
    }

    private synchronized void measure(double joules, double speed) {
        if (pendingTick != WAITING) {
            pendingJoules = 0;
            pendingSpeed = 0;
            pendingTick = WAITING;
        }
        pendingJoules += joules;
        pendingSpeed = Math.max(pendingSpeed, speed);
    }

    public synchronized boolean measuredNow() {
        return pendingJoules > 0 && (pendingTick == WAITING || pendingTick == TrainTraction.currentTick());
    }

    private synchronized void airBrake() {
        pendingJoules = 0;
        pendingSpeed = 0;
        pendingTick = -100;
        brakeWatts = 0;
        soundWatts = 0;
        recoveredWatts = 0;
    }

    /** Holds the braking sound over one settlement that found no work, such as a late train tick. */
    public synchronized boolean sounding() {
        return TrainTraction.currentTick() - brakedTick <= 1 && soundWatts > 0;
    }

    public synchronized int soundCode(double ratedWatts) {
        return DriveSoundState.braking(ratedWatts > 0 ? soundWatts / ratedWatts : 0);
    }

    public double recoveredWatts() {
        return TrainTraction.currentTick() - settledTick <= 1 ? recoveredWatts : 0;
    }

    public void beforeNative(Train train) {
        long tick = TrainTraction.currentTick();
        if (feeTick != tick) {
            feeTick = tick;
            nativeDebit = 0;
            nativeCredit = 0;
        }
        nativeBefore = ((ICEETrainExtension)train).getElectricTrainData().accumulatorCharge;
    }

    public double afterNative(Train train) {
        if (feeTick != TrainTraction.currentTick()) {
            return 0;
        }
        var data = ((ICEETrainExtension)train).getElectricTrainData();
        double change = data.accumulatorCharge - nativeBefore;
        if (!Double.isFinite(change)) {
            return 0;
        }
        double debitLimit = 1d / CEEConfigs.server().trainValues.ticksPerAccumulatorOnTrain.get();
        double debit = Math.min(debitLimit, Math.max(0, -change));
        nativeDebit += debit;
        nativeCredit += Math.max(0, change);
        var assisting = TrainTraction.state(train);
        if (change > 0 && assisting != null && assisting.batteryAssistWatts > 0) {
            // CEE charges on the timer whenever the line is live; a battery assisting the drive is discharging instead.
            data.accumulatorCharge -= change;
            nativeCredit -= change;
            Create.RAILWAYS.markTracksDirty();
            return debit;
        }
        // CEE can finish its asynchronous simulation after ServerTick.Post. Reconcile that
        // actual charge change against the already-settled brake, without replaying its work.
        if (settledTick == feeTick && brakeWatts > 0 && measuredNow() && !data.hasCreativeSource && data.accumulators > 0) {
            var state = TrainTraction.state(train);
            double scale = joulesPerCharge(state);
            double accepted = recoveredWatts / 20 / scale;
            double rate = 1d / CEEConfigs.server().trainValues.ticksPerAccumulatorChargeOnTrain.get();
            double excess = Math.max(0, accepted - Math.max(0, rate - nativeCredit));
            recoveredWatts = Math.max(0, accepted - excess) * scale * 20;
            data.accumulatorCharge = Math.clamp(data.accumulatorCharge + debit - excess, 0, data.accumulators);
            nativeDebit -= debit;
            Create.RAILWAYS.markTracksDirty();
            TrainBatteryStorage.sync(train);
        }
        return debit;
    }

    public static double joulesPerCharge(TrainTraction.State state) {
        // A conservative gameplay conversion to CEE's timed units, not a new kWh battery capacity.
        return Math.max(500_000, state.ratedElectric / state.efficiency)
            * CEEConfigs.server().trainValues.ticksPerAccumulatorOnTrain.get() / 20d;
    }

    public synchronized void settle(Train train, TrainTraction.State state) {
        if (TrainMascon.emergency(train)) {
            airBrake();
            return;
        }
        long tick = TrainTraction.currentTick();
        if (settledTick == tick) {
            return;
        }
        settledTick = tick;
        recoveredWatts = 0;
        brakeWatts = 0;
        boolean measured = measuredNow();
        if (pendingTick == WAITING) {
            pendingTick = tick;
        }
        if (!measured || train.derailed || !state.assembly.valid()) {
            return;
        }
        double fade = Math.clamp(pendingSpeed / 2, 0, 1);
        brakeWatts = Math.min(pendingJoules * 20, state.ratedElectric) * state.efficiency * fade;
        soundWatts = brakeWatts;
        brakedTick = tick;
        var data = ((ICEETrainExtension)train).getElectricTrainData();
        double scale = joulesPerCharge(state);
        if (data.accumulators > 0 && Double.isFinite(data.accumulatorCharge) && !data.hasCreativeSource) {
            double charge = Math.clamp(data.accumulatorCharge, 0, data.accumulators);
            double refunded = feeTick == tick ? nativeDebit : 0;
            double charged = feeTick == tick ? nativeCredit : 0;
            double room = Math.max(0, data.accumulators - charge - refunded);
            double chargeLimit = 1d / CEEConfigs.server().trainValues.ticksPerAccumulatorChargeOnTrain.get();
            double rate = charged >= chargeLimit * (1 - 1e-9) ? 0 : chargeLimit - charged;
            double recovered = Math.min(Math.min(room, rate), Math.min(brakeWatts, data.accumulators * 500_000d) / 20 / scale);
            recoveredWatts = recovered * scale * 20;
            // CEE charges a full timed driving tick even when braking. Refund only its measured debit,
            // then charge the instruments' existing auxiliary load rather than inventing traction demand.
            double auxiliary = refunded > 0 || state.voltage <= CEEConfigs.server().voltageValues.trainMinVoltage.get()
                ? Math.max(1, train.carriages.size()) * 2000d / 20 / scale : 0;
            data.accumulatorCharge = Math.clamp(charge + refunded + recovered - auxiliary, 0, data.accumulators);
            Create.RAILWAYS.markTracksDirty();
        }
        state.soundCode = DriveSoundState.braking(brakeWatts / state.ratedElectric);
    }
}
