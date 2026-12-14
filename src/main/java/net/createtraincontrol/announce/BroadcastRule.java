package net.createtraincontrol.announce;

import java.util.Locale;
import java.util.UUID;

import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Mth;

/**
 * One thing to play and where and when: an audio file (kept by Create: Media Systems, named by its id), played
 * for the trains of a station, line and category (patterns, {@link Glob}). {@code value} is the seconds before
 * arrival for an approach, and the trigger's number for an in-train announcement.
 */
public record BroadcastRule(UUID id, Kind kind, String station, String line, String category, String audio,
                            int volume, int range, Trigger trigger, int value) {
    public static final int MAX_RULES = 128;
    public static final int MAX_PATTERN = 64;
    public static final int MAX_RANGE = 128;
    public static final int MAX_VALUE = 3600;

    /** What a rule is. */
    public enum Kind {
        /** From the platform's speakers while a train is on its way in. */
        APPROACH_MELODY(true),
        /** From the platform's speakers as a train starts to leave: the doors stay open for the melody. */
        DEPARTURE_MELODY(true),
        APPROACH_ANNOUNCEMENT(true),
        DEPARTURE_ANNOUNCEMENT(true),
        /** From the train speakers of the train, to those aboard. */
        INTERIOR(false);

        /** Whether it plays from the platform speakers of the station. */
        public final boolean platform;

        Kind(boolean platform) {
            this.platform = platform;
        }

        public boolean melody() {
            return this == APPROACH_MELODY || this == DEPARTURE_MELODY;
        }

        public boolean approach() {
            return this == APPROACH_MELODY || this == APPROACH_ANNOUNCEMENT;
        }

        public boolean departure() {
            return this == DEPARTURE_MELODY || this == DEPARTURE_ANNOUNCEMENT;
        }

        public static Kind byId(int id) {
            return values()[Mth.clamp(id, 0, values().length - 1)];
        }
    }

    /** When an in-train announcement plays, relative to the trip towards its station. */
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

        /** Whether an announcement with this trigger and {@code value} is due at this point of {@code trip}. */
        public boolean ready(int value, Trip trip) {
            return switch (this) {
                case ARRIVAL -> trip.arrived();
                case DEPARTURE -> trip.underway();
                case AFTER_DEPARTURE -> trip.underway() && trip.elapsedSeconds() >= value;
                case PROGRESS -> trip.underway() && trip.progress() * 100 >= value;
                case BEFORE_ARRIVAL -> trip.underway() && trip.secondsToArrival() <= value;
            };
        }
    }

    /**
     * Where a train is on its trip towards a station: {@code underway} while heading there, {@code arrived} on
     * the tick it stops there. {@code progress} is 0..1 of the route; {@code secondsToArrival} is at the current
     * speed (infinite when stopped).
     */
    public record Trip(boolean underway, boolean arrived, double elapsedSeconds, double progress, double secondsToArrival) {
    }

    public static BroadcastRule create(Kind kind) {
        return new BroadcastRule(UUID.randomUUID(), kind, "", "", "", "", 100, kind.platform ? 48 : 32,
            kind.approach() ? Trigger.BEFORE_ARRIVAL : Trigger.ARRIVAL, kind.approach() ? 20 : 0).clean();
    }

    /** This rule with every field brought into range, so nothing a client sent can break the server. */
    public BroadcastRule clean() {
        return new BroadcastRule(id == null ? UUID.randomUUID() : id, kind == null ? Kind.INTERIOR : kind,
            cut(station), cut(line), cut(category), audio != null && audio.matches("[0-9a-f]{64}") ? audio : "",
            Mth.clamp(volume, 0, 100), Mth.clamp(range, 4, MAX_RANGE), trigger == null ? Trigger.ARRIVAL : trigger,
            Mth.clamp(value, 0, MAX_VALUE));
    }

    private static String cut(String text) {
        String clean = text == null ? "" : text.replaceAll("\\p{Cntrl}", "").strip();
        return clean.length() > MAX_PATTERN ? clean.substring(0, MAX_PATTERN) : clean;
    }

    /** Whether this rule is for a train on {@code line} and {@code category} (either may be unknown, null). */
    public boolean forTrain(String lineName, String categoryName) {
        return Glob.matches(line, lineName == null ? "" : lineName) && Glob.matches(category, categoryName == null ? "" : categoryName);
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
        tag.putString("Audio", audio);
        tag.putInt("Volume", volume);
        tag.putInt("Range", range);
        tag.putString("Trigger", trigger.name().toLowerCase(Locale.ROOT));
        tag.putInt("Value", value);
        return tag;
    }

    public static BroadcastRule load(CompoundTag tag) {
        Kind kind = Kind.INTERIOR;
        for (Kind candidate : Kind.values()) {
            if (candidate.name().equalsIgnoreCase(tag.getString("Kind"))) {
                kind = candidate;
            }
        }
        Trigger trigger = Trigger.ARRIVAL;
        for (Trigger candidate : Trigger.values()) {
            if (candidate.name().equalsIgnoreCase(tag.getString("Trigger"))) {
                trigger = candidate;
            }
        }
        return new BroadcastRule(tag.hasUUID("Id") ? tag.getUUID("Id") : UUID.randomUUID(), kind, tag.getString("Station"),
            tag.getString("Line"), tag.getString("Category"), tag.getString("Audio"),
            tag.contains("Volume") ? tag.getInt("Volume") : 100, tag.contains("Range") ? tag.getInt("Range") : 32, trigger,
            tag.getInt("Value")).clean();
    }

    public static final StreamCodec<ByteBuf, BroadcastRule> CODEC = new StreamCodec<>() {
        @Override
        public BroadcastRule decode(ByteBuf in) {
            FriendlyByteBuf buf = new FriendlyByteBuf(in);
            return new BroadcastRule(buf.readUUID(), Kind.byId(buf.readVarInt()), buf.readUtf(MAX_PATTERN * 4),
                buf.readUtf(MAX_PATTERN * 4), buf.readUtf(MAX_PATTERN * 4), buf.readUtf(64), buf.readVarInt(), buf.readVarInt(),
                Trigger.byId(buf.readVarInt()), buf.readVarInt()).clean();
        }

        @Override
        public void encode(ByteBuf out, BroadcastRule rule) {
            FriendlyByteBuf buf = new FriendlyByteBuf(out);
            buf.writeUUID(rule.id());
            buf.writeVarInt(rule.kind().ordinal());
            buf.writeUtf(rule.station(), MAX_PATTERN * 4);
            buf.writeUtf(rule.line(), MAX_PATTERN * 4);
            buf.writeUtf(rule.category(), MAX_PATTERN * 4);
            buf.writeUtf(rule.audio(), 64);
            buf.writeVarInt(rule.volume());
            buf.writeVarInt(rule.range());
            buf.writeVarInt(rule.trigger().ordinal());
            buf.writeVarInt(rule.value());
        }
    };
}
