package net.createtraincontrol.announce;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Arrays;
import java.util.HashSet;
import java.util.concurrent.CompletableFuture;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

import net.createtraincontrol.announce.audio.Anchor;
import net.createtraincontrol.announce.audio.Boarding;
import net.createtraincontrol.announce.audio.AudioClip;
import net.createtraincontrol.announce.audio.ServerAudio;
import net.createtraincontrol.announce.audio.Tts;
import net.createtraincontrol.announce.audio.TtsFailure;
import java.util.Optional;

import com.google.gson.JsonObject;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.decoration.slidingDoor.DoorControl;

import de.mrjulsen.crn.data.settings.GlobalSettings;
import net.createtraincontrol.train.dispatch.DispatchPlans;
import net.createtraincontrol.lcd.compat.RailwaysNavigator;
import net.createtraincontrol.train.TrainTraction;
import net.createtraincontrol.registry.CTAnnounce;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Plays the broadcasts ({@link BroadcastRule}) as trains run: the approach and arrival broadcasts from the platform
 * speakers of the station a train is coming in to or stops at, the departure broadcast from those of the station it
 * leaves (see {@link #departure}), and in-train announcements to those aboard. Each broadcast is a script of
 * parts ({@link Script}) played as one gapless sequence. It only reads the trains, from the server tick; the one entry
 * point the train tick calls ({@link #departure}) only reads snapshots and queues.
 */
public final class TrainBroadcasts {
    /** Ticks between looks at each train; an approach is accurate to this and the speed it is estimated at. */
    private static final int SAMPLE_TICKS = 4;
    private static final int LABEL_TICKS = 40;
    /** Ticks between the times a train's scripts are made ready (text to speech is asked for, the departure's length found). */
    private static final int PREPARE_TICKS = 40;
    /** Ticks between looks at which speakers belong to which station. */
    private static final int SPEAKER_TICKS = 100;
    /** The longest an approach waits for its text to speech before it plays without the lines not yet made. */
    private static final int SPEECH_WAIT_TICKS = 200;
    /** Ticks between looks along a train's way for the stations and train detectors ahead. */
    private static final int WAY_TICKS = 8;
    /** The most stops {@code {stops}} lists. */
    static final int MAX_STOPS = 20;
    /** How long a passing broadcast (its melody) plays on after the train has gone by the station: 10 s. */
    static final int PASSED_TICKS = 200;
    /** How far ahead of the front a station can be and still be the one the train is just leaving. */
    private static final double LEAVING_BLOCKS = 4;
    /** A speaker belongs to the station nearest it, if that is within this many blocks. */
    private static final double STATION_REACH = 64;
    /** The longest a departure broadcast holds a train (ticks). */
    private static final int MAX_HOLD_TICKS = (int) (Script.MAX_SECONDS * 20);
    private static final String[] NO_LABELS = {"", "", "", ""};

    private static final Map<UUID, State> STATES = new HashMap<>();
    /** The line, category and destination of each train, as last looked up (read by the train tick). */
    private static final Map<UUID, String[]> LABELS = new ConcurrentHashMap<>();
    /** How long each docked train's departure broadcast lasts, as last worked out. */
    private static final Map<UUID, Hold> HOLD = new ConcurrentHashMap<>();
    /** The tick (of {@link TrainTraction#currentTick}) at which each train's arrival broadcast ends. */
    private static final Map<UUID, Long> ARRIVAL_END = new ConcurrentHashMap<>();
    /** The arrival broadcasts playing for a train and where: cut with its departure broadcast when a late train leaves early. */
    private static final Map<UUID, Arrival> ARRIVING = new ConcurrentHashMap<>();

    private record Arrival(UUID station, List<BroadcastRule> rules) { }
    private static volatile Map<String, Float> clipSeconds = Map.of();
    private static volatile Map<String, String> dictionary = Map.of();
    private static final ConcurrentLinkedQueue<Departure> DEPARTURES = new ConcurrentLinkedQueue<>();
    /** Departure broadcasts waiting to start or playing, by train. Server thread only. */
    private static final Map<UUID, Departing> DEPARTING = new HashMap<>();
    /** A late train's departure melody plays at least this long before it is cut. */
    static final int MIN_MELODY_TICKS = 100;
    private static final Map<UUID, List<BlockPos>> SPEAKERS = new HashMap<>();
    /** Navigator's station and platform names, read with {@link #SPEAKERS}. */
    private static Map<String, StationNames.Name> NAMES = Map.of();
    /** The side the doors opened at each station the last time it was loaded. */
    private static final Map<UUID, String> DOORS = new ConcurrentHashMap<>();
    /** When each idle broadcast last played (or its interval restarted) at each station: rule id / station id. */
    private static final Map<String, Long> IDLE_PLAYED = new HashMap<>();
    /** An idle broadcast keeps quiet while a train is due at the station within this many seconds. */
    private static final int IDLE_QUIET_SECONDS = 60;
    private static final int PREPARE_IDLE_TICKS = 200;
    private static long speakersBuilt = Long.MIN_VALUE / 2;
    /** {@link PlatformSpeakerBlock#loads} when the speakers were last looked at. */
    private static int speakerLoads;
    /** The soonest the speakers are looked at again after one loads (a chunk coming into view may load many). */
    private static final int SPEAKER_LOAD_TICKS = 10;
    /** Ticks between looks for platform speakers that came into a loaded chunk after a train's approach broadcast started. */
    private static final int LATE_TICKS = 10;

    private TrainBroadcasts() { }

    private static final class State {
        boolean seen;
        UUID at;
        UUID heading;
        double tripDistance;
        long tripStart;
        long labelled = Long.MIN_VALUE / 2;
        long prepared = Long.MIN_VALUE / 2;
        GlobalStation passengerStop;
        final Set<UUID> fired = new HashSet<>();
        /** The stations ahead on the way to the stop, in order, with null for each train detector; looked over every so often. */
        List<GlobalStation> way = List.of();
        long wayLooked = Long.MIN_VALUE / 2;
        /** "rule/station" of the approach and passing broadcasts played on this trip. */
        final Set<String> announced = new HashSet<>();
        /** When each station's broadcasts were first due on this trip: they wait a little for their text to speech. */
        final Map<UUID, Long> due = new HashMap<>();
        /** The stations whose approach or passing broadcast this train started, until it stops or passes (the melody loops till then). */
        final Map<UUID, GlobalStation> sounding = new HashMap<>();
        /** When the train went by each sounding station it passed: its broadcast plays on for {@link #PASSED_TICKS}. */
        final Map<UUID, Long> passed = new HashMap<>();
        /** Whether a train detector or a station passed lay ahead on this trip: then it gets its before-arrival announcement. */
        boolean between;
        /** The station the train last stopped at: right behind its front as it leaves, so it is not a station passed. */
        UUID lastStop;
        /** The approach and passing broadcasts sounding for each station, and the speakers that have them. */
        final Map<UUID, Late> late = new HashMap<>();
        long lateLooked = Long.MIN_VALUE / 2;
    }

    private record Hold(UUID station, int ticks, int tail) { }

    /**
     * An approach or passing broadcast started for a station, so that a platform speaker whose chunk loads later (the
     * station was out of range when it started: a player riding in brings it in) still joins in before the train is in.
     */
    private record Late(GlobalStation station, String[] said, List<Played> rules, Set<Long> heard) { }

    /** A broadcast and the server tick it began, so a speaker joining late starts it that far in. */
    private record Played(BroadcastRule rule, long tick) { }

    /** A departure broadcast to play for {@code train}; {@code cut} ticks after it was asked for it stops (-1: plays out). */
    private record Departure(UUID train, UUID station, int cut) { }

    /** The departure broadcast of a train at a station: it starts at {@code start} and is cut at {@code cut}, or as the train leaves. */
    private static final class Departing {
        final UUID station;
        final String[] labels;
        final List<BroadcastRule> rules;
        /** The arrival broadcasts still playing at the station, cut with this one. */
        List<BroadcastRule> arrivals = List.of();
        final long start;
        final long cut;
        boolean playing;
        /** Cut for being late: the melody stopped and the lines after it are playing. */
        boolean tailing;

        Departing(UUID station, String[] labels, List<BroadcastRule> rules, long start, long cut) {
            this.station = station;
            this.labels = labels;
            this.rules = rules;
            this.start = start;
            this.cut = cut;
        }
    }


    /** A platform speaker's place and the name of its platform. */
    private record Mouth(ServerLevel level, BlockPos pos, String label, Map<BroadcastRule.Kind, java.util.UUID> assigned) { }

    public static void started(ServerStartedEvent event) {
        Tts.started(event.getServer());
        rulesChanged(event.getServer());
    }

    /** How often the made sentences no broadcast uses are looked for: every 5 minutes. */
    private static final int SWEEP_TICKS = 6000;
    private static final Set<UUID> PREVIEWING = ConcurrentHashMap.newKeySet();

    /**
     * Deletes the text to speech files no broadcast uses any more (see {@link Tts#sweep}): a sentence is wanted while a
     * text of a rule can still make it, and a word while it names a station, platform or train the world has.
     */
    static void sweepSpeech(MinecraftServer server) {
        List<java.util.regex.Pattern> texts = new ArrayList<>();
        Set<String> keep = new HashSet<>();
        for (BroadcastRule rule : BroadcastRules.snapshot()) {
            for (Part part : rule.parts()) {
                keep.add(part.audio());
                if (part.type() == Part.Type.TEXT && !part.text().isEmpty()) {
                    texts.add(template(part.text()));
                }
            }
        }
        BroadcastRules.wordSnapshot().forEach(word -> keep.add(word.audio()));
        Set<String> words = new HashSet<>(List.of("右側", "左側", "両側"));
        StationNames.stations().forEach(station -> {
            words.add(Tts.clean(station.name));
            words.add(Tts.clean(plain(server, station.name)));
        });
        LABELS.values().forEach(labels -> Arrays.stream(labels).forEach(label -> {
            words.add(Tts.clean(label));
            words.add(Tts.clean(plain(server, label)));
        }));
        for (String speaker : speakerList(server)) {
            Arrays.stream(speaker.split("\t")).forEach(cell -> words.add(Tts.clean(cell)));
        }
        Tts.sweep(server, text -> words.contains(text) || text.length() >= Tts.MAX_CHARS
            || texts.stream().anyMatch(pattern -> pattern.matcher(text).matches()), keep);
    }

    /** What the sentences of {@code text} look like once spoken: its variables match anything. */
    static java.util.regex.Pattern template(String text) {
        String clean = text.replaceAll("\\p{Cntrl}", " ").strip();
        StringBuilder regex = new StringBuilder();
        for (String piece : clean.split("\\{[^{}]*}", -1)) {
            if (!regex.isEmpty()) {
                regex.append("[\\s\\S]*");
            }
            regex.append(java.util.regex.Pattern.quote(piece));
        }
        return java.util.regex.Pattern.compile("\\s*" + regex + "\\s*");
    }

    /**
     * Plays {@code rule} to {@code player} alone, without a train: the platform and station of a speaker that plays it
     * (else samples), and the line, category and destination of a train of the world (else samples). Sentences not made
     * yet are made first; until then the player is told it is being made.
     */
    static void preview(ServerPlayer player, BroadcastRule rule) {
        MinecraftServer server = player.server;
        if (!PREVIEWING.add(player.getUUID())) {
            player.displayClientMessage(Component.translatable("create_train_controlling_systems.broadcast.preview.busy"), true);
            return;
        }
        Var.Values values = previewValues(server, rule);
        List<CompletableFuture<Optional<AudioClip>>> making = new ArrayList<>();
        List<String> asked = new ArrayList<>();
        Script.resolve(rule.parts(), values, dictionary, TrainBroadcasts::secondsOf, text -> {
            Optional<AudioClip> clip = Tts.cached(server, text);
            if (clip.isEmpty()) {
                asked.add(text);
                if (Tts.enabled()) {
                    making.add(Tts.synthesize(server, text));
                }
            }
            return clip;
        });
        if (!making.isEmpty()) {
            player.displayClientMessage(Component.translatable("create_train_controlling_systems.broadcast.preview.making", making.size()), true);
        }
        CompletableFuture.allOf(making.toArray(CompletableFuture[]::new)).whenComplete((done, error) -> server.execute(() -> {
            PREVIEWING.remove(player.getUUID());
            if (player.isRemoved()) {
                return;
            }
            Script.Resolved script = Script.resolve(rule.parts(), values, dictionary, TrainBroadcasts::secondsOf,
                text -> Tts.cached(server, text));
            List<ServerPlayer> self = List.of(player);
            ServerAudio.stop(self, BroadcastRules.PREVIEW_KEY);
            // what could not be spoken, and why: the setting that is missing, or the engine's answer
            List<String> unspoken = asked.stream().filter(text -> Tts.cached(server, text).isEmpty()).toList();
            if (!unspoken.isEmpty()) {
                TtsFailure why = Tts.disabled().or(() -> unspoken.stream().map(Tts::failure).flatMap(Optional::stream).findFirst())
                    .orElse(new TtsFailure("unknown", ""));
                player.sendSystemMessage(Component.translatable("create_train_controlling_systems.broadcast.preview.failed",
                    unspoken.size(), why.message()).withStyle(net.minecraft.ChatFormatting.RED));
            }
            if (script.isEmpty()) {
                player.displayClientMessage(Component.translatable("create_train_controlling_systems.broadcast.preview.empty"), true);
                return;
            }
            ServerAudio.playSequence(self, BroadcastRules.PREVIEW_KEY, script.parts(), rule.volume() / 100f, 16, new Anchor.Listener());
            player.displayClientMessage(Component.translatable("create_train_controlling_systems.broadcast.preview.playing",
                values.station(), values.platform(), values.category(), values.destination()), true);
        }));
    }

    private static Var.Values previewValues(MinecraftServer server, BroadcastRule rule) {
        String stationName = "";
        String platform = "";
        for (String speaker : speakerList(server)) {
            String[] cells = speaker.split("\t");
            if (cells.length >= 2 && !cells[0].isEmpty()) {
                stationName = cells[0];
                platform = cells[1];
                break;
            }
        }
        GlobalStation station = null;
        for (GlobalStation candidate : StationNames.stations()) {
            if (station == null || candidate.name.equals(stationName)) {
                station = candidate;
            }
            if (candidate.name.equals(stationName)) {
                break;
            }
        }
        String[] labels = LABELS.values().stream().filter(l -> !l[2].isEmpty()).findFirst()
            .orElseGet(() -> Create.RAILWAYS.trains.values().stream().map(TrainBroadcasts::labels).filter(l -> !l[2].isEmpty())
                .findFirst().orElse(NO_LABELS));
        String name = stationName.isEmpty() && station != null ? station.name : stationName;
        String doors = doors(server, station);
        String destination = or(plain(server, labels[2]), or(plain(server, name), "東京"));
        String here = or(plain(server, name), "東京");
        // the stops of the sample train where it calls here, else made-up ones
        Var.Values real = values(server, labels, station, platform);
        boolean stops = !real.nextStop().isEmpty();
        return new Var.Values(or(platform, "1番線"), or(labels[1], "普通"), destination,
            or(labels[0], "本線"), here, or(doors, "左側"), stops ? real.nextStop() : "新橋", stops ? real.stops() : "新橋、品川",
            Map.of(Var.DESTINATION, destination, Var.STATION, here));
    }

    private static String or(String value, String sample) {
        return value == null || value.isEmpty() ? sample : value;
    }

    /** Looks up the length of every file the rules and the dictionary use, so the train tick never has to read one. */
    public static void rulesChanged(MinecraftServer server) {
        BroadcastRules.get(server);
        if (server.getTickCount() > SWEEP_TICKS) {
            sweepSpeech(server); // not at start: the trains, whose words are wanted, are not known yet
        }
        Map<String, Float> seconds = new HashMap<>();
        List<String> ids = new ArrayList<>();
        for (BroadcastRule rule : BroadcastRules.snapshot()) {
            rule.parts().forEach(part -> ids.add(part.audio()));
        }
        BroadcastRules.wordSnapshot().forEach(word -> ids.add(word.audio()));
        for (String id : ids) {
            if (!id.isEmpty() && !seconds.containsKey(id)) {
                ServerAudio.clip(server, id).ifPresent(clip -> seconds.put(clip.id(), clip.seconds()));
            }
        }
        clipSeconds = Map.copyOf(seconds);
        dictionary = Map.copyOf(Script.index(BroadcastRules.wordSnapshot()));
    }

    private static Float secondsOf(String audio) {
        return clipSeconds.getOrDefault(audio, 0f);
    }

    /** Text to speech for the scripts: the file if it is made; if not, it is being asked for and is left out this time. */
    private static Script.Speech speech(MinecraftServer server) {
        return text -> {
            Optional<AudioClip> clip = Tts.cached(server, text);
            if (clip.isEmpty() && Tts.enabled()) {
                Tts.synthesize(server, text);
            }
            return clip;
        };
    }

    private static Script.Resolved resolve(MinecraftServer server, BroadcastRule rule, Var.Values values) {
        return Script.resolve(rule.parts(), values, dictionary, TrainBroadcasts::secondsOf, speech(server));
    }

    private static Var.Values values(MinecraftServer server, String[] labels, GlobalStation station, String platform) {
        return values(server, labels, station, platform, false);
    }

    /**
     * In the train ({@code interior}) {@code {station}} is the stop it is heading for, and so is {@code {next_stop}}: the
     * passengers' next stop, not the one after it; {@code {stops}} then counts from it.
     */
    private static Var.Values values(MinecraftServer server, String[] labels, GlobalStation station, String platform, boolean interior) {
        String destination = plain(server, labels[2]);
        String here = station == null ? "" : plain(server, station.name);
        List<String> stops = labels.length < 4 ? List.of() : Arrays.stream(labels[3].split("\n")).filter(s -> !s.isBlank())
            .map(s -> plain(server, s)).toList();
        List<String> after = onward(stopsAfter(stops, here, destination), here, interior);
        return new Var.Values(platform, labels[1], destination, labels[0],
            here, doors(server, station), after.isEmpty() ? "" : after.getFirst(), between(after, destination),
            Map.of(Var.DESTINATION, destination, Var.STATION, here));
    }

    /** The stops from {@code here} on for an in-train announcement (the train has yet to stop there), else after it. */
    static List<String> onward(List<String> after, String here, boolean interior) {
        if (!interior || here.isEmpty()) {
            return after;
        }
        List<String> out = new ArrayList<>(after.size() + 1);
        out.add(here);
        out.addAll(after);
        return out;
    }

    /** {@code {stops}}: the stops before the destination, "A、B、C"; empty when the next stop is the destination. */
    static String between(List<String> after, String destination) {
        List<String> on = !after.isEmpty() && after.getLast().equals(destination) ? after.subList(0, after.size() - 1) : after;
        return String.join("、", on);
    }

    private static final java.util.regex.Pattern PLATFORM_SUFFIX =
        java.util.regex.Pattern.compile("[\\s　]*[(（]?[0-9０-９]+[ 　]*(番線|番のりば|番乗り場|番ホーム|番)[)）]?$");

    /**
     * The plain name of a station as the train LCD shows it, for {@code {station}} and {@code {destination}}: the kanji
     * spelling set on the station, else Navigator's station group, else the Create name without a trailing platform
     * such as "1番線".
     */
    static String plain(MinecraftServer server, String raw) {
        if (raw == null || raw.isBlank()) {
            return raw == null ? "" : raw;
        }
        String kanji = net.createtraincontrol.lcd.train.StationNames.get(server).of(raw).kanji();
        if (!kanji.isEmpty()) {
            return kanji;
        }
        var group = names(server).get(raw);
        String name = group == null || group.station().isEmpty() ? raw : group.station();
        kanji = net.createtraincontrol.lcd.train.StationNames.get(server).of(name).kanji();
        return !kanji.isEmpty() ? kanji : withoutPlatform(name);
    }


    static String withoutPlatform(String name) {
        String plain = PLATFORM_SUFFIX.matcher(name).replaceFirst("").strip();
        return plain.isEmpty() ? name : plain;
    }

    /**
     * The side the doors open at {@code station} for those aboard: from the station's door setting (Create's door control)
     * and the way trains stop there, which is against the station's assembly direction. Read while the station is loaded and
     * remembered for when it is not; empty when unknown or the doors stay shut.
     */
    static String doors(MinecraftServer server, GlobalStation station) {
        if (station == null) {
            return "";
        }
        ServerLevel level = station.getBlockEntityDimension() == null ? null : server.getLevel(station.getBlockEntityDimension());
        BlockPos pos = station.getBlockEntityPos();
        if (level != null && pos != null && level.isLoaded(pos) && level.getBlockEntity(pos) instanceof StationBlockEntity entity
            && entity.doorControls != null) {
            Direction assembly = entity.getAssemblyDirection();
            String side = doorSide(assembly == null ? null : assembly.getOpposite(), entity.doorControls.mode);
            DOORS.put(station.id, side);
            return side;
        }
        return DOORS.getOrDefault(station.id, "");
    }

    /** 右側, 左側 or 両側 for a train going {@code travel} with the doors {@code mode} opens; empty for none or unknown. */
    static String doorSide(Direction travel, DoorControl mode) {
        if (mode == null || mode == DoorControl.NONE) {
            return "";
        }
        if (mode == DoorControl.ALL) {
            return "両側";
        }
        if (travel == null || travel.getAxis().isVertical()) {
            return "";
        }
        Direction left = travel.getCounterClockWise();
        return mode.matches(left) ? "左側" : mode.matches(left.getOpposite()) ? "右側" : "";
    }

    /**
     * Idle broadcasts: each plays at the platform speakers of its stations every {@code value} seconds while no train is
     * at the station or due there within {@link #IDLE_QUIET_SECONDS} (or the longest approach broadcast's lead). The
     * interval starts again whenever a train comes, so they never talk over a train's broadcasts.
     */
    private static void idle(MinecraftServer server, long now, List<Train> trains) {
        List<BroadcastRule> rules = BroadcastRules.snapshot().stream()
            .filter(rule -> rule.kind() == BroadcastRule.Kind.IDLE && !rule.parts().isEmpty()).toList();
        if (rules.isEmpty()) {
            IDLE_PLAYED.clear();
            return;
        }
        double quiet = IDLE_QUIET_SECONDS;
        Set<UUID> busy = new HashSet<>();
        for (Train train : trains) {
            if (train.getCurrentStation() != null) {
                busy.add(train.getCurrentStation().id);
            }
            State state = STATES.get(train.id);
            if (state != null) {
                busy.addAll(state.sounding.keySet());
            }
            GlobalStation destination = train.navigation.destination;
            double speed = Math.abs(train.speed);
            if (destination != null && speed > 0.01 && train.navigation.distanceToDestination / speed / 20 <= quiet) {
                busy.add(destination.id);
            }
        }
        // Once a station: its platforms (station blocks) share the speakers set to the station as a whole.
        Map<String, List<GlobalStation>> byStation = new java.util.LinkedHashMap<>();
        Map<String, StationNames.Name> navigator = names(server);
        for (GlobalStation station : StationNames.stations()) {
            byStation.computeIfAbsent(StationNames.of(station, navigator).station(), name -> new ArrayList<>()).add(station);
        }
        byStation.forEach((name, platforms) -> {
            List<Mouth> mouths = platforms.stream().flatMap(station -> mouths(server, station).stream())
                .collect(java.util.stream.Collectors.toMap(Mouth::pos, mouth -> mouth, (a, b) -> a, java.util.LinkedHashMap::new)).values().stream().toList();
            GlobalStation station = platforms.getFirst();
            boolean taken = platforms.stream().anyMatch(platform -> busy.contains(platform.id));
            for (BroadcastRule rule : rules) {
                String key = rule.id() + "/" + name;
                Long last = IDLE_PLAYED.get(key);
                if (last == null || taken || now < last) {
                    IDLE_PLAYED.put(key, now);
                } else if (now - last >= rule.value() * 20L) {
                    IDLE_PLAYED.put(key, now);
                    playOrMeasure(server, mouths, station, NO_LABELS, rule, true);
                } else if (now - last >= rule.value() * 20L - PREPARE_IDLE_TICKS && now - last < rule.value() * 20L - PREPARE_IDLE_TICKS + SAMPLE_TICKS) {
                    // asks for the text to speech a little before, so it is ready when the broadcast plays
                    playOrMeasure(server, mouths, station, NO_LABELS, rule, false);
                }
            }
        });
    }

    private static boolean matches(BroadcastRule rule, String[] labels, GlobalStation station) {
        return !rule.parts().isEmpty() && rule.forStation(station.name);
    }

    /**
     * A train at a station starts to depart (the doors close once it is over): queues the station's departure
     * broadcasts to play, and says how many ticks they last (after the arrival broadcast, if it is still going), which
     * the departure waits for with the doors open. May be called from the train tick, whichever thread that runs on.
     */
    public static int departure(Train train) {
        int[] full = fullDeparture(train);
        if (full == null) {
            return 0;
        }
        int held = held(full[0], full[1], net.createtraincontrol.train.dispatch.LineDispatch.lateTicks(train));
        // a late train's melody is cut where its lines after the melody start, so they still play out
        DEPARTURES.add(new Departure(train.id, train.getCurrentStation().id, held < full[0] ? held - full[1] : -1));
        return held;
    }

    /** How many ticks {@link #departure} would hold a standing train now, without queueing anything; for the departure forecast. */
    public static int departureTicks(Train train) {
        int[] full = fullDeparture(train);
        return full == null ? 0 : held(full[0], full[1], net.createtraincontrol.train.dispatch.LineDispatch.lateTicks(train));
    }

    /**
     * The full departure broadcast of the station a train stands at, in ticks, and how much of its end is the lines
     * after the melody (never cut), or null when it has none.
     */
    private static int[] fullDeparture(Train train) {
        GlobalStation station = train.getCurrentStation();
        if (station == null) {
            return null;
        }
        String[] labels = LABELS.getOrDefault(train.id, NO_LABELS);
        long wait = Math.max(0, ARRIVAL_END.getOrDefault(train.id, 0L) - TrainTraction.currentTick());
        if (wait == 0 && BroadcastRules.snapshot().stream().noneMatch(rule -> rule.kind().departure() && matches(rule, labels, station))) {
            return null;
        }
        Hold hold = HOLD.get(train.id);
        boolean here = hold != null && hold.station().equals(station.id);
        int full = (int) Math.min(MAX_HOLD_TICKS, wait + (here ? hold.ticks() : 0));
        return new int[] {full, Math.min(full, here ? hold.tail() : 0)};
    }

    /** How long a departure of {@code full} ticks, the last {@code tail} of them never cut, waits when {@code late} ticks behind. */
    static int held(int full, int tail, long late) {
        return shortened(full - tail, late) + tail;
    }

    /** How long a departure that takes {@code full} ticks waits when {@code late} ticks behind: the delay comes off, down to {@link #MIN_MELODY_TICKS}. */
    static int shortened(int full, long late) {
        return late <= 0 ? full : (int) Math.max(Math.min(full, MIN_MELODY_TICKS), full - late);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        if (now % SWEEP_TICKS == 0) {
            sweepSpeech(server);
        }
        Departure departure;
        while ((departure = DEPARTURES.poll()) != null) {
            Train train = Create.RAILWAYS.trains.get(departure.train());
            if (train != null && train.getCurrentStation() != null && train.getCurrentStation().id.equals(departure.station())) {
                GlobalStation station = train.getCurrentStation();
                String[] labels = departureLabels(train, LABELS.getOrDefault(train.id, NO_LABELS), station);
                long wait = Math.max(0, ARRIVAL_END.getOrDefault(train.id, 0L) - TrainTraction.currentTick());
                List<BroadcastRule> rules = BroadcastRules.snapshot().stream()
                    .filter(rule -> rule.kind().departure() && matches(rule, labels, station)).toList();
                stopDeparture(server, train.id);
                Departing departing = new Departing(station.id, labels, rules, now + wait,
                    departure.cut() < 0 ? Long.MAX_VALUE : now + departure.cut());
                Arrival arrival = ARRIVING.remove(train.id);
                if (arrival != null && arrival.station().equals(station.id) && wait > 0) {
                    departing.arrivals = arrival.rules();
                }
                DEPARTING.put(train.id, departing);
            }
        }
        if (!DEPARTING.isEmpty()) {
            tickDepartures(server, now);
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
        try {
            idle(server, now, trains);
        } catch (RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().warn("Could not play the idle broadcasts", e);
        }
        if (now % 400 == 0) {
            Set<UUID> ids = new HashSet<>();
            trains.forEach(train -> ids.add(train.id));
            STATES.entrySet().removeIf(entry -> {
                if (ids.contains(entry.getKey())) {
                    return false;
                }
                stopApproach(server, entry.getKey(), entry.getValue());
                return true;
            });
            LABELS.keySet().retainAll(ids);
            HOLD.keySet().retainAll(ids);
            ARRIVAL_END.keySet().retainAll(ids);
            ARRIVING.keySet().retainAll(ids);
        }
    }

    private static void sample(MinecraftServer server, long now, Train train) {
        State state = STATES.computeIfAbsent(train.id, id -> new State());
        GlobalStation here = train.getCurrentStation();
        GlobalStation destination = train.navigation.destination;
        double distance = train.navigation.distanceToDestination;
        UUID atId = here == null ? null : here.id;
        UUID headId = here == null && destination != null ? destination.id : null;
        boolean arrived = state.seen && atId != null && !atId.equals(state.at);
        boolean departed = state.seen && atId == null && (state.at != null || headId != null && state.heading != null && !headId.equals(state.heading));
        boolean started = headId != null && state.heading == null && state.at == null;
        // Operational stops start a new physical leg, but keep the same in-train announcement.
        if (arrived && state.passengerStop != null && atId.equals(state.passengerStop.id)) {
            state.passengerStop = null;
            state.fired.clear();
        }
        if (now - state.labelled >= LABEL_TICKS || !java.util.Objects.equals(headId, state.heading) || arrived) {
            state.labelled = now;
            LABELS.put(train.id, labels(train));
            if (headId != null) {
                GlobalStation passenger = passengerStop(train, destination);
                if (passenger == null || state.passengerStop == null || !passenger.id.equals(state.passengerStop.id)) {
                    state.fired.clear();
                }
                state.passengerStop = passenger;
            }
        }
        String[] labels = LABELS.getOrDefault(train.id, NO_LABELS);
        if (!state.seen || departed || started || arrived) {
            // a new trip, or the stop reached: the last approach's melody ends (a station just passed plays on for its 10 s)
            List.copyOf(state.sounding.values()).stream().filter(station -> !state.passed.containsKey(station.id))
                .forEach(station -> stopAt(server, train.id, state, station));
        }
        if (!state.seen || departed || started) {
            state.tripStart = now;
            state.tripDistance = distance;
            state.announced.clear();
            state.due.clear();
            state.wayLooked = Long.MIN_VALUE / 2;
            state.between = false;
        }
        boolean seen = state.seen;
        state.seen = true;
        state.at = atId;
        if (atId != null) {
            state.lastStop = atId;
        }
        state.heading = headId;
        if (!seen || train.derailed || train.carriages.isEmpty()) {
            return;
        }
        if (arrived || now - state.prepared >= PREPARE_TICKS) {
            state.prepared = now;
            prepare(server, train, labels, here, headId == null ? null : destination, state.passengerStop);
        }
        if (arrived) {
            // at the end of its run a train gets the terminal arrival broadcast, where the station has one
            boolean terminal = terminal(server, train, labels, here);
            List<BroadcastRule> arrivals = BroadcastRules.snapshot().stream()
                .filter(rule -> rule.kind() == BroadcastRule.Kind.TERMINAL_ARRIVAL && matches(rule, labels, here)).toList();
            if (!terminal || arrivals.isEmpty()) {
                arrivals = BroadcastRules.snapshot().stream()
                    .filter(rule -> rule.kind() == BroadcastRule.Kind.ARRIVAL && matches(rule, labels, here)).toList();
            }
            double longest = 0;
            for (BroadcastRule rule : arrivals) {
                longest = Math.max(longest, playPlatform(server, here, terminal ? terminusLabels(server, labels, here) : labels, rule));
            }
            if (longest > 0) {
                ARRIVAL_END.put(train.id, TrainTraction.currentTick() + (long) Math.ceil(longest * 20));
                ARRIVING.put(train.id, new Arrival(here.id, arrivals));
            }
        }
        GlobalStation stop = headId == null ? null : destination;
        onTheWay(server, now, train, state, labels, stop);
        GlobalStation passenger = state.passengerStop;
        if (stop == null || passenger == null) {
            return;
        }
        // in the train: on leaving, and before the stop once the last detector or station passed on the way is behind.
        // A detector the train really went over counts too: the look ahead is only every WAY_TICKS, and on a single
        // track Create may only route the train through a passing loop once its signals clear
        // (the trip starts up to SAMPLE_TICKS after the train left, and the detectors passed before it stopped are older)
        state.between |= state.way.size() > 1 || TrainSignals.lastPassed(train.id) >= state.tripStart - SAMPLE_TICKS;
        boolean arriving = stop.id.equals(passenger.id) && state.between && state.way.size() == 1;
        long since = state.due.computeIfAbsent(INTERIOR_DUE, id -> now);
        for (BroadcastRule rule : BroadcastRules.snapshot()) {
            boolean due = rule.kind() == BroadcastRule.Kind.INTERIOR
                || rule.kind() == BroadcastRule.Kind.INTERIOR_ARRIVING && arriving;
            if (due && !rule.parts().isEmpty() && !state.fired.contains(rule.id())
                && (now - since >= SPEECH_WAIT_TICKS || rule.kind() == BroadcastRule.Kind.INTERIOR_ARRIVING
                    || interiorSpeechReady(server, rule, labels, passenger))) {
                state.fired.add(rule.id());
                playInterior(server, train, labels, passenger, rule);
            }
        }
    }

    /** The key of {@link State#due} for the trip's in-train announcement on leaving. */
    private static final UUID INTERIOR_DUE = new UUID(0, 0);

    /** Whether every line {@code rule} speaks in a train heading for {@code stop} is already made (or text to speech is off). */
    private static boolean interiorSpeechReady(MinecraftServer server, BroadcastRule rule, String[] labels, GlobalStation stop) {
        boolean[] missing = {false};
        Script.Speech base = speech(server);
        Script.resolve(rule.parts(), interiorValues(server, labels, stop), dictionary, TrainBroadcasts::secondsOf, text -> {
            var clip = base.speak(text);
            missing[0] |= clip.isEmpty() && Tts.enabled();
            return clip;
        });
        return !missing[0];
    }

    /**
     * The variables of an in-train announcement: the train's line, category and destination, and its next stop with
     * the platform a platform speaker there names (empty if none does).
     */
    private static Var.Values interiorValues(MinecraftServer server, String[] labels, GlobalStation stop) {
        String platform = mouths(server, stop).stream().map(Mouth::label).filter(label -> !label.isEmpty()).findFirst().orElse("");
        return values(server, labels, stop, platform, true);
    }

    /** Whether every line {@code rule} speaks at {@code station}'s speakers is already made (or text to speech is off). */
    private static boolean speechReady(MinecraftServer server, BroadcastRule rule, String[] labels, GlobalStation station) {
        boolean[] missing = {false};
        Script.Speech base = speech(server);
        Script.Speech watch = text -> {
            var clip = base.speak(text);
            missing[0] |= clip.isEmpty() && Tts.enabled();
            return clip;
        };
        mouths(server, station).stream().map(Mouth::label).distinct().forEach(label ->
            Script.resolve(rule.parts(), values(server, labels, station, label), dictionary, TrainBroadcasts::secondsOf, watch));
        return !missing[0];
    }

    /** Stops the broadcasts the platform speaker at {@code pos} is playing that, set as {@code assigned}, it no longer says. */
    static void hush(MinecraftServer server, BlockPos pos, Map<BroadcastRule.Kind, UUID> assigned) {
        var players = server.getPlayerList().getPlayers();
        for (BroadcastRule rule : BroadcastRules.snapshot()) {
            if (!rule.kind().platform || PlatformSpeakerBlock.Entity.says(assigned, rule)) {
                continue;
            }
            ServerAudio.stop(players, "ctcs/" + rule.id() + "/" + pos.asLong());
            if (rule.kind().onTheWay()) {
                STATES.keySet().forEach(train -> ServerAudio.stop(players, approachKey(train, rule) + "/" + pos.asLong()));
            }
        }
    }

    private static String approachKey(UUID train, BroadcastRule rule) {
        return "ctcs/approach/" + train + "/" + rule.id();
    }

    /**
     * Whether the boards say "leaving soon" for {@code train} standing at a station: while its departure broadcast (the
     * melody and what follows) plays, where the station has one, else all the time it stands there.
     */
    public static boolean leavingSoon(Train train) {
        GlobalStation station = train == null ? null : train.getCurrentStation();
        if (station == null) {
            return false;
        }
        if (BroadcastRules.snapshot().stream().noneMatch(rule -> rule.kind().departure() && matches(rule, NO_LABELS, station))) {
            return true;
        }
        Departing departing = DEPARTING.get(train.id);
        return departing != null && departing.playing && departing.station.equals(station.id);
    }

    /**
     * The stop {@code train} is on the last stretch to, as its approach broadcast starts: it has left or passed the
     * station before, and passed the last train detector on the way that counts for it (null: not on it, or not known).
     */
    public static GlobalStation lastStretch(UUID train) {
        State state = STATES.get(train);
        return state != null && state.at == null && state.way.size() == 1 ? state.way.getFirst() : null;
    }

    /** Stops the approach and passing broadcasts (and their looping melody) that {@code train} started. */
    private static void stopApproach(MinecraftServer server, UUID train, State state) {
        List.copyOf(state.sounding.values()).forEach(station -> stopAt(server, train, state, station));
    }

    /** Plays the broadcasts of {@code late} on the station's speakers that have loaded since they started. */
    private static void joinLate(MinecraftServer server, UUID train, Late late) {
        for (Mouth mouth : mouths(server, late.station())) {
            if (late.heard().add(mouth.pos().asLong())) {
                for (Played played : late.rules()) {
                    int millis = (int) Math.min(Integer.MAX_VALUE, (server.getTickCount() - played.tick()) * 50L);
                    playOrMeasure(server, List.of(mouth), late.station(), late.said(), played.rule(), true,
                        approachKey(train, played.rule()), millis);
                }
            }
        }
    }

    private static void stopAt(MinecraftServer server, UUID train, State state, GlobalStation station) {
        state.late.remove(station.id);
        state.sounding.remove(station.id);
        state.passed.remove(station.id);
        var players = server.getPlayerList().getPlayers();
        for (Mouth mouth : mouths(server, station)) {
            for (BroadcastRule rule : BroadcastRules.snapshot()) {
                if (rule.kind().onTheWay()) {
                    ServerAudio.stop(players, approachKey(train, rule) + "/" + mouth.pos().asLong());
                }
            }
        }
    }

    /**
     * The approach and passing broadcasts: each station ahead is announced once it is the next station on the way (the
     * train has left or passed the one before) and no train detector is still ahead of it; the stop gets the approach
     * broadcasts, a station passed on the way the passing ones. A passed station's broadcast plays on for 10 s
     * after the train has gone by it.
     */
    private static void onTheWay(MinecraftServer server, long now, Train train, State state, String[] labels, GlobalStation stop) {
        if (stop != null && now - state.wayLooked >= WAY_TICKS) {
            state.wayLooked = now;
            state.way = way(server, train, stop, state.lastStop);
        }
        // speakers that loaded after the broadcast started (a player riding in brings the station in) join in
        if (!state.late.isEmpty() && now - state.lateLooked >= LATE_TICKS) {
            state.lateLooked = now;
            for (Late late : List.copyOf(state.late.values())) {
                if (!state.passed.containsKey(late.station().id)) {
                    joinLate(server, train.id, late);
                }
            }
        }
        for (GlobalStation passed : List.copyOf(state.sounding.values())) {
            if (stop != null && !passed.id.equals(stop.id) && !state.way.contains(passed)) {
                state.passed.putIfAbsent(passed.id, now);
            }
            if (passedLongEnough(state.passed.get(passed.id), now)) {
                stopAt(server, train.id, state, passed);
            }
        }
        if (stop == null) {
            state.way = List.of();
            return;
        }
        GlobalStation next = null;
        for (GlobalStation point : state.way) {
            if (point == null) {
                return; // a train detector comes first: the next station is announced once it is passed
            }
            next = point;
            break;
        }
        if (next == null) {
            return;
        }
        GlobalStation station = next;
        BroadcastRule.Kind kind = !next.id.equals(stop.id) ? BroadcastRule.Kind.PASSING
            // a train ending its run here gets the terminal approach broadcast, where the station has one
            : terminal(server, train, labels, station) && BroadcastRules.snapshot().stream()
                .anyMatch(rule -> rule.kind() == BroadcastRule.Kind.TERMINAL_APPROACH && !rule.parts().isEmpty())
            ? BroadcastRule.Kind.TERMINAL_APPROACH : BroadcastRule.Kind.APPROACH;
        List<BroadcastRule> rules = BroadcastRules.snapshot().stream().filter(rule -> rule.kind() == kind && !rule.parts().isEmpty()
            && !state.announced.contains(rule.id() + "/" + station.id)).toList();
        if (rules.isEmpty()) {
            return;
        }
        long since = state.due.computeIfAbsent(station.id, id -> now);
        String[] said = kind == BroadcastRule.Kind.TERMINAL_APPROACH ? terminusLabels(server, labels, station) : labels;
        for (BroadcastRule rule : rules) {
            // the next stop is only known as the train leaves, so its spoken lines get up to 10 s to be made
            if (now - since >= SPEECH_WAIT_TICKS || speechReady(server, rule, said, station)) {
                state.announced.add(rule.id() + "/" + station.id);
                state.sounding.put(station.id, station);
                List<Mouth> mouths = mouths(server, station);
                playOrMeasure(server, mouths, station, said, rule, true, approachKey(train.id, rule));
                Late late = state.late.computeIfAbsent(station.id, id -> new Late(station, said, new ArrayList<>(), new HashSet<>()));
                if (late.rules().isEmpty()) {
                    mouths.forEach(mouth -> late.heard().add(mouth.pos().asLong()));
                } else {
                    // a second rule for the same station: the speakers loaded since get every rule below
                    joinLate(server, train.id, late);
                }
                late.rules().add(new Played(rule, server.getTickCount()));
            }
        }
    }

    /** Whether a station the train went by at {@code passedAt} (null: not yet) has had its 10 s of passing melody. */
    static boolean passedLongEnough(Long passedAt, long now) {
        return passedAt != null && now - passedAt >= PASSED_TICKS;
    }

    /**
     * The stations (null for each train detector) on the train's way to {@code stop}, in order, ending with the stop: the
     * way Create's navigation will take, from the front of the train (the back when it is to reverse).
     */
    static List<GlobalStation> way(MinecraftServer server, Train train, GlobalStation stop, UUID left) {
        List<GlobalStation> out = new ArrayList<>();
        var navigation = train.navigation;
        try {
            if (train.graph != null && !train.carriages.isEmpty()) {
                boolean back = navigation.destinationBehindTrain;
                var from = back ? train.carriages.getLast().getTrailingPoint() : train.carriages.getFirst().getLeadingPoint();
                if (from.edge != null) {
                    var scout = new com.simibubi.create.content.trains.entity.TravellingPoint(from.node1, from.node2, from.edge, from.position, from.upsideDown);
                    TrainSignals signals = TrainSignals.get(server);
                    scout.travel(train.graph, navigation.distanceToDestination * (back ? -1 : 1), navigation.controlSignalScout(), (distance, point) -> {
                        if (point.getFirst() instanceof com.simibubi.create.content.trains.observer.TrackObserver observer
                            && signals.detects(observer, point.getSecond().getSecond())) {
                            out.add(null);
                        } else if (point.getFirst() instanceof GlobalStation station && !station.id.equals(stop.id) && !out.contains(station)
                            && !(station.id.equals(left) && Math.abs(distance) < LEAVING_BLOCKS)) {
                            out.add(station);
                        }
                        return false;
                    }, scout.ignoreTurns());
                }
            }
        } catch (RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().debug("Could not look ahead of train {}", train.id, e);
        }
        out.add(stop);
        return out;
    }

    /**
     * Gets the scripts of the train's next broadcasts ready: asks for the text to speech they need (so it is made by the
     * time they play), and works out how long the departure broadcast at the station it is at lasts.
     */
    private static void prepare(MinecraftServer server, Train train, String[] labels, GlobalStation here, GlobalStation heading, GlobalStation passenger) {
        if (BroadcastRules.snapshot().isEmpty()) {
            return;
        }
        if (here != null) {
            double longest = 0;
            double tail = 0;
            String[] leaving = departureLabels(train, labels, here);
            for (BroadcastRule rule : BroadcastRules.snapshot()) {
                if (rule.kind().departure() && matches(rule, leaving, here)) {
                    longest = Math.max(longest, playOrMeasure(server, here, leaving, rule, false));
                    BroadcastRule rest = rule.afterMelody();
                    if (!rest.parts().isEmpty()) {
                        tail = Math.max(tail, playOrMeasure(server, here, leaving, rest, false));
                    }
                }
            }
            HOLD.put(train.id, new Hold(here.id, (int) Math.min(MAX_HOLD_TICKS, Math.ceil(longest * 20)),
                (int) Math.min(MAX_HOLD_TICKS, Math.ceil(tail * 20))));
        }
        GlobalStation next = heading != null ? heading : here;
        if (next != null) {
            for (BroadcastRule rule : BroadcastRules.snapshot()) {
                GlobalStation target = rule.kind().platform ? next : passenger;
                if (target != null && !rule.kind().departure() && rule.kind() != BroadcastRule.Kind.IDLE && matches(rule, labels, target)) {
                    if (rule.kind().platform) {
                        playOrMeasure(server, next, labels, rule, false);
                    } else {
                        resolve(server, rule, interiorValues(server, labels, target));
                    }
                }
            }
        }
    }

    /**
     * Whether {@code here} ends the train's run: Navigator's board says its call there is a terminus, or its
     * destination is this station.
     */
    private static boolean terminal(MinecraftServer server, Train train, String[] labels, GlobalStation here) {
        var call = net.createtraincontrol.lcd.train.StationBoards.call(train, here.name);
        return call != null && call.terminus() || !labels[2].isEmpty() && plain(server, labels[2]).equals(plain(server, here.name));
    }

    /**
     * The labels a train ending its run at {@code here} arrives with: its destination is this station. By the time it
     * stops Navigator may already show its next run's destination (where it came from), which is not what it arrived as.
     */
    static String[] terminusLabels(MinecraftServer server, String[] labels, GlobalStation here) {
        String[] out = labels.clone();
        String name = StationNames.of(here, names(server)).station();
        out[2] = name.isEmpty() ? here.name : name;
        return out;
    }

    /**
     * The labels a train leaving {@code here} is announced with: at the end of its run it turns back, so its destination
     * is that of its next departure from here (as the station board shows it), not this station.
     */
    private static String[] departureLabels(Train train, String[] labels, GlobalStation here) {
        MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || labels[2].isEmpty() || !plain(server, labels[2]).equals(plain(server, here.name))) {
            return labels;
        }
        var call = net.createtraincontrol.lcd.train.StationBoards.call(train, here.name);
        if (call == null || call.departingDestination().isEmpty()
            || plain(server, call.departingDestination()).equals(plain(server, here.name))) {
            return labels;
        }
        return new String[] {labels[0], labels[1], call.departingDestination(), labels[3]};
    }

    /** The line, category and destination of {@code train}, as Create Railways Navigator names them; empty where it doesn't. */
    private static String[] labels(Train train) {
        JsonObject json = RailwaysNavigator.train(train.id);
        return new String[] {name(json, "line"), name(json, "service"), name(json, "destination"), scheduleStops(train)};
    }

    /**
     * The stations of {@code train}'s schedule from its current entry on, one schedule round at most, newline-separated:
     * where {@code {next_stop}} and {@code {stops}} are read from. Technical stops and wildcard filters are left out.
     */
    private static String scheduleStops(Train train) {
        var runtime = train.runtime;
        var schedule = runtime.getSchedule();
        if (schedule == null || runtime.completed) {
            return "";
        }
        List<String> out = new ArrayList<>();
        int size = schedule.entries.size();
        for (int offset = 0; offset < size; offset++) {
            int index = runtime.currentEntry + offset;
            if (index >= size && !schedule.cyclic) {
                break;
            }
            index %= size;
            if (schedule.entries.get(index).instruction instanceof DestinationInstruction destination
                && !destination.getFilter().contains("*")
                && passengerCall(train, index, destination.getFilter())) {
                out.add(destination.getFilter());
            }
        }
        return String.join("\n", out);
    }

    private static boolean passengerCall(Train train, int index, String name) {
        return !DispatchPlans.technicalStop(train, index)
            && !(net.createtraincontrol.compat.Mods.NAVIGATOR && GlobalSettings.getInstance().isStationBlacklisted(name));
    }

    private static GlobalStation passengerStop(Train train, GlobalStation heading) {
        int current = train.runtime.currentEntry;
        if (passengerCall(train, current, heading.name)) {
            return heading;
        }
        var schedule = train.runtime.getSchedule();
        if (schedule == null || train.runtime.completed || train.graph == null) {
            return null;
        }
        int next = nextPassengerIndex(current, schedule.entries.size(), schedule.cyclic,
            i -> schedule.entries.get(i).instruction instanceof DestinationInstruction stop && passengerCall(train, i, stop.getFilter()));
        if (next < 0) {
            return null;
        }
        UUID id = DispatchPlans.stopAt(train, next);
        if (id != null) {
            return train.graph.getPoint(EdgePointType.STATION, id);
        }
        String name = ((DestinationInstruction) schedule.entries.get(next).instruction).getFilter();
        // Wait for Create to resolve a wildcard before announcing the platform.
        if (name.contains("*")) {
            return null;
        }
        return train.graph.getPoints(EdgePointType.STATION).stream().filter(station -> name.equals(station.name))
            .findFirst().orElse(null);
    }

    static int nextPassengerIndex(int current, int size, boolean cyclic, java.util.function.IntPredicate passenger) {
        for (int offset = 1; offset < size; offset++) {
            int index = current + offset;
            if (index >= size && !cyclic) {
                break;
            }
            if (passenger.test(index % size)) {
                return index % size;
            }
        }
        return -1;
    }

    /**
     * The stops after {@code here} in {@code stops} (plain names, from the train's current entry), up to and with
     * {@code destination} (to the end when unknown, at most {@link #MAX_STOPS}). Empty when {@code here} is not among them.
     */
    static List<String> stopsAfter(List<String> stops, String here, String destination) {
        int at = stops.indexOf(here);
        List<String> out = new ArrayList<>();
        if (at < 0 || here.equals(destination)) {
            return out;
        }
        for (String stop : stops.subList(at + 1, stops.size())) {
            if (stop.equals(here) || out.size() >= MAX_STOPS) {
                break; // round the loop back here
            }
            if (out.isEmpty() || !out.getLast().equals(stop)) {
                out.add(stop);
            }
            if (stop.equals(destination)) {
                break;
            }
        }
        return out;
    }

    private static String name(JsonObject json, String member) {
        if (json.get(member) instanceof JsonObject object) {
            for (String key : new String[] {"name", "label"}) {
                if (object.get(key) != null && object.get(key).isJsonPrimitive() && !object.get(key).getAsString().isEmpty()) {
                    return object.get(key).getAsString();
                }
            }
        }
        return "";
    }

    /**
     * Starts the departure broadcasts that are due, and cuts the ones whose train is late (at their cut tick) or leaves
     * before they end: driven off by hand, or let go by its schedule.
     */
    private static void tickDepartures(MinecraftServer server, long now) {
        DEPARTING.entrySet().removeIf(entry -> {
            Departing departing = entry.getValue();
            Train train = Create.RAILWAYS.trains.get(entry.getKey());
            GlobalStation station = train == null ? null : train.getCurrentStation();
            boolean left = station == null || !station.id.equals(departing.station) || Math.abs(train.speed) > 1e-4;
            if (left) {
                if (departing.playing) {
                    stop(server, departing);
                }
                return true;
            }
            if (now >= departing.cut && !departing.tailing) {
                // late: the arrival broadcast and the melody stop, the lines after the melody play out
                departing.tailing = true;
                departing.playing = true;
                stop(server, departing);
                departing.rules.stream().map(BroadcastRule::afterMelody).filter(rest -> !rest.parts().isEmpty())
                    .forEach(rest -> playPlatform(server, station, departing.labels, rest));
            }
            if (!departing.playing && now >= departing.start) {
                departing.playing = true;
                departing.rules.forEach(rule -> playPlatform(server, station, departing.labels, rule));
            }
            // ponytail: forgotten once past the longest hold; a melody longer than that is not cut when the train leaves.
            return now - departing.start > MAX_HOLD_TICKS + 200;
        });
    }

    private static void stopDeparture(MinecraftServer server, UUID train) {
        Departing old = DEPARTING.remove(train);
        if (old != null && old.playing) {
            stop(server, old);
        }
    }

    /** Stops the clips of {@code departing} at the platform speakers of its station. */
    private static void stop(MinecraftServer server, Departing departing) {
        GlobalStation station = Create.RAILWAYS.trackNetworks.values().stream()
            .map(graph -> graph.getPoint(EdgePointType.STATION, departing.station))
            .filter(java.util.Objects::nonNull).findFirst().orElse(null);
        if (station == null) {
            return;
        }
        var players = server.getPlayerList().getPlayers();
        for (Mouth mouth : mouths(server, station)) {
            departing.rules.forEach(rule -> ServerAudio.stop(players, "ctcs/" + rule.id() + "/" + mouth.pos().asLong()));
            departing.arrivals.forEach(rule -> ServerAudio.stop(players, "ctcs/" + rule.id() + "/" + mouth.pos().asLong()));
        }
    }

    /** Plays {@code rule} from the platform speakers of {@code station}; returns how long the longest script lasts (seconds). */
    private static double playPlatform(MinecraftServer server, GlobalStation station, String[] labels, BroadcastRule rule) {
        return playOrMeasure(server, station, labels, rule, true);
    }

    private static double playOrMeasure(MinecraftServer server, GlobalStation station, String[] labels, BroadcastRule rule, boolean play) {
        return playOrMeasure(server, mouths(server, station), station, labels, rule, play);
    }

    private static double playOrMeasure(MinecraftServer server, List<Mouth> mouths, GlobalStation station, String[] labels, BroadcastRule rule,
                                        boolean play) {
        return playOrMeasure(server, mouths, station, labels, rule, play, "ctcs/" + rule.id());
    }

    /** Plays {@code rule} as the clips {@code key}/speaker; an approach's closing melody loops until it is stopped. */
    private static double playOrMeasure(MinecraftServer server, List<Mouth> mouths, GlobalStation station, String[] labels, BroadcastRule rule,
                                        boolean play, String key) {
        return playOrMeasure(server, mouths, station, labels, rule, play, key, 0);
    }

    /** {@link #playOrMeasure} starting {@code startMillis} in (a speaker joining a broadcast already under way). */
    private static double playOrMeasure(MinecraftServer server, List<Mouth> mouths, GlobalStation station, String[] labels, BroadcastRule rule,
                                        boolean play, String key, int startMillis) {
        double longest = 0;
        Map<String, Script.Resolved> byLabel = new HashMap<>();
        for (Mouth mouth : mouths) {
            if (!PlatformSpeakerBlock.Entity.says(mouth.assigned(), rule)) {
                continue;
            }
            Script.Resolved script = byLabel.computeIfAbsent(mouth.label(), label -> resolve(server, rule, values(server, labels, station, label)));
            if (script.isEmpty()) {
                continue;
            }
            longest = Math.max(longest, script.seconds());
            if (play) {
                ServerAudio.playSequenceAt(mouth.level(), Speakers.mouth(mouth.pos(), mouth.level().getBlockState(mouth.pos()).getValue(Speakers.FACING)),
                    key + "/" + mouth.pos().asLong(), rule.loopingMelody(script.parts()), rule.gain(), rule.range(), startMillis);
            }
        }
        return longest;
    }

    /**
     * The loaded platform speakers that belong to {@code station} (one platform): those set to its station and platform
     * or to all its platforms, and those set to no station that are nearest it. Each says its platform: the station
     * block's Navigator platform, else the one it is set to or named.
     */
    private static List<Mouth> mouths(MinecraftServer server, GlobalStation station) {
        refreshSpeakers(server);
        List<Mouth> out = new ArrayList<>();
        if (station.getBlockEntityDimension() == null) {
            return out;
        }
        ServerLevel level = server.getLevel(station.getBlockEntityDimension());
        if (level == null) {
            return out;
        }
        String platform = StationNames.of(station, NAMES).platform();
        for (BlockPos pos : SPEAKERS.getOrDefault(station.id, List.of())) {
            if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof PlatformSpeakerBlock.Entity speaker
                && level.getBlockState(pos).getBlock() instanceof PlatformSpeakerBlock) {
                out.add(new Mouth(level, pos, speaker.station().isEmpty() || platform.isEmpty() ? speaker.label() : platform,
                    speaker.assigned()));
            }
        }
        return out;
    }

    private static Map<String, StationNames.Name> names(MinecraftServer server) {
        refreshSpeakers(server);
        return NAMES;
    }

    private static void refreshSpeakers(MinecraftServer server) {
        long now = server.getTickCount();
        if (now - speakersBuilt >= SPEAKER_TICKS || now < speakersBuilt
            || speakerLoads != PlatformSpeakerBlock.loads && now - speakersBuilt >= SPEAKER_LOAD_TICKS) {
            speakersBuilt = now;
            speakerLoads = PlatformSpeakerBlock.loads;
            rebuildSpeakers(server);
        }
    }

    /**
     * Works out which station blocks each loaded platform speaker plays for: those of the station and platform it is
     * set to, or, set to none, the nearest one within {@link #STATION_REACH}.
     */
    private static void rebuildSpeakers(MinecraftServer server) {
        SPEAKERS.clear();
        NAMES = StationNames.navigator();
        List<GlobalStation> stations = StationNames.stations();
        for (ServerLevel level : server.getAllLevels()) {
            for (BlockPos speaker : List.copyOf(PlatformSpeakerBlock.loaded(level))) {
                if (!(level.getBlockEntity(speaker) instanceof PlatformSpeakerBlock.Entity entity)) {
                    continue;
                }
                if (!entity.station().isEmpty()) {
                    for (GlobalStation candidate : stations) {
                        if (StationNames.plays(entity.station(), entity.label(), StationNames.of(candidate, NAMES))) {
                            SPEAKERS.computeIfAbsent(candidate.id, id -> new ArrayList<>()).add(speaker);
                        }
                    }
                    continue;
                }
                GlobalStation nearest = null;
                double best = STATION_REACH * STATION_REACH;
                for (GlobalStation candidate : stations) {
                    if (candidate.getBlockEntityPos() == null || !level.dimension().equals(candidate.getBlockEntityDimension())) {
                        continue;
                    }
                    double distance = candidate.getBlockEntityPos().distSqr(speaker);
                    if (distance <= best) {
                        best = distance;
                        nearest = candidate;
                    }
                }
                if (nearest != null) {
                    SPEAKERS.computeIfAbsent(nearest.id, id -> new ArrayList<>()).add(speaker);
                }
            }
        }
    }

    /** The loaded platform speakers for the broadcast console: "station\tplatform\tcount" (empty station: the nearest). */
    static List<String> speakerList(MinecraftServer server) {
        Map<String, Integer> counts = new java.util.TreeMap<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (BlockPos pos : List.copyOf(PlatformSpeakerBlock.loaded(level))) {
                if (level.getBlockEntity(pos) instanceof PlatformSpeakerBlock.Entity speaker) {
                    counts.merge(speaker.station() + "\t" + speaker.label(), 1, Integer::sum);
                }
            }
        }
        List<String> out = new ArrayList<>();
        counts.forEach((name, count) -> out.add(name + "\t" + count));
        return out;
    }

    /** Plays {@code rule} to those aboard {@code train}, from the train speakers of the carriage each is on. */
    private static void playInterior(MinecraftServer server, Train train, String[] labels, GlobalStation target, BroadcastRule rule) {
        if (!net.createtraincontrol.train.TrainTraction.supplied(train)) {
            // The train speakers run on the train's own electricity or its diesel.
            return;
        }
        Script.Resolved script = resolve(server, rule, interiorValues(server, labels, target));
        if (script.isEmpty()) {
            return;
        }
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
        ServerAudio.playSequence(passengers, "ctcs/train/" + train.id + "/" + rule.id(), script.parts(), rule.gain() * volume, rule.range(),
            new Anchor.Carriages(carriages));
    }
}
