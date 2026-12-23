package net.createtraincontrol.train;

import net.createtraincontrol.train.dispatch.DispatchPlans;

import java.util.UUID;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.sounds.SoundSource;

/**
 * A scheduled train's departure, after Create has checked the departure signal: the doors close, the brake releases
 * once per attempt, the train leaves. Also holds the doors shut for a moment after the train has stopped at a station.
 *
 * The train tick runs a departure and the contraption's tick asks about the doors, on different threads under
 * Create Threaded Trains.
 */
public final class TrainBrakeRelease {
    /** Ticks a train stands at a station before its doors open: the crew checks where it has stopped first. */
    public static final int DOOR_OPEN_TICKS = 30;
    /** Ticks from the doors starting to close to the brake release. Create's doors take about 7 of them to slide shut. */
    public static final int DOOR_CLOSE_TICKS = 40;
    /** Ticks from the brake release to the train moving. */
    public static final int DEPARTURE_TICKS = 20;
    /** Doors stay shut this many ticks after a departure last ran, which covers a late train tick and the tick it leaves on. */
    private static final int LAPSE = 5;
    private static final long LONG_AGO = Long.MIN_VALUE / 2;
    private UUID station;
    private UUID destination;
    private volatile long started;
    private volatile long checked = -100;
    /** Ticks this departure waits before the brake release: the door time, or none if the doors never opened. */
    private volatile int doors;
    private boolean released;
    private long lastSound = -100;
    private int releases;
    private UUID standingAt;
    private long arrived = LONG_AGO;
    private boolean seen;
    /**
     * The driver's door key: 1 opens the doors, -1 holds them shut, 0 leaves them to the station. It belongs to the
     * train and not to the driver's session, so the doors stay open for a driver who gets up; it lapses when the train
     * moves or a schedule takes it.
     */
    private volatile int byKey;
    /** The tick until which the departure melody plays and the doors stay open for it. */
    private volatile long melodyUntil = LONG_AGO;

    /** The tick the train arrived at the station it stands at. A train first seen standing at one arrived long ago. */
    synchronized long standing(Train train) {
        if (byKey != 0 && (Math.abs(train.speed) > 1e-4 || train.navigation.destination != null
            || train.runtime.getSchedule() != null && !train.runtime.paused)) {
            byKey = 0;
        }
        var here = train.getCurrentStation();
        UUID id = here == null ? null : here.id;
        if (!java.util.Objects.equals(id, standingAt)) {
            standingAt = id;
            arrived = seen ? TrainTraction.currentTick() : LONG_AGO;
        }
        seen = true;
        return arrived;
    }

    /**
     * What this mod says about the doors of a train: -1 they stay shut, 1 they open, 0 Create decides as it always has.
     * They stay shut while the train leaves a station, just after it has stopped at one, and after the driver's key
     * has closed them. The key opens them at once; at a station that still leaves the side to the station.
     */
    public static int doors(Train train) {
        var state = train == null || !TrainTraction.managed(train) ? null : TrainTraction.state(train);
        if (state == null) {
            return DispatchPlans.atTechnicalStop(train) ? -1 : 0;
        }
        var release = state.release;
        long now = TrainTraction.currentTick();
        int key = release.byKey;
        if (key >= 0 && now < release.melodyUntil) {
            return 0;
        }
        if (key < 0 || now - release.checked <= LAPSE) {
            return -1;
        }
        boolean docked = train.getCurrentStation() != null;
        if (key > 0) {
            // ponytail: away from a station every door opens; a left and a right key if drivers need to pick the side.
            return docked ? 0 : 1;
        }
        return docked && (DispatchPlans.atTechnicalStop(train) || now - release.standing(train) < DOOR_OPEN_TICKS) ? -1 : 0;
    }

    public static boolean doorsShut(Train train) {
        return doors(train) < 0;
    }

    /** The driver's key on a standing train: closes doors that are open, opens the others. Returns whether they now open. */
    boolean key(Train train) {
        boolean open = byKey > 0 || byKey == 0 && train.getCurrentStation() != null && doors(train) == 0;
        byKey = open ? -1 : 1;
        return !open;
    }

    /** Whether the driver's key holds the doors open; the drive stays off until the key closes them. */
    public boolean keptOpen() {
        return byKey > 0;
    }

    public static boolean beforeDeparture(Train train) {
        var state = TrainTraction.state(train);
        if (!TrainTraction.managed(train) || state == null || state.assembly == null || !state.assembly.valid()
            || train.runtime.getSchedule() == null || train.runtime.paused || train.derailed
            || train.navigation.destination == null || train.getCurrentStation() == null || Math.abs(train.speed) > 1e-4) {
            return false;
        }
        return state.release.waitForRelease(train);
    }

    /** Countdown the dispatcher can budget before Create has started navigation. */
    public static int dispatchDelay(Train train, int dwellTicks) {
        var state = TrainTraction.state(train);
        if (!TrainTraction.managed(train) || state == null || state.assembly == null || !state.assembly.valid()) {
            return 0;
        }
        int full = DOOR_CLOSE_TICKS + DEPARTURE_TICKS;
        if (dwellTicks >= DOOR_OPEN_TICKS + full || TrainTraction.currentTick() - state.release.standing(train) >= DOOR_OPEN_TICKS) {
            return full;
        }
        return DEPARTURE_TICKS;
    }

    private boolean waitForRelease(Train train) {
        var state = TrainTraction.state(train);
        long now = TrainTraction.currentTick();
        if (state.potentialWatts <= 0 || train.carriageWaitingForChunks != -1 || train.carriages.stream().anyMatch(car -> car.stalled)) {
            checked = -100;
            return true;
        }
        UUID at = train.getCurrentStation().id;
        UUID to = train.navigation.destination.id;
        if (!at.equals(station) || !to.equals(destination) || now - checked > 1) {
            station = at;
            destination = to;
            started = now;
            released = false;
            // A stop too short for the doors to open leaves as it always has, without the door time.
            boolean opened = DispatchPlans.atTechnicalStop(train) ? byKey > 0 : now - standing(train) >= DOOR_OPEN_TICKS;
            // A departure forced from the operation panel leaves without its melody.
            int melody = net.createtraincontrol.train.dispatch.LineDispatch.forced(train) ? 0
                : net.createtraincontrol.announce.TrainBroadcasts.departure(train);
            melodyUntil = opened ? now + melody : LONG_AGO;
            doors = opened ? melody + DOOR_CLOSE_TICKS : 0;
        }
        checked = now;
        if (!released && now - started >= doors) {
            released = true;
            sound(train, 1);
        }
        if (now - started < doors + DEPARTURE_TICKS) {
            state.demandUntil = now - 1;
            return true;
        }
        return false;
    }

    /** Ticks until a standing train leaves once its departure sequence has begun, or -1 before it has begun. */
    public static int sequenceLeft(Train train) {
        var state = TrainTraction.managed(train) ? TrainTraction.state(train) : null;
        if (state == null || !state.release.holding()) {
            return -1;
        }
        var release = state.release;
        return (int) Math.max(0, release.started + release.doors + DEPARTURE_TICKS - TrainTraction.currentTick());
    }

    /** Ticks the departure sequence of a standing train will take once it begins: the melody, the doors closing and the brake release. */
    public static int sequenceTicks(Train train) {
        var state = TrainTraction.managed(train) ? TrainTraction.state(train) : null;
        if (state == null || state.assembly == null || !state.assembly.valid()) {
            return 0;
        }
        boolean opened = DispatchPlans.atTechnicalStop(train) ? state.release.byKey > 0
            : TrainTraction.currentTick() - state.release.standing(train) >= DOOR_OPEN_TICKS;
        int melody = net.createtraincontrol.train.dispatch.LineDispatch.forced(train) ? 0
            : net.createtraincontrol.announce.TrainBroadcasts.departureTicks(train);
        return (opened ? melody + DOOR_CLOSE_TICKS : 0) + DEPARTURE_TICKS;
    }

    /** A departure forced from the operation panel: a melody that is playing ends now and the doors close. */
    public static void hurry(Train train) {
        var state = TrainTraction.managed(train) ? TrainTraction.state(train) : null;
        if (state == null) {
            return;
        }
        var release = state.release;
        long now = TrainTraction.currentTick();
        if (release.holding() && now < release.melodyUntil) {
            release.doors = (int) Math.min(release.doors, now - release.started + DOOR_CLOSE_TICKS);
        }
        release.melodyUntil = Math.min(release.melodyUntil, now);
    }

    public boolean holding() {
        long now = TrainTraction.currentTick();
        return now - checked <= 1 && now - started < doors + DEPARTURE_TICKS;
    }

    public static void manual(Train train, int previous, int next) {
        var state = TrainTraction.state(train);
        if (state != null && (previous < 0 && next == 0 || previous == MasconNotch.EMERGENCY && next == -8)) {
            state.release.sound(train, Math.min(8, -previous) / 8d);
        }
    }

    private void sound(Train train, double pressure) {
        long now = TrainTraction.currentTick();
        if (lastSound == now) {
            return;
        }
        lastSound = now;
        releases++;
        var state = TrainTraction.state(train);
        String chosen = state == null || state.assembly == null ? "" : state.assembly.releaseSound();
        var event = net.createtraincontrol.train.sound.BrakeReleaseSounds.event(chosen);
        float volume = net.createtraincontrol.train.sound.BrakeReleaseSounds.volume(chosen, pressure);
        float pitch = net.createtraincontrol.train.sound.BrakeReleaseSounds.pitch(chosen, pressure);
        for (var car : train.carriages) {
            car.forEachPresentEntity(entity -> entity.level().playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                event, SoundSource.NEUTRAL, volume, pitch));
        }
    }

    public int releases() {
        return releases;
    }
}
