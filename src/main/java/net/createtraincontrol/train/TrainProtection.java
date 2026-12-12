package net.createtraincontrol.train;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.entity.TravellingPoint.IEdgePointListener;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.signal.SignalBoundary;
import com.simibubi.create.content.trains.station.GlobalStation;
import java.util.UUID;
import net.createtraincontrol.registry.CTTrains;
import net.createtraincontrol.train.dispatch.LineDispatch;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.util.thread.EffectiveSide;

/**
 * Speed limits from the signs a train has passed, and the braking pattern toward the next restriction ahead.
 * A train under navigation follows the pattern. A driven train is braked by its ATS unit once it runs past it,
 * and for that train a signal at danger is a restriction too. The driver may cut the unit out; the pattern is still read.
 * While a driver watches the cab display, the same reading reaches further and also reports the next station, the next
 * change of limit and the next signal; none of that changes the pattern. A driven train that stands close enough to the
 * stop position on that display arrives at the station.
 *
 * Everything here runs in the train tick, on the thread that moves the train.
 */
public final class TrainProtection {
    public static final double NONE = Double.POSITIVE_INFINITY;
    /** The pattern assumes this share of the planned brake, so a train riding it has brake to spare. */
    public static final double MARGIN = .9;
    /** ATS stops a train this many blocks short of a signal at danger. */
    public static final double OVERLAP = 3;
    /** Ticks of travel the pattern gives up for the brake to build once ATS calls for it. */
    public static final int LAG = 20;
    /** ATS lets go once the train is this far under the pattern: 3 km/h. */
    public static final double RELEASE = 3 / 72d;
    // ponytail: one fixed sight for every train; a station further away leaves its rows empty until the train is this close.
    /** How far ahead the cab display reads while a driver watches it, in blocks. */
    public static final double SIGHT = 2000;
    /** Minimum lookahead for the dispatch board while the train has a route or a driver. */
    private static final double DISPATCH_SIGHT = 128;
    /** A station stays on the cab display this far past its stop position. */
    public static final double NEAR = 20;
    /** A driven train that stops this close to a stop position, either side of it, has arrived at the station. */
    public static final double TOLERANCE = 2.5;
    /** The cab display flashes a lower limit ahead once the train is this many ticks of travel from its pattern. */
    public static final int WARNING = 100;

    /**
     * What lies ahead, for the cab display. The station distance is from the leading end to the stop position, negative
     * past it and NaN without a station. The next limit is NaN without a sign ahead and infinite for one that lifts the
     * limit. The warning is NaN until the train, at the speed it runs, is WARNING ticks of travel from the pattern toward
     * a lower next limit; from then until that sign is passed it is the share left of the distance the sign was at, from 1
     * down to 0, whatever the speed. The signal is 0 for none, then green, yellow, red and invalid, as its own block shows it.
     */
    public record View(String station, double stationDistance, double nextLimit, double nextLimitWarning, int signal, double signalDistance) {
        public static final View NONE = new View("", Double.NaN, Double.NaN, Double.NaN, 0, Double.NaN);
    }
    public record Ahead(double nextLimit, int signal, double signalDistance) {
        public static final Ahead NONE = new Ahead(Double.NaN, 0, Double.NaN);
    }
    private final TravellingPoint scout = new TravellingPoint();
    /** The limit each end of the train is under: the first carriage's end and the last one's. */
    private volatile double headLimit = NONE;
    private volatile double tailLimit = NONE;
    private volatile double pattern = NONE;
    private volatile boolean guarded;
    private volatile boolean braking;
    private volatile boolean changed;
    private volatile double heading = 1;
    private volatile View view = View.NONE;
    private Ahead dispatchAhead = Ahead.NONE;
    private volatile long watched = Long.MIN_VALUE / 2;
    /** The station on the display, the way the train ran when it was taken up, and where that end of the train was at the last reading. */
    private UUID station;
    /** The sign ahead whose limit the display flashes, and how far ahead it was when the flashing began. */
    private UUID warned;
    private double warnedFrom;
    private String stationName;
    private double stationHeading;
    private double stationDistance;
    private TrackNode endNode1;
    private TrackNode endNode2;
    private double endPosition;
    private double endLength;

    /** The speed a train may still have this far before a point it must pass at the target speed, braking at this rate. */
    public static double curve(double target, double rate, double distance) {
        return distance <= 0 ? target : Math.sqrt(target * target + 2 * rate * distance);
    }

    /**
     * Whether ATS holds the brake on: past the pattern it applies, and it stays on until the train is clearly under it.
     * A train it has stopped where the pattern is zero stays held.
     */
    public static boolean brakes(boolean held, double speed, double pattern) {
        return speed > pattern + 1e-6 || held && speed > pattern - RELEASE;
    }

    /**
     * Whether the cab bell rings for this change of the reported ATS state: the brake going on, or ATS letting go of it.
     * It stays silent when the unit appears or goes, and when the driver cuts it out.
     */
    public static boolean bell(int before, int after) {
        return before == 2 && after == 1 || after == 2 && (before == 1 || before == 3);
    }

    /**
     * A station's distance one reading on: what the reading measured, or without a measurement the last distance less
     * what the train has moved toward it. NaN once an unmeasured station is further than NEAR either way.
     */
    public static double tracked(double last, double seen, double moved) {
        double next = Double.isNaN(seen) ? last - moved : seen;
        return Double.isNaN(seen) && !(Math.abs(next) <= NEAR) ? Double.NaN : next;
    }

    /** The cab display is being shown; the reading reaches further for the next second and a half. */
    public View watch() {
        watched = TrainTraction.currentTick();
        return view;
    }

    /** The last lookahead collected on this train's tick, without activating the cab display. */
    public Ahead dispatchAhead() {
        return dispatchAhead;
    }

    /** The way the train is read: the way it last moved or its driver has since set it to leave, 1 toward its first carriage. */
    public double heading() {
        return heading;
    }

    /** The limit over the whole length of the train, blocks per tick. */
    public double limit() {
        return Math.min(headLimit, tailLimit);
    }

    /** The speed the train may have where it is now, blocks per tick. */
    public double pattern() {
        return pattern;
    }

    /** Whether the train's ATS unit is working. */
    public boolean guarded() {
        return guarded;
    }

    public boolean braking() {
        return braking;
    }

    /**
     * Whether ATS brakes a train its driver steers this way along the track. A train it holds at a signal may still
     * leave the way it came.
     */
    public static boolean braking(Train train, double direction) {
        var state = EffectiveSide.get().isClient() ? null : TrainTraction.state(train);
        return state != null && state.protection.braking && (train.speed != 0 || Math.signum(direction) == state.protection.heading);
    }

    /** One end of the train passes a sign. The leading end is the first carriage's while the train runs forward. */
    void passed(Train train, SpeedLimitPoint sign, TrackNode ahead, boolean leading) {
        if (!sign.governs(ahead)) {
            return;
        }
        if (leading == train.speed >= 0) {
            headLimit = sign.speed();
        } else {
            tailLimit = sign.speed();
        }
        changed = true;
    }

    /** Lets the limits be saved once a sign has changed them. Server thread. */
    boolean takeChange() {
        boolean was = changed;
        changed = false;
        return was;
    }

    double[] limits() {
        return new double[] {headLimit, tailLimit};
    }

    public void restore(double[] limits) {
        headLimit = limits[0];
        tailLimit = limits[1];
    }

    /** Adds the signs to what the train's ends report as they pass points on the track. */
    public static IEdgePointListener passing(Train train, IEdgePointListener original, boolean leading) {
        if (EffectiveSide.get().isClient() || !TrainTraction.enabled() && !LineDispatch.hasClosedBlocks()) {
            return original;
        }
        return (distance, couple) -> {
            if (leading && couple.getFirst() instanceof SignalBoundary signal
                    && entryClosed(train, signal, couple.getSecond().getSecond())) {
                // Stop at the boundary using the same travel callback as Create's automatic signal stop.
                train.speed = 0;
                return true;
            }
            if (couple.getFirst() instanceof SpeedLimitPoint sign) {
                var state = TrainTraction.state(train);
                if (state != null) {
                    state.protection.passed(train, sign, couple.getSecond().getSecond(), leading);
                }
                return false;
            }
            return original.test(distance, couple);
        };
    }

    /** Reads the track ahead once per train tick. */
    public static void survey(Train train) {
        survey(train, false);
    }

    public static void survey(Train train, boolean dispatch) {
        var state = TrainTraction.state(train);
        if (state != null && TrainTraction.enabled() && !EffectiveSide.get().isClient() && !train.carriages.isEmpty()) {
            state.protection.read(train, state, dispatch);
        }
    }

    private void read(Train train, TrainTraction.State state, boolean dispatch) {
        double speed = train.speed;
        if (speed != 0) {
            heading = Math.signum(speed);
        } else if (train.navigation.destination != null) {
            heading = train.navigation.destinationBehindTrain ? -1 : 1;
        } else if (!braking && TrainMascon.facing(train) != 0) {
            // A standing train is read the way its driver has set it to leave. One ATS holds stays read the way it came.
            heading = TrainMascon.facing(train);
        }
        boolean navigating = train.navigation.destination != null;
        // A schedule answers to Create's own signal logic; everything else is driven.
        boolean driven = !navigating || train.runtime.paused || train.runtime.getSchedule() == null;
        boolean guard = state.ats && state.potentialWatts > 0 && !train.derailed;
        double found = limit();
        var graph = train.graph;
        var lead = heading > 0 ? train.carriages.getFirst().getLeadingPoint() : train.carriages.getLast().getTrailingPoint();
        boolean signals = guard && driven;
        boolean closures = driven && LineDispatch.hasClosedBlocks();
        boolean viewing = TrainTraction.currentTick() - watched <= TrainMascon.TIMEOUT;
        boolean reporting = dispatch && (navigating || speed != 0 || braking || TrainMascon.session(train) != null);
        // A standing train is read as well while someone holds its handle, so the cab shows what lies ahead before it starts.
        boolean moving = speed != 0 || braking || viewing || (signals || closures) && TrainMascon.session(train) != null;
        // What the display learns: the next change of limit, the next signal's distance, the next station's and the warning.
        double[] shown = {Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN};
        int[] aspect = {0};
        GlobalStation[] stop = {null};
        UUID[] near = {null};
        double[] closurePattern = {Double.POSITIVE_INFINITY};
        dispatchAhead = Ahead.NONE;
        if (graph != null && !train.derailed && lead.edge != null
                && (reporting || moving && (signals || closures || viewing || !graph.getPoints(CTTrains.SPEED_LIMIT).isEmpty()))) {
            double rate = TrainBraking.planned(train) * MARGIN;
            // A driven train needs time for the brake to build; one under navigation brakes within the tick.
            double lag = Math.abs(speed) * (navigating ? 1 : LAG);
            double reach = speed * speed / (2 * rate) + lag + OVERLAP + 8;
            // The pattern is drawn from what lies within the braking distance, and nothing past a signal at danger. The display looks on.
            double reportRange = Math.max(reach, DISPATCH_SIGHT);
            if (navigating) {
                reportRange = Math.min(reportRange, train.navigation.distanceToDestination);
            }
            double sight = Math.max(reach, viewing ? SIGHT : reporting ? reportRange : 0);
            double limit = found;
            scout.node1 = lead.node1;
            scout.node2 = lead.node2;
            scout.edge = lead.edge;
            scout.position = lead.position;
            scout.upsideDown = lead.upsideDown;
            double[] lowest = {found};
            boolean[] closed = {false};
            var selector = navigating ? train.navigation.controlSignalScout() : scout.steer(train.manualSteer, new Vec3(0, 1, 0));
            scout.travel(graph, sight * heading, selector, (distance, couple) -> {
                if (distance > sight) {
                    return true;
                }
                boolean planned = moving && distance <= reach && !closed[0];
                boolean reportable = !navigating || distance <= train.navigation.distanceToDestination;
                TrackNode ahead = couple.getSecond().getSecond();
                if (couple.getFirst() instanceof SpeedLimitPoint sign) {
                    if (sign.governs(ahead)) {
                        if (planned) {
                            lowest[0] = Math.min(lowest[0], curve(sign.speed(), rate, distance - lag));
                        }
                        if (Double.isNaN(shown[0]) && sign.speed() != limit && (viewing || reportable)) {
                            shown[0] = sign.speed();
                            shown[4] = distance;
                            double spare = speed == 0 ? Double.POSITIVE_INFINITY
                                : (distance - lag - Math.max(0, speed * speed - sign.speed() * sign.speed()) / (2 * rate)) / Math.abs(speed);
                            // Braking lengthens the time left, so a sign once warned of stays warned of.
                            if (sign.speed() < limit && (sign.getId().equals(warned) || spare <= WARNING)) {
                                near[0] = sign.getId();
                                shown[3] = distance;
                            }
                        }
                    }
                    return false;
                }
                if (couple.getFirst() instanceof SignalBoundary signal) {
                    boolean primary = signal.isPrimary(ahead);
                    if (signal.blockEntities.get(primary).isEmpty()) {
                        return false;
                    }
                    if (aspect[0] == 0 && (viewing || reportable)) {
                        aspect[0] = signalAspect(signal, primary);
                        shown[1] = distance;
                    }
                    if (closures && planned && entryClosed(train, signal, ahead)) {
                        closurePattern[0] = curve(0, rate, distance - lag - OVERLAP);
                        return !viewing && !reporting;
                    }
                    if (signals && planned && danger(train, signal, ahead)) {
                        lowest[0] = Math.min(lowest[0], curve(0, rate, distance - lag - OVERLAP));
                        closed[0] = true;
                        return !viewing && !reporting;
                    }
                    return false;
                }
                // Under navigation the train stops at its destination and runs through the stations before it.
                if (stop[0] == null && couple.getFirst() instanceof GlobalStation platform && platform.canApproachFrom(ahead)
                    && (!navigating || platform == train.navigation.destination)) {
                    stop[0] = platform;
                    shown[2] = distance;
                }
                return false;
            }, scout.ignoreTurns(), scout.ignorePortals());
            found = lowest[0];
            if (reporting) {
                boolean seesSignal = shown[1] <= reportRange;
                dispatchAhead = new Ahead(shown[4] <= reportRange ? shown[0] : Double.NaN,
                    seesSignal ? aspect[0] : 0, seesSignal ? shown[1] : Double.NaN);
            }
        }
        if (!viewing || near[0] == null) {
            warned = null;
        } else if (!near[0].equals(warned)) {
            warned = near[0];
            warnedFrom = shown[3];
        }
        if (!viewing) {
            station = null;
            view = View.NONE;
        } else {
            if (station != null) {
                // Past its stop position the reading no longer meets the station, so the distance follows the end of the train that led there.
                var end = stationHeading > 0 ? train.carriages.getFirst().getLeadingPoint() : train.carriages.getLast().getTrailingPoint();
                boolean met = stop[0] != null && stop[0].getId().equals(station) && heading == stationHeading;
                stationDistance = tracked(stationDistance, met ? shown[2] : Double.NaN, moved(end, speed) * stationHeading);
                if (Double.isNaN(stationDistance)) {
                    station = null;
                }
            }
            if (station == null && stop[0] != null) {
                station = stop[0].getId();
                stationName = stop[0].name;
                stationHeading = heading;
                stationDistance = shown[2];
            }
            if (station != null) {
                var end = stationHeading > 0 ? train.carriages.getFirst().getLeadingPoint() : train.carriages.getLast().getTrailingPoint();
                endNode1 = end.node1;
                endNode2 = end.node2;
                endPosition = end.position;
                endLength = end.edge == null ? 0 : end.edge.getLength();
            }
            view = new View(station == null ? "" : stationName, station == null ? Double.NaN : stationDistance, shown[0],
                shown[3] <= 0 ? 0 : Math.min(1, shown[3] / warnedFrom), aspect[0], shown[1]);
            if (speed == 0 && station != null && Math.abs(stationDistance) <= TOLERANCE && !navigating && train.currentStation == null
                && graph != null && !train.derailed && (train.runtime.getSchedule() == null || train.runtime.paused)) {
                arrive(train, graph.getPoint(EdgePointType.STATION, station));
            }
        }
        pattern = Math.min(found, closurePattern[0]);
        guarded = guard;
        braking = !navigating && (brakes(braking, Math.abs(speed), closurePattern[0])
            || guard && !TrainMascon.atsCutOut(train) && brakes(braking, Math.abs(speed), found));
    }

    /**
     * A driven train stands at a station, as one Create has steered there does: its doors open on the station's side
     * and the station block sees it. Create's own arrival is not used, for it would also tell a paused schedule that
     * the train has reached wherever that schedule was heading. A station another train stands at is left to that train.
     */
    private static void arrive(Train train, GlobalStation platform) {
        if (platform == null) {
            return;
        }
        // Create hands a station to the nearest train bound for it; a train standing there is nearer than any still on its way.
        train.navigation.distanceToDestination = 0;
        platform.reserveFor(train);
        if (platform.getNearestTrain() == train) {
            train.setCurrentStation(platform);
        }
    }

    /**
     * How far this end of the train has gone toward its second node since the last reading. The train's speed stands in
     * where the end is more than one edge on, or where the two differ by more than a block, as after the train turned round.
     */
    private double moved(TravellingPoint end, double speed) {
        double moved = speed;
        if (end.edge != null && end.node1 == endNode1 && end.node2 == endNode2) {
            moved = end.position - endPosition;
        } else if (end.edge != null && end.node1 == endNode2) {
            moved = endLength - endPosition + end.position;
        } else if (end.edge != null && end.node2 == endNode1) {
            moved = -(endPosition + end.edge.getLength() - end.position);
        }
        return Math.abs(moved - speed) > 1 ? speed : moved;
    }

    /** Whether a signal facing a train that heads for this node shows stop for it. */
    private static boolean danger(Train train, SignalBoundary signal, TrackNode ahead) {
        boolean primary = signal.isPrimary(ahead);
        if (signal.blockEntities.get(primary).isEmpty()) {
            return false;
        }
        var group = Create.RAILWAYS.signalEdgeGroups.get(signal.groups.get(primary));
        return signal.isForcedRed(primary) || group != null && group.isOccupiedUnless(train);
    }

    private static boolean entryClosed(Train train, SignalBoundary signal, TrackNode ahead) {
        UUID id = signal.getGroup(ahead);
        if (!LineDispatch.blockClosed(id, train)) {
            return false;
        }
        var group = Create.RAILWAYS.signalEdgeGroups.get(id);
        return group != null && !group.trains.contains(train);
    }

    public static int signalAspect(SignalBoundary signal, boolean side) {
        return switch (signal.cachedStates.get(side)) {
            case GREEN -> 1;
            case YELLOW -> 2;
            case RED -> 3;
            case INVALID -> 4;
        };
    }

    /** The speed Create may steer for: the pattern while it navigates, and a stop while ATS brakes a driven train. */
    public static double target(Train train, double target) {
        var state = TrainTraction.enabled() && !EffectiveSide.get().isClient() ? TrainTraction.state(train) : null;
        if (state == null) {
            return target;
        }
        if (train.navigation.destination == null) {
            return braking(train, target) ? 0 : target;
        }
        return Math.copySign(Math.min(Math.abs(target), state.protection.pattern), target);
    }
}
