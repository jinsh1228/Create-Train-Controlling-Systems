package net.createtraincontrol.train;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.UUID;

import com.simibubi.create.content.contraptions.actors.trainControls.ControlsBlock;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.infrastructure.config.AllConfigs;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

/** Transient driver leases; no control input survives a server restart. */
public final class TrainMascon {
    // Create Threaded Trains reads these from its train thread while packets change them on the server thread.
    private static final Map<UUID, Session> SESSIONS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<UUID, TascChoice> TASC = new java.util.concurrent.ConcurrentHashMap<>();
    private record TascChoice(WeakReference<CarriageContraptionEntity> entity, WeakReference<ServerPlayer> player) { }

    public static void tasc(ServerPlayer player, CarriageContraptionEntity entity, BlockPos controls, boolean enabled) {
        if (!authorized(player, entity, controls)) {
            return;
        }
        Train train = entity.getCarriage().train;
        if (enabled) {
            TASC.remove(train.id);
        } else {
            TASC.put(train.id, new TascChoice(new WeakReference<>(entity), new WeakReference<>(player)));
            if (train.runtime.paused && train.navigation.destination != null) {
                train.navigation.cancelNavigation();
            }
        }
    }

    /** The door key of the driver at these controls. It needs no session, so it works before the handle is taken. */
    public static void doors(ServerPlayer player, CarriageContraptionEntity entity, BlockPos controls) {
        if (!authorized(player, entity, controls)) {
            return;
        }
        Train train = entity.getCarriage().train;
        var state = TrainTraction.state(train);
        if (state == null) {
            return;
        }
        boolean standing = Math.abs(train.speed) <= 1e-4 && !automatic(train) && train.navigation.destination == null;
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("mascon.create_train_controlling_systems."
            + (!standing ? "door_refused" : state.release.key(train) ? "door_open" : "door_close")), true);
    }

    public static boolean tascEnabled(CarriageContraptionEntity entity) {
        if (entity.getCarriage() == null || !TrainTraction.managed(entity.getCarriage().train)) {
            return true;
        }
        var choice = TASC.get(entity.getCarriage().train.id);
        var player = choice == null ? null : choice.player.get();
        return choice == null || choice.entity.get() != entity || player == null
            || !entity.getControllingPlayer().filter(player.getUUID()::equals).isPresent();
    }
    public static final int TIMEOUT = 30;
    /** The brake cylinders and the drive follow the handle by this much per tick: a second from N to B8 or P5. */
    public static final double RESPONSE = 1d / 20;
    /** km/h/s of the auto-driving service rate; the effort is the demand over this, so B8 is 1.25 and EB 1.125. */
    public static final double SERVICE_KMH_S = 4.0;

    public static final class Session {
        private final WeakReference<CarriageContraptionEntity> entity;
        private final WeakReference<ServerPlayer> player;
        private final BlockPos controls;
        private final int cabSign;
        private int notch;
        /** What the train actually applies: 0..1 of the power, or minus the brake in units of the full service rate. */
        private volatile double effort;
        private int reverser;
        private boolean failsafe;
        /** The driver has cut the ATS unit out. It lapses with the session, so a train nobody drives is guarded again. */
        private volatile boolean cutOut;
        private long received;
        private long acknowledged = Long.MIN_VALUE;
        private long sequence;

        private Session(CarriageContraptionEntity entity, ServerPlayer player, BlockPos controls, int cabSign, int reverser) {
            this.entity = new WeakReference<>(entity);
            this.player = new WeakReference<>(player);
            this.controls = controls.immutable();
            this.cabSign = cabSign;
            this.reverser = reverser;
            received = TrainTraction.currentTick();
        }

        public int notch() {
            return notch;
        }

        public boolean failsafe() {
            return failsafe;
        }
    }

    private TrainMascon() { }

    public static boolean authorized(Player player, CarriageContraptionEntity entity, BlockPos controls) {
        if (!player.isAlive() || player.isSpectator() || entity.isRemoved()
            || player.level() != entity.level() || entity.getCarriage() == null || entity.getContraption() == null
            || !TrainTraction.managed(entity.getCarriage().train)
            || !entity.getControllingPlayer().filter(player.getUUID()::equals).isPresent()
            || !entity.canInteractWithBlock(player, controls, 8)) {
            return false;
        }
        var block = entity.getContraption().getBlocks().get(controls);
        return block != null && block.state().getBlock() instanceof ControlsBlock && !entity.getCarriage().train.derailed;
    }

    public static void receive(ServerPlayer player, MasconInputPacket packet) {
        if (!MasconNotch.valid(packet.notch()) || Math.abs(packet.reverser()) != 1 || packet.sequence() <= 0
            || !(player.serverLevel().getEntity(packet.entity()) instanceof CarriageContraptionEntity entity)
            || !authorized(player, entity, packet.controls())) {
            return;
        }
        Train train = entity.getCarriage().train;
        boolean emergency = !packet.release() && packet.notch() == MasconNotch.EMERGENCY;
        if (!emergency && (automatic(train) || train.navigation.destination != null)) {
            if (!packet.release()) {
                PacketDistributor.sendToPlayer(player, assistance(train, packet));
            }
            return;
        }
        Session session = SESSIONS.get(train.id);
        if (packet.release()) {
            if (session != null && session.player.get() == player && packet.sequence() > session.sequence) {
                session.sequence = packet.sequence();
                session.failsafe = true;
                if (session.notch != MasconNotch.EMERGENCY) {
                    session.notch = -8;
                }
                acknowledge(train, session, false);
            }
            return;
        }
        if (session == null || session.entity.get() != entity || session.player.get() != player || !session.controls.equals(packet.controls())) {
            if (session != null) {
                var owner = session.player.get();
                var cab = session.entity.get();
                if (!emergency && (session.notch == MasconNotch.EMERGENCY && Math.abs(train.speed) > 1e-4
                    || owner != null && owner != player && cab != null && !session.failsafe && !owner.hasDisconnected()
                    && TrainTraction.currentTick() - session.received <= TIMEOUT && authorized(owner, cab, session.controls))) {
                    return;
                }
            }
            if (packet.notch() != 0 && !emergency) {
                return;
            }
            int cab = entity.getContraption().getBlocks().get(packet.controls()).state().getValue(ControlsBlock.FACING)
                == entity.getInitialOrientation().getCounterClockWise() ? 1 : -1;
            int reverse = Math.abs(train.speed) > 1e-4 ? (int)Math.signum(train.speed) * cab : packet.reverser();
            session = new Session(entity, player, packet.controls(), cab, reverse);
            SESSIONS.put(train.id, session);
        }
        if (packet.sequence() <= session.sequence) {
            return;
        }
        session.sequence = packet.sequence();
        session.received = TrainTraction.currentTick();
        session.cutOut = packet.cutOut();
        if (emergency) {
            train.navigation.cancelNavigation();
            train.runtime.paused = true;
            session.notch = MasconNotch.EMERGENCY;
            net.createtraincontrol.train.TrainBraking.afterControl(train, train.speed, train.speed);
            session.failsafe = false;
            acknowledge(train, session, true);
            return;
        }
        boolean emergencyRelease = session.notch == MasconNotch.EMERGENCY && packet.notch() == -8;
        if (session.failsafe && packet.notch() != 0 && !emergencyRelease
            || session.notch == MasconNotch.EMERGENCY && !emergencyRelease) {
            acknowledge(train, session, true);
            return;
        }
        if (!emergencyRelease && packet.reverser() != session.reverser && (packet.notch() != 0 || Math.abs(train.speed) > 1e-4)) {
            acknowledge(train, session, true);
            return;
        }
        if (!emergencyRelease) {
            session.reverser = packet.reverser();
        }
        TrainBrakeRelease.manual(train, session.notch, packet.notch());
        var state = TrainTraction.state(train);
        if (packet.notch() > 0 && state != null && state.release.keptOpen()) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("mascon.create_train_controlling_systems.door_interlock"), true);
        }
        session.notch = packet.notch();
        session.failsafe = false;
        acknowledge(train, session, true);
    }

    /**
     * What the cab shows while station assistance drives the train: the live speed, and the notch a driver would hold
     * for what the train is doing. No session exists then, so each input is answered directly; an inactive reply
     * without the fail-safe flag is how the client tells this from a lost handle.
     */
    public static MasconStatePacket assistance(Train train, MasconInputPacket packet) {
        var state = TrainTraction.state(train);
        double rated = state == null ? 0 : state.ratedDiesel + state.ratedElectric;
        int notch = 0;
        if (rated > 0 && state.mechanicalWatts > 0) {
            notch = (int)Math.ceil(5 * Math.min(1, state.mechanicalWatts / rated));
        } else if (state != null && state.brakes.sounding() || TrainBraking.reducing(train.speed, train.targetSpeed)) {
            // Automatic driving always brakes at the full service rate.
            notch = -8;
        }
        return report(train, notch, packet.reverser(), false, false, packet.sequence());
    }

    private static MasconStatePacket report(Train train, int notch, int reverser, boolean active, boolean failsafe, long sequence) {
        var state = TrainTraction.state(train);
        var protection = state == null ? null : state.protection;
        // Asking for the report is what tells the reading that a cab display is up.
        var view = protection == null ? TrainProtection.View.NONE : protection.watch();
        return new MasconStatePacket(train.id, notch, reverser, active, failsafe, sequence, speedLimit(train, reverser), train.speed,
            protection == null ? TrainProtection.NONE : protection.pattern(),
            protection == null || !protection.guarded() ? 0 : atsCutOut(train) ? 3 : protection.braking() ? 2 : 1,
            protection == null ? TrainProtection.NONE : protection.limit(), view.nextLimit(), (float)view.nextLimitWarning(), view.station(), view.stationDistance(),
            protection == null ? 0 : (float)(TrainBraking.grade(train) * protection.heading() * 1000), view.signal(), view.signalDistance());
    }

    private static boolean automatic(Train train) {
        return train.runtime.getSchedule() != null && !train.runtime.paused;
    }

    public static Session session(Train train) {
        return TrainTraction.enabled() && !TrainTraction.clientSide(train) ? SESSIONS.get(train.id) : null;
    }

    /** The way the driver has set the train to leave: 1 toward its first carriage, 0 without a driver. */
    public static int facing(Train train) {
        Session session = session(train);
        return session == null ? 0 : session.cabSign * session.reverser;
    }

    /** Whether the driver of this train has cut its ATS unit out. */
    public static boolean atsCutOut(Train train) {
        Session session = session(train);
        return session != null && session.cutOut;
    }

    public static double power(Train train) {
        Session session = session(train);
        return session == null ? 1 : Math.max(0, session.effort);
    }

    public static boolean emergency(Train train) {
        var session = session(train);
        return session != null && session.notch == MasconNotch.EMERGENCY;
    }

    public static void prepare(Train train) {
        Session session = session(train);
        if (session == null) {
            return;
        }
        // Without this mod's power the handle does nothing, and Create's own controls drive the train again.
        if (automatic(train) || train.navigation.destination != null || train.derailed || !TrainTraction.managed(train)) {
            SESSIONS.remove(train.id);
            acknowledge(train, session, false);
            return;
        }
        var entity = session.entity.get();
        var player = session.player.get();
        if (TrainTraction.currentTick() - session.received > TIMEOUT || player == null || entity == null
            || player.hasDisconnected() || !authorized(player, entity, session.controls)) {
            session.failsafe = true;
            if (session.notch != MasconNotch.EMERGENCY) {
                session.notch = -8;
            }
        }
        if (session.failsafe && Math.abs(train.speed) < 1e-4 && session.notch != MasconNotch.EMERGENCY) {
            SESSIONS.remove(train.id);
            acknowledge(train, session, false);
        }
    }

    /** Applies the notch; the Train mixin calls this once at the start of every train tick. */
    public static boolean control(Train train) {
        return control(train, true);
    }

    /**
     * Native manual-control calls pass apply=false: they only learn that the handle owns the train.
     * Counting calls per server tick instead would skip or repeat a notch whenever train ticks
     * run outside the server tick events, as they do with Create Threaded Trains.
     */
    public static boolean control(Train train, boolean apply) {
        prepare(train);
        Session session = session(train);
        if (session == null) {
            return false;
        }
        train.manualTick = true;
        double before = train.speed;
        int direction = session.cabSign * session.reverser;
        if (session.notch > 0 && train.speedBeforeStall != null && Math.signum(train.speedBeforeStall) != direction) {
            train.cancelStall();
        }
        double cap = speedLimit(train, session.reverser);
        boolean ats = TrainProtection.braking(train, direction);
        var state = TrainTraction.state(train);
        // Doors the driver's key holds open keep the drive off, as the door interlock of a real train does.
        int notch = session.notch > 0 && state != null && state.release.keptOpen() ? 0 : session.notch;
        train.targetSpeed = notch < 0 || ats ? 0 : notch == 0 ? before : direction * cap;
        if (!apply || train.carriageWaitingForChunks != -1 || train.carriages.stream().anyMatch(car -> car.stalled)) {
            return true;
        }
        double magnitude = Math.abs(before);
        double command = notch > 0 ? MasconNotch.power(notch) : -MasconNotch.brake(notch) / TrainBraking.SERVICE;
        if (ats) {
            // ATS cuts the power at once and calls for the full service brake (B8); the cylinders still take their second.
            command = Math.min(command, -MasconNotch.SERVICE_MAX / SERVICE_KMH_S);
            session.effort = Math.min(session.effort, 0);
        }
        session.effort += Math.clamp(command - session.effort, -RESPONSE, RESPONSE);
        double effort = session.effort;
        boolean driving = effort > 0 && (before == 0 || Math.signum(before) != direction || magnitude < cap);
        // Along the track, positive toward the first carriage: gravity and the drive push, the brake or the running resistance holds.
        double push = TrainBraking.gravity(train);
        double hold;
        if (driving) {
            push += direction * TrainTraction.drive(train, before);
            // The drive table already carries the running resistance.
            hold = TrainBraking.curveDrag(train, before);
        } else {
            hold = effort < 0 ? 0 : TrainBraking.running(train, before);
            if (effort < 0 && state != null && magnitude > 1e-4) {
                // A standing train is held by the spring parking brake whatever the air. The demand is regeneration first, air for the rest, as far as the main reservoir lets the cylinders fill.
                double regen = TrainBraking.regenAvailable(train, state) && !emergency(train)
                    ? TrainAir.regenCapacity(state.ratedElectric * state.assembly.regenShare(), state.assembly.performance().kilograms(), magnitude * 20) : 0;
                double achieved = state.air.blend(-effort * SERVICE_KMH_S, emergency(train), regen, TrainTraction.currentTick());
                hold = TrainBraking.friction(train, achieved / 3.6 / 400, before);
            } else if (effort < 0) {
                hold = TrainBraking.friction(train, -effort * TrainBraking.SERVICE, before);
                if (state != null) {
                    // The cylinders still show and spend the notch's pressure while the parking brake holds.
                    state.air.blend(-effort * SERVICE_KMH_S, emergency(train), 0, TrainTraction.currentTick());
                }
            }
        }
        double next = before == 0 ? Math.abs(push) > hold ? push - Math.copySign(hold, push) : 0 : before + push - Math.copySign(hold, before);
        if (before * next < 0) {
            // Whatever stops the train does not also start it the other way within the tick.
            next = 0;
        }
        if (Math.abs(next) > magnitude) {
            // A descent may speed the train up like the drive does, but not past the limit.
            next = Math.copySign(Math.min(Math.abs(next), Math.max(cap, magnitude)), next);
        }
        if (next != 0) {
            train.leaveStation();
        }
        train.speed = next;
        if (state != null) {
            state.demandUntil = TrainTraction.currentTick() + (driving ? 3 : -1);
        }
        if (effort < 0) {
            TrainTraction.afterControl(train, before, 0);
        }
        if (session.acknowledged == Long.MIN_VALUE || TrainTraction.currentTick() - session.acknowledged >= 2) {
            acknowledge(train, session, true);
        }
        return true;
    }

    private static void acknowledge(Train train, Session session, boolean active) {
        var player = session.player.get();
        if (player != null && !player.hasDisconnected()) {
            PacketDistributor.sendToPlayer(player, report(train, session.notch, session.reverser, active, session.failsafe, session.sequence));
        }
        session.acknowledged = TrainTraction.currentTick();
    }

    public static void remove(UUID train) {
        SESSIONS.remove(train);
        TASC.remove(train);
    }

    private static double speedLimit(Train train, int reverser) {
        double cap = train.maxSpeed() * AllConfigs.server().trains.manualTrainSpeedModifier.getF() * train.throttle;
        if (reverser < 0) {
            cap /= 4;
        }
        return Math.max(0, cap);
    }

    public static void retain(java.util.Set<UUID> trains) {
        SESSIONS.keySet().retainAll(trains);
        TASC.keySet().retainAll(trains);
        TASC.values().removeIf(choice -> {
            var entity = choice.entity.get();
            var player = choice.player.get();
            return entity == null || entity.isRemoved() || player == null || player.hasDisconnected()
                || !entity.getControllingPlayer().filter(player.getUUID()::equals).isPresent();
        });
    }

    public static void clear() {
        SESSIONS.clear();
        TASC.clear();
    }
}
