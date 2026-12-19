package net.createtraincontrol.announce;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Mth;

/**
 * One broadcast: when it plays ({@link Kind}, at a station: a pattern, {@link Glob}; {@code line} and {@code category} are
 * kept from older saves and no longer filter, every train is announced) and
 * what it plays, the {@link Part}s one after the other (chimes, recorded or spoken sentences, melodies).
 * {@code value} is the seconds before arrival for an approach, the seconds between plays for an idle broadcast, and the
 * trigger's number for an in-train announcement. {@code synth} rules are written as lines of text to speech (one
 * {@link Part.Type#TEXT} part a line, on the console's speech tab); the others are put together from parts.
 */
public record BroadcastRule(UUID id, Kind kind, String station, String line, String category, List<Part> parts,
                            int volume, int range, Trigger trigger, int value, boolean synth) {
    public static final int MAX_RULES = 128;
    public static final int MAX_PARTS = 32;
    public static final int MAX_PATTERN = 64;
    public static final int MAX_RANGE = 128;
    public static final int MAX_VALUE = 3600;
    /** The shortest time between two plays of an idle broadcast at a station, seconds. */
    public static final int MIN_IDLE_SECONDS = 10;

    /** When a rule plays. */
    public enum Kind {
        /** From the platform's speakers while a train is on its way in. */
        APPROACH(true),
        /** From the platform's speakers as a train stops: the next departure waits until it has ended. */
        ARRIVAL(true),
        /** From the platform's speakers as a train starts to leave: the doors stay open until it has ended. */
        DEPARTURE(true),
        /** From the train speakers of the train, to those aboard, as it leaves a station. */
        INTERIOR(false),
        /** From the platform's speakers every {@code value} seconds while no train is at or coming into the station. */
        IDLE(true),
        /** From the platform's speakers while a train that does not stop there is on its way through. */
        PASSING(true),
        /**
         * From the train speakers of the train, to those aboard, before it stops: once it has passed the last train
         * detector or station it does not stop at on the way. A trip with neither has none (only the one on leaving).
         */
        INTERIOR_ARRIVING(false),
        /** From the platform's speakers as a train stops at the end of its run (its terminus): instead of {@link #ARRIVAL} there. */
        TERMINAL_ARRIVAL(true),
        /** From the platform's speakers while a train that ends its run here is on its way in: instead of {@link #APPROACH} for it. */
        TERMINAL_APPROACH(true);

        /** Whether it plays from the platform speakers of the station. */
        public final boolean platform;

        Kind(boolean platform) {
            this.platform = platform;
        }

        public boolean approach() {
            return this == APPROACH || this == TERMINAL_APPROACH;
        }

        /**
         * Whether it plays for a train on its way to (approach) or through (passing) the station: from when the train
         * leaves or passes the station before, or passes a train detector after it, with its closing melody repeating
         * until the train stops, or for 10 s after it has passed.
         */
        public boolean onTheWay() {
            return this == APPROACH || this == PASSING || this == TERMINAL_APPROACH;
        }

        /** Whether it plays inside the train. */
        public boolean interior() {
            return this == INTERIOR || this == INTERIOR_ARRIVING;
        }

        public boolean departure() {
            return this == DEPARTURE;
        }

        public static Kind byId(int id) {
            return values()[Mth.clamp(id, 0, values().length - 1)];
        }

        /** The kind an earlier version's name stands for, or INTERIOR. */
        static Kind legacy(String name) {
            String upper = name.toUpperCase(Locale.ROOT);
            for (Kind kind : values()) {
                if (upper.equals(kind.name())) {
                    return kind;
                }
            }
            return upper.startsWith("APPROACH") ? APPROACH : upper.startsWith("DEPARTURE") ? DEPARTURE : INTERIOR;
        }
    }

    /** When an in-train announcement played before 0.1.59, which chose a timing; read to sort old ones into the two kinds. */
    public enum Trigger {
        ARRIVAL(false), DEPARTURE(false), AFTER_DEPARTURE(true), PROGRESS(true), BEFORE_ARRIVAL(true);

        /** Whether it takes a number (seconds, or percent for PROGRESS). */
        public final boolean takesValue;

        Trigger(boolean takesValue) {
            this.takesValue = takesValue;
        }

        public static Trigger byId(int id) {
            return values()[Mth.clamp(id, 0, values().length - 1)];
        }

    }

    public static BroadcastRule create(Kind kind) {
        return create(kind, false);
    }

    public static BroadcastRule create(Kind kind, boolean synth) {
        return new BroadcastRule(UUID.randomUUID(), kind, "", "", "", List.of(), 100, kind.platform ? 48 : 32,
            Trigger.DEPARTURE, defaultValue(kind), synth).clean();
    }

    /** The value a rule starts with on becoming {@code kind}: 180 s between idle plays (an approach plays from the last stop on). */
    public static int defaultValue(Kind kind) {
        return kind == Kind.IDLE ? 180 : 0;
    }

    /** The lines of a text to speech rule, one a part. */
    public List<String> lines() {
        return parts.stream().filter(part -> part.type() == Part.Type.TEXT).map(Part::text).toList();
    }

    /** The sound played before the lines of a text to speech rule (an audio id, or "" for none). */
    public String soundBefore() {
        return !parts.isEmpty() && parts.get(0).type() == Part.Type.FILE ? parts.get(0).audio() : "";
    }

    /** The sound played after the lines of a text to speech rule (an audio id, or "" for none). */
    public String soundAfter() {
        int last = parts.size() - 1;
        return last > 0 && parts.get(last).type() == Part.Type.FILE ? parts.get(last).audio() : "";
    }

    /**
     * This rule saying {@code script}, a text part for each line that is not blank, between the sounds {@code before}
     * and {@code after} (audio ids, "" for none). The before sound always takes the first part, even when empty, so
     * the after sound of a rule without lines stays after.
     */
    public BroadcastRule withScript(String script, String before, String after) {
        List<Part> list = new ArrayList<>();
        boolean hasAfter = after != null && !after.isEmpty();
        if ((before != null && !before.isEmpty()) || hasAfter) {
            list.add(Part.file(before == null ? "" : before));
        }
        int max = MAX_PARTS - (hasAfter ? 1 : 0);
        for (String line : script.split("\\R")) {
            if (!line.isBlank() && list.size() < max) {
                list.add(Part.text(line));
            }
        }
        if (hasAfter) {
            list.add(Part.file(after));
        }
        return new BroadcastRule(id, kind, station, line, category, list, volume, range, trigger, value, synth).clean();
    }

    /** This rule saying {@code script}, keeping its sounds before and after. */
    public BroadcastRule withScript(String script) {
        return withScript(script, soundBefore(), soundAfter());
    }

    /**
     * What of a departure is not cut when the train is late: a text to speech rule's lines (and what follows them)
     * after its melody, all of it when it has no melody; nothing of a recorded one.
     */
    public BroadcastRule afterMelody() {
        List<Part> rest = !synth ? List.of() : parts.isEmpty() || parts.get(0).type() != Part.Type.FILE ? parts : parts.subList(1, parts.size());
        return new BroadcastRule(id, kind, station, line, category, List.copyOf(rest), volume, range, trigger, value, synth);
    }

    /** This rule with every field brought into range, so nothing a client sent can break the server. */
    public BroadcastRule clean() {
        List<Part> clean = new ArrayList<>();
        if (parts != null) {
            parts.stream().limit(MAX_PARTS).forEach(part -> clean.add(part.clean()));
        }
        Kind k = kind == null ? Kind.INTERIOR : kind;
        // In-train announcements are no longer timed: one plays as the train leaves, the other before it stops. Before
        // 0.1.59 an in-train one chose a timing; the ones on or before arrival become the second kind.
        if (k == Kind.INTERIOR && (trigger == Trigger.ARRIVAL || trigger == Trigger.BEFORE_ARRIVAL)) {
            k = Kind.INTERIOR_ARRIVING;
        }
        // The console no longer sets a station, line or category: the platform speakers say which station and platform
        // they play, every train is announced, and an old save's values are dropped. Only the kinds that use a timing or
        // a number keep one.
        Trigger t = Trigger.DEPARTURE;
        boolean numbered = k == Kind.IDLE;
        return new BroadcastRule(id == null ? UUID.randomUUID() : id, k, "", "", "", List.copyOf(clean),
            Mth.clamp(volume, 0, 100), Mth.clamp(range, 4, MAX_RANGE), t, numbered ? Mth.clamp(value, k == Kind.IDLE ? MIN_IDLE_SECONDS : 0, MAX_VALUE) : 0, synth);
    }

    /**
     * {@code parts} (this rule's, resolved) with an approach's closing melody, a sound file as its last part, marked to
     * loop until the clip is stopped as the train stops.
     */
    public List<String> loopingMelody(List<String> parts) {
        if (!kind.onTheWay() || parts.isEmpty() || this.parts.isEmpty()) {
            return parts;
        }
        Part last = this.parts.getLast();
        if (last.type() != Part.Type.FILE || !last.audio().equals(parts.getLast())) {
            return parts;
        }
        List<String> out = new ArrayList<>(parts);
        out.add(out.size() - 1, net.createtraincontrol.announce.audio.ServerAudio.LOOP);
        return out;
    }

    /** Whether this rule makes a sound: it has parts, and its spoken lines can be read when it has any. */
    public boolean ready(boolean speech) {
        return !parts.isEmpty() && (!synth || speech || lines().isEmpty());
    }

    private static String cut(String text) {
        String clean = text == null ? "" : text.replaceAll("\\p{Cntrl}", "").strip();
        return clean.length() > MAX_PATTERN ? clean.substring(0, MAX_PATTERN) : clean;
    }

    public boolean forStation(String stationName) {
        return Glob.matches(station, stationName);
    }

    public float gain() {
        return volume / 100f;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putString("Kind", kind.name().toLowerCase(Locale.ROOT));
        tag.putString("Station", station);
        tag.putString("Line", line);
        tag.putString("Category", category);
        ListTag list = new ListTag();
        parts.forEach(part -> list.add(part.save()));
        tag.put("Parts", list);
        tag.putInt("Volume", volume);
        tag.putInt("Range", range);
        tag.putString("Trigger", trigger.name().toLowerCase(Locale.ROOT));
        tag.putInt("Value", value);
        tag.putBoolean("Synth", synth);
        return tag;
    }

    /** Whether {@code tag} is a rule of an earlier version: one audio file and a kind that was a melody or an announcement. */
    public static boolean isLegacy(CompoundTag tag) {
        return !tag.contains("Parts") && tag.contains("Audio");
    }

    /** Whether an earlier version's rule was a melody (it plays before the announcements). */
    public static boolean legacyMelody(CompoundTag tag) {
        return tag.getString("Kind").toUpperCase(Locale.ROOT).endsWith("MELODY");
    }

    public static BroadcastRule load(CompoundTag tag) {
        Kind kind = Kind.legacy(tag.getString("Kind"));
        Trigger trigger = Trigger.ARRIVAL;
        for (Trigger candidate : Trigger.values()) {
            if (candidate.name().equalsIgnoreCase(tag.getString("Trigger"))) {
                trigger = candidate;
            }
        }
        List<Part> parts = new ArrayList<>();
        if (isLegacy(tag)) {
            if (!tag.getString("Audio").isEmpty()) {
                parts.add(Part.file(tag.getString("Audio")));
            }
        } else {
            for (Tag part : tag.getList("Parts", Tag.TAG_COMPOUND)) {
                parts.add(Part.load((CompoundTag) part));
            }
        }
        return new BroadcastRule(tag.hasUUID("Id") ? tag.getUUID("Id") : UUID.randomUUID(), kind, tag.getString("Station"),
            tag.getString("Line"), tag.getString("Category"), parts,
            tag.contains("Volume") ? tag.getInt("Volume") : 100, tag.contains("Range") ? tag.getInt("Range") : 32, trigger,
            tag.getInt("Value"), tag.getBoolean("Synth")).clean();
    }

    private static final StreamCodec<ByteBuf, List<Part>> PARTS = Part.CODEC.apply(net.minecraft.network.codec.ByteBufCodecs.list(MAX_PARTS));

    public static final StreamCodec<ByteBuf, BroadcastRule> CODEC = new StreamCodec<>() {
        @Override
        public BroadcastRule decode(ByteBuf in) {
            FriendlyByteBuf buf = new FriendlyByteBuf(in);
            return new BroadcastRule(buf.readUUID(), Kind.byId(buf.readVarInt()), buf.readUtf(MAX_PATTERN * 4),
                buf.readUtf(MAX_PATTERN * 4), buf.readUtf(MAX_PATTERN * 4), PARTS.decode(in), buf.readVarInt(), buf.readVarInt(),
                Trigger.byId(buf.readVarInt()), buf.readVarInt(), buf.readBoolean()).clean();
        }

        @Override
        public void encode(ByteBuf out, BroadcastRule rule) {
            FriendlyByteBuf buf = new FriendlyByteBuf(out);
            buf.writeUUID(rule.id());
            buf.writeVarInt(rule.kind().ordinal());
            buf.writeUtf(rule.station(), MAX_PATTERN * 4);
            buf.writeUtf(rule.line(), MAX_PATTERN * 4);
            buf.writeUtf(rule.category(), MAX_PATTERN * 4);
            PARTS.encode(out, rule.parts());
            buf.writeVarInt(rule.volume());
            buf.writeVarInt(rule.range());
            buf.writeVarInt(rule.trigger().ordinal());
            buf.writeVarInt(rule.value());
            buf.writeBoolean(rule.synth());
        }
    };
}
