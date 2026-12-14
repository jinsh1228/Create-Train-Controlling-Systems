package net.createtraincontrol.announce;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.haruyq.createmediasystems.api.Anchor;
import org.haruyq.createmediasystems.api.Boarding;
import org.haruyq.createmediasystems.api.CmsAudio;

import com.google.gson.JsonObject;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.station.GlobalStation;

import net.createtraincontrol.lcd.compat.RailwaysNavigator;
import net.createtraincontrol.registry.CTAnnounce;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Plays the broadcast rules ({@link BroadcastRule}) as trains run: the approach melody and announcement from the
 * platform speakers of the station a train is coming in to, the departure melody and announcement from those of the
 * station it leaves (see {@link #departure}), and in-train announcements to those aboard. It only reads the trains,
 * from the server tick; the one entry point the train tick calls ({@link #departure}) only reads snapshots and queues.
 */
public final class TrainBroadcasts {
    /** Ticks between looks at each train; an approach is accurate to this and the speed it is estimated at. */
    private static final int SAMPLE_TICKS = 4;
    private static final int LABEL_TICKS = 40;
    /** A speaker belongs to the station nearest it, if that is within this many blocks. */
    private static final double STATION_REACH = 64;
    /** The longest a departure melody holds a train (ticks). */
    private static final int MAX_MELODY_TICKS = 20 * 30;
    /** Seconds assumed for a file whose length is unknown. */
    private static final double UNKNOWN_SECONDS = 5;
    private static final String[] NO_LABELS = {"", ""};

    private static final Map<UUID, State> STATES = new HashMap<>();
    /** The line and category of each train, as last looked up (read by the train tick). */
    private static final Map<UUID, String[]> LABELS = new ConcurrentHashMap<>();
    private static volatile Map<String, Float> clipSeconds = Map.of();
    private static final ConcurrentLinkedQueue<Departure> DEPARTURES = new ConcurrentLinkedQueue<>();
    private static final List<Later> LATER = new ArrayList<>();

    private TrainBroadcasts() { }

    private static final class State {
        boolean seen;
        UUID at;
        UUID heading;
        double tripDistance;
        long tripStart;
        long labelled = Long.MIN_VALUE / 2;
        final Set<UUID> fired = new HashSet<>();
    }

    private record Departure(UUID train, UUID station) { }

    private record Later(long due, Runnable run) { }

    public static void started(ServerStartedEvent event) {
        rulesChanged(event.getServer());
    }

    /** Looks up the length of every file the rules use, so the train tick never has to read one. */
    public static void rulesChanged(MinecraftServer server) {
        Map<String, Float> seconds = new HashMap<>();
        for (BroadcastRule rule : BroadcastRules.get(server).rules()) {
            if (!rule.audio().isEmpty() && !seconds.containsKey(rule.audio())) {
                CmsAudio.clip(server, rule.audio()).ifPresent(clip -> seconds.put(clip.id(), clip.seconds()));
            }
        }
        clipSeconds = Map.copyOf(seconds);
    }

    private static double secondsOf(String audio) {
        float seconds = clipSeconds.getOrDefault(audio, 0f);
        return seconds > 0 ? seconds : UNKNOWN_SECONDS;
    }

    /**
     * A train at a station starts to depart (the doors close once it is over): queues the station's departure rules
     * to play, and says how many ticks the departure melody lasts, which the departure waits for with the doors open.
     * May be called from the train tick, whichever thread that runs on.
     */
    public static int departure(Train train) {
        GlobalStation station = train.getCurrentStation();
        if (station == null) {
            return 0;
        }
        String[] labels = LABELS.getOrDefault(train.id, NO_LABELS);
        double melody = 0;
        boolean any = false;
        for (BroadcastRule rule : BroadcastRules.snapshot()) {
            if (rule.kind().departure() && !rule.audio().isEmpty() && rule.forStation(station.name) && rule.forTrain(labels[0], labels[1])) {
                any = true;
                if (rule.kind().melody()) {
                    melody = Math.max(melody, secondsOf(rule.audio()));
                }
            }
        }
        if (any) {
            DEPARTURES.add(new Departure(train.id, station.id));
        }
        return Math.min(MAX_MELODY_TICKS, (int) Math.ceil(melody * 20));
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        LATER.removeIf(later -> {
            if (now >= later.due()) {
                later.run().run();
                return true;
            }
            return false;
        });
        Departure departure;
        while ((departure = DEPARTURES.poll()) != null) {
            Train train = Create.RAILWAYS.trains.get(departure.train());
            if (train != null && train.getCurrentStation() != null && train.getCurrentStation().id.equals(departure.station())) {
                play(server, now, train, train.getCurrentStation(), BroadcastRules.snapshot().stream()
                    .filter(rule -> rule.kind().departure()).toList());
            }
        }
        if (now % SAMPLE_TICKS != 0) {
            return;
        }
        List<Train> trains = List.copyOf(Create.RAILWAYS.trains.values());
        for (Train train : trains) {
            try {
                sample(server, now, train);
            } catch (RuntimeException e) {
                com.mojang.logging.LogUtils.getLogger().warn("Could not look at train {} for broadcasts", train.id, e);
            }
        }
        if (now % 400 == 0) {
            Set<UUID> ids = new HashSet<>();
            trains.forEach(train -> ids.add(train.id));
            STATES.keySet().retainAll(ids);
            LABELS.keySet().retainAll(ids);
        }
    }

    private static void sample(MinecraftServer server, long now, Train train) {
        State state = STATES.computeIfAbsent(train.id, id -> new State());
        if (now - state.labelled >= LABEL_TICKS) {
            state.labelled = now;
            LABELS.put(train.id, labels(train));
        }
        String[] labels = LABELS.getOrDefault(train.id, NO_LABELS);
        GlobalStation here = train.getCurrentStation();
        GlobalStation destination = train.navigation.destination;
        double distance = train.navigation.distanceToDestination;
        UUID atId = here == null ? null : here.id;
        UUID headId = here == null && destination != null ? destination.id : null;
        boolean arrived = state.seen && atId != null && !atId.equals(state.at);
        boolean departed = state.seen && atId == null && (state.at != null || headId != null && state.heading != null && !headId.equals(state.heading));
        boolean started = headId != null && state.heading == null && state.at == null;
        if (!state.seen || departed || started) {
            state.tripStart = now;
            state.tripDistance = distance;
            state.fired.clear();
        }
        boolean seen = state.seen;
        state.seen = true;
        state.at = atId;
        state.heading = headId;
        if (!seen || train.derailed || train.carriages.isEmpty()) {
            return;
        }
        double speed = Math.abs(train.speed);
        BroadcastRule.Trip trip = new BroadcastRule.Trip(headId != null, arrived, (now - state.tripStart) / 20.0,
            headId == null || state.tripDistance <= 1e-6 ? 1 : Mth.clamp(1 - distance / state.tripDistance, 0, 1),
            headId == null || speed < 0.01 ? Double.POSITIVE_INFINITY : distance / speed / 20);
        List<BroadcastRule> due = new ArrayList<>();
        for (BroadcastRule rule : BroadcastRules.snapshot()) {
            if (rule.audio().isEmpty() || state.fired.contains(rule.id()) || !rule.forTrain(labels[0], labels[1])) {
                continue;
            }
            if (rule.kind() == BroadcastRule.Kind.INTERIOR) {
                GlobalStation target = rule.trigger() == BroadcastRule.Trigger.ARRIVAL ? here : headId == null ? null : destination;
                if (target != null && rule.forStation(target.name) && rule.trigger().ready(rule.value(), trip)) {
                    due.add(rule);
                }
            } else if (rule.kind().approach() && headId != null && destination != null && rule.forStation(destination.name)
                && trip.secondsToArrival() <= rule.value()) {
                due.add(rule);
            }
        }
        if (due.isEmpty()) {
            return;
        }
        due.forEach(rule -> state.fired.add(rule.id()));
        List<BroadcastRule> interior = due.stream().filter(rule -> rule.kind() == BroadcastRule.Kind.INTERIOR).toList();
        interior.forEach(rule -> playInterior(train, rule));
        List<BroadcastRule> approach = due.stream().filter(rule -> rule.kind().approach()).toList();
        if (!approach.isEmpty()) {
            play(server, now, train, destination, approach);
        }
    }

    /** The line and category of {@code train}, as Create Railways Navigator names them; empty where it doesn't. */
    private static String[] labels(Train train) {
        JsonObject json = RailwaysNavigator.train(train.id);
        return new String[] {name(json, "line"), name(json, "service")};
    }

    private static String name(JsonObject json, String member) {
        return json.get(member) instanceof JsonObject object && object.get("name") != null && object.get("name").isJsonPrimitive()
            ? object.get("name").getAsString() : "";
    }

    /**
     * Plays {@code rules} (melodies, announcements) from the platform speakers of {@code station}: the melodies
     * now, the announcements when the longest melody ends.
     */
    private static void play(MinecraftServer server, long now, Train train, GlobalStation station, List<BroadcastRule> rules) {
        String[] labels = LABELS.getOrDefault(train.id, NO_LABELS);
        List<BroadcastRule> matching = rules.stream().filter(rule -> rule.kind().platform && !rule.audio().isEmpty()
            && rule.forStation(station.name) && rule.forTrain(labels[0], labels[1])).toList();
        double melody = 0;
        for (BroadcastRule rule : matching) {
            if (rule.kind().melody()) {
                playPlatform(server, station, rule);
                melody = Math.max(melody, secondsOf(rule.audio()));
            }
        }
        long wait = melody > 0 ? (long) Math.ceil((melody + 0.5) * 20) : 0;
        for (BroadcastRule rule : matching) {
            if (!rule.kind().melody()) {
                if (wait == 0) {
                    playPlatform(server, station, rule);
                } else {
                    LATER.add(new Later(now + wait, () -> playPlatform(server, station, rule)));
                }
            }
        }
    }

    private static void playPlatform(MinecraftServer server, GlobalStation station, BroadcastRule rule) {
        if (station.getBlockEntityDimension() == null || station.getBlockEntityPos() == null) {
            return;
        }
        ServerLevel level = server.getLevel(station.getBlockEntityDimension());
        if (level == null) {
            return;
        }
        for (BlockPos speaker : List.copyOf(PlatformSpeakerBlock.loaded(level))) {
            if (!level.isLoaded(speaker) || !(level.getBlockState(speaker).getBlock() instanceof PlatformSpeakerBlock)
                || !serves(station, level, speaker)) {
                continue;
            }
            CmsAudio.playAt(level, Speakers.mouth(speaker, level.getBlockState(speaker).getValue(Speakers.FACING)),
                "ctcs/" + rule.id() + "/" + speaker.asLong(), rule.audio(), rule.gain(), rule.range());
        }
    }

    /** Whether {@code station} is the station nearest {@code speaker}, within {@link #STATION_REACH}. */
    private static boolean serves(GlobalStation station, ServerLevel level, BlockPos speaker) {
        GlobalStation nearest = null;
        double best = STATION_REACH * STATION_REACH;
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            for (GlobalStation candidate : graph.getPoints(EdgePointType.STATION)) {
                if (candidate.getBlockEntityPos() == null || !level.dimension().equals(candidate.getBlockEntityDimension())) {
                    continue;
                }
                double distance = candidate.getBlockEntityPos().distSqr(speaker);
                if (distance <= best) {
                    best = distance;
                    nearest = candidate;
                }
            }
        }
        return nearest != null && nearest.id.equals(station.id);
    }

    /** Plays {@code rule} to those aboard {@code train}, from the train speakers of the carriage each is on. */
    private static void playInterior(Train train, BroadcastRule rule) {
        List<Anchor.Carriage> carriages = new ArrayList<>();
        Set<ServerPlayer> passengers = new LinkedHashSet<>();
        float volume = 1;
        for (var carriage : train.carriages) {
            CarriageContraptionEntity entity = carriage.anyAvailableEntity();
            if (entity == null || entity.getContraption() == null || !(entity.level() instanceof ServerLevel level)) {
                continue;
            }
            List<Vec3> mouths = new ArrayList<>();
            for (var block : entity.getContraption().getBlocks().entrySet()) {
                var info = block.getValue();
                if (info.state().is(CTAnnounce.TRAIN_SPEAKER.get())) {
                    mouths.add(Speakers.mouth(block.getKey(), info.state().getValue(Speakers.FACING)));
                } else if (info.state().is(CTAnnounce.TRAIN_DISC_READER.get()) && info.nbt() != null) {
                    volume = Math.min(volume, TrainDiscReaderBlock.volume(info.nbt()));
                }
            }
            carriages.add(new Anchor.Carriage(entity.getId(), mouths));
            for (ServerPlayer player : level.players()) {
                if (Boarding.aboard(entity, player)) {
                    passengers.add(player);
                }
            }
        }
        CmsAudio.play(passengers, "ctcs/train/" + train.id + "/" + rule.id(), rule.audio(), rule.gain() * volume, rule.range(),
            new Anchor.Carriages(carriages));
    }
}
