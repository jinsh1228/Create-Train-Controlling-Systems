package net.createtraincontrol.train.dispatch;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Track diagram of a CFS physical route for the line monitor. Positions are schematic: {@code x} counts station
 * columns from the first station (fractions lie between two stations, scaled by track length), and a lane is one
 * of the horizontal tracks below. Blocks follow Create's signal blocks along the registered sections.
 *
 * @param columns number of station columns; 0 when the route has no drawable track
 * @param stations station name of each column
 */
public record DispatchDiagram(int columns, List<String> stations, List<Segment> segments, List<Link> links,
                              List<Platform> platforms, List<Signal> signals, List<Mark> marks, boolean physicalLayout,
                              List<Continuation> continuations) {
    static final int MAX_CONTINUATIONS = 24;

    public DispatchDiagram(int columns, List<String> stations, List<Segment> segments, List<Link> links,
                           List<Platform> platforms, List<Signal> signals, List<Mark> marks, boolean physicalLayout) {
        this(columns, stations, segments, links, platforms, signals, marks, physicalLayout, List.of());
    }
    public DispatchDiagram(int columns, List<String> stations, List<Segment> segments, List<Link> links,
                           List<Platform> platforms, List<Signal> signals, List<Mark> marks) {
        this(columns, stations, segments, links, platforms, signals, marks, false);
    }
    /** Outbound passing track, outbound main, single track, inbound main, inbound passing track, top to bottom. */
    public static final int OUT_LOOP = 0, OUT_MAIN = 1, SINGLE = 2, IN_MAIN = 3, IN_LOOP = 4;
    public static final int LANES = 5;
    static final int PHYSICAL_LANES = 16;

    int lanes() {
        return physicalLayout ? PHYSICAL_LANES : LANES;
    }
    /** Block states: free, occupied by a train, reserved for a route, and not readable. */
    public static final int FREE = 0, OCCUPIED = 1, RESERVED = 2, UNKNOWN = 3, CLOSED = 4;
    /** Signal aspects as Create shows them. */
    public static final int PROCEED = 0, CAUTION = 1, STOP = 2;
    static final int MAX_SEGMENTS = 768, MAX_LINKS = 384, MAX_PLATFORMS = LineDispatch.MAX_STOPS * PHYSICAL_LANES, MAX_SIGNALS = 384, MAX_MARKS = LineDispatch.MAX_TRAINS;
    public static final DispatchDiagram EMPTY = new DispatchDiagram(0, List.of(), List.of(), List.of(), List.of(), List.of(), List.of());

    /** One signal block, or the part of it on one lane; neighbouring pieces meet at a block boundary. */
    public record Segment(float x0, float x1, int lane, int state, UUID block) {
        public Segment(float x0, float x1, int lane, int state) {
            this(x0, x1, lane, state, null);
        }
    }

    /** A diagonal track between two lanes, such as the turnout into a passing loop. */
    public record Link(float x0, float lane0, float x1, float lane1, int state, UUID block) {
        public Link(float x0, float lane0, float x1, float lane1, int state) {
            this(x0, lane0, x1, lane1, state, null);
        }
    }

    /** Side masks for a platform, relative to the schematic rather than the train. */
    public static final int PLATFORM_UNKNOWN = -1, PLATFORM_NONE = 0, PLATFORM_ABOVE = 1, PLATFORM_BELOW = 2;
    public static final int PLATFORM_BOTH = PLATFORM_ABOVE | PLATFORM_BELOW;

    /** Position of a station's stopping point, including which sides have doors assigned. */
    public record Platform(float x0, float x1, float lane, String name, boolean reversal, int sides) {
        public Platform(float x0, float x1, float lane, String name) {
            this(x0, x1, lane, name, false);
        }

        public Platform(float x0, float x1, float lane, String name, boolean reversal) {
            this(x0, x1, lane, name, reversal, PLATFORM_UNKNOWN);
        }
    }

    /** A physical signal boundary. A lamp is drawn only on the lane that faces the signal. */
    public record Signal(float x, float lane, boolean outbound, int aspect, boolean visible) {
        public Signal(float x, float lane, boolean outbound, int aspect) {
            this(x, lane, outbound, aspect, true);
        }
    }

    /** A train: index into {@link DispatchPanel#trains()}, the position of its front and its direction of travel. */
    public record Mark(int train, float x, float lane, boolean outbound) { }

    /** A connection from a drawn track to a different registered line. */
    public record Continuation(float x, float lane, boolean right, String line, int color) { }

    DispatchDiagram withContinuations(List<Continuation> exits) {
        return new DispatchDiagram(columns, stations, segments, links, platforms, signals, marks, physicalLayout, exits);
    }

    DispatchDiagram withClosures(java.util.Set<UUID> closed) {
        if (closed.isEmpty()) {
            return this;
        }
        var rail = segments.stream().map(segment -> segment.block() != null && closed.contains(segment.block())
            ? new Segment(segment.x0(), segment.x1(), segment.lane(), CLOSED, segment.block()) : segment).toList();
        var branches = links.stream().map(link -> link.block() != null && closed.contains(link.block())
            ? new Link(link.x0(), link.lane0(), link.x1(), link.lane1(), CLOSED, link.block()) : link).toList();
        return new DispatchDiagram(columns, stations, rail, branches, platforms, signals, marks, physicalLayout, continuations);
    }

    public boolean drawable() {
        return columns > 0 && (!segments.isEmpty() || !links.isEmpty());
    }

    public float span() {
        float end = columns - 1;
        for (var segment : segments) {
            end = Math.max(end, segment.x1());
        }
        for (var link : links) {
            end = Math.max(end, Math.max(link.x0(), link.x1()));
        }
        return end;
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("Columns", columns);
        if (physicalLayout) {
            tag.putBoolean("PhysicalLayout", true);
        }
        var names = new ListTag();
        stations.forEach(name -> names.add(net.minecraft.nbt.StringTag.valueOf(name)));
        tag.put("Stations", names);
        var values = new ListTag();
        for (var segment : segments) {
            var entry = new CompoundTag();
            entry.putFloat("A", segment.x0());
            entry.putFloat("B", segment.x1());
            entry.putByte("L", (byte) segment.lane());
            entry.putByte("S", (byte) segment.state());
            if (segment.block() != null) {
                entry.putUUID("G", segment.block());
            }
            values.add(entry);
        }
        tag.put("Segments", values);
        values = new ListTag();
        for (var link : links) {
            var entry = new CompoundTag();
            entry.putFloat("A", link.x0());
            entry.putFloat("L", link.lane0());
            entry.putFloat("B", link.x1());
            entry.putFloat("M", link.lane1());
            entry.putByte("S", (byte) link.state());
            if (link.block() != null) {
                entry.putUUID("G", link.block());
            }
            values.add(entry);
        }
        tag.put("Links", values);
        values = new ListTag();
        for (var platform : platforms) {
            var entry = new CompoundTag();
            entry.putFloat("A", platform.x0());
            entry.putFloat("B", platform.x1());
            entry.putFloat("L", platform.lane());
            entry.putString("N", platform.name());
            if (platform.sides() != PLATFORM_UNKNOWN) {
                entry.putByte("D", (byte) platform.sides());
            }
            if (platform.reversal()) {
                entry.putBoolean("R", true);
            }
            values.add(entry);
        }
        tag.put("Platforms", values);
        values = new ListTag();
        for (var signal : signals) {
            var entry = new CompoundTag();
            entry.putFloat("X", signal.x());
            entry.putFloat("L", signal.lane());
            entry.putBoolean("O", signal.outbound());
            entry.putByte("S", (byte) signal.aspect());
            if (!signal.visible()) {
                entry.putBoolean("Hidden", true);
            }
            values.add(entry);
        }
        tag.put("Signals", values);
        values = new ListTag();
        for (var mark : marks) {
            var entry = new CompoundTag();
            entry.putInt("T", mark.train());
            entry.putFloat("X", mark.x());
            entry.putFloat("L", mark.lane());
            entry.putBoolean("O", mark.outbound());
            values.add(entry);
        }
        tag.put("Marks", values);
        if (!continuations.isEmpty()) {
            values = new ListTag();
            for (var continuation : continuations) {
                var entry = new CompoundTag();
                entry.putFloat("X", continuation.x());
                entry.putFloat("L", continuation.lane());
                entry.putBoolean("R", continuation.right());
                entry.putString("N", continuation.line());
                entry.putInt("C", continuation.color());
                values.add(entry);
            }
            tag.put("Continuations", values);
        }
        return tag;
    }

    static DispatchDiagram load(CompoundTag tag) {
        int columns = Math.clamp(tag.getInt("Columns"), 0, LineDispatch.MAX_STOPS);
        if (columns == 0) {
            return EMPTY;
        }
        boolean physical = tag.getBoolean("PhysicalLayout");
        int lastLane = physical ? PHYSICAL_LANES - 1 : IN_LOOP;
        var names = new ArrayList<String>();
        var nameTags = tag.getList("Stations", Tag.TAG_STRING);
        for (int i = 0; i < Math.min(nameTags.size(), columns); i++) {
            names.add(nameTags.getString(i));
        }
        while (names.size() < columns) {
            names.add("");
        }
        var segments = new ArrayList<Segment>();
        var list = tag.getList("Segments", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(list.size(), MAX_SEGMENTS); i++) {
            var entry = list.getCompound(i);
            segments.add(new Segment(entry.getFloat("A"), entry.getFloat("B"), Math.clamp(entry.getByte("L"), OUT_LOOP, lastLane), Math.clamp(entry.getByte("S"), FREE, CLOSED), entry.hasUUID("G") ? entry.getUUID("G") : null));
        }
        var links = new ArrayList<Link>();
        list = tag.getList("Links", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(list.size(), MAX_LINKS); i++) {
            var entry = list.getCompound(i);
            links.add(new Link(entry.getFloat("A"), lane(entry.getFloat("L"), lastLane), entry.getFloat("B"), lane(entry.getFloat("M"), lastLane),
                Math.clamp(entry.getByte("S"), FREE, CLOSED), entry.hasUUID("G") ? entry.getUUID("G") : null));
        }
        var platforms = new ArrayList<Platform>();
        list = tag.getList("Platforms", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(list.size(), MAX_PLATFORMS); i++) {
            var entry = list.getCompound(i);
            int sides = entry.contains("D", Tag.TAG_BYTE) ? Math.clamp(entry.getByte("D"), PLATFORM_NONE, PLATFORM_BOTH) : PLATFORM_UNKNOWN;
            platforms.add(new Platform(entry.getFloat("A"), entry.getFloat("B"), lane(entry.getFloat("L"), lastLane),
                entry.getString("N"), entry.getBoolean("R"), sides));
        }
        var signals = new ArrayList<Signal>();
        list = tag.getList("Signals", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(list.size(), MAX_SIGNALS); i++) {
            var entry = list.getCompound(i);
            signals.add(new Signal(entry.getFloat("X"), lane(entry.getFloat("L"), lastLane), entry.getBoolean("O"),
                Math.clamp(entry.getByte("S"), PROCEED, STOP), !entry.getBoolean("Hidden")));
        }
        var marks = new ArrayList<Mark>();
        list = tag.getList("Marks", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(list.size(), MAX_MARKS); i++) {
            var entry = list.getCompound(i);
            marks.add(new Mark(entry.getInt("T"), entry.getFloat("X"), lane(entry.getFloat("L"), lastLane), entry.getBoolean("O")));
        }
        var continuations = new ArrayList<Continuation>();
        list = tag.getList("Continuations", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(list.size(), MAX_CONTINUATIONS); i++) {
            var entry = list.getCompound(i);
            float x = entry.getFloat("X");
            String name = entry.getString("N");
            if (Float.isFinite(x) && x >= -.5f && x <= columns - .5f && !name.isBlank()) {
                continuations.add(new Continuation(x, lane(entry.getFloat("L"), lastLane), entry.getBoolean("R"),
                    net.minecraft.util.StringUtil.truncateStringIfNecessary(name, 64, false), entry.getInt("C") & 0xffffff));
            }
        }
        return new DispatchDiagram(columns, List.copyOf(names), List.copyOf(segments), List.copyOf(links), List.copyOf(platforms),
            List.copyOf(signals), List.copyOf(marks), physical, List.copyOf(continuations));
    }

    private static float lane(float value, int lastLane) {
        return Float.isFinite(value) ? Math.clamp(value, OUT_LOOP, lastLane) : SINGLE;
    }

    /**
     * Fixed example for the board check, the documentation and Ponder: double track through the first four stations
     * with a passing track for each direction at the third, then single track to the terminus. The marks belong to
     * {@link DispatchPanel#diagramExample}'s trains.
     */
    public static DispatchDiagram example(List<String> names) {
        return example(names, false);
    }

    static DispatchDiagram example(List<String> names, boolean closure) {
        var segments = new ArrayList<Segment>();
        var links = new ArrayList<Link>();
        var platforms = new ArrayList<Platform>();
        var signals = new ArrayList<Signal>();
        float[] blocks = {0, .5f, 1, 1.5f, 1.72f, 2.28f, 2.5f, 3, 3.3f};
        for (int i = 0; i + 1 < blocks.length; i++) {
            float a = blocks[i], b = blocks[i + 1];
            int out = closure && a == 1.5f ? CLOSED : a == .5f ? OCCUPIED : a == 1 ? RESERVED : a == 0 ? OCCUPIED : FREE;
            int in = a == .5f || a == 2.5f ? OCCUPIED : FREE;
            segments.add(new Segment(a, b, OUT_MAIN, out, out == CLOSED ? new java.util.UUID(0, 1) : null));
            segments.add(new Segment(a, b, IN_MAIN, in));
            if (a > 0) {
                int aspect = a == 1 || closure && a == 1.5f ? STOP : a == 1.5f ? CAUTION : PROCEED;
                signals.add(new Signal(a, OUT_MAIN, true, aspect));
            }
            if (b < 3.3f) {
                signals.add(new Signal(b, IN_MAIN, false, b == 1 ? STOP : b == 3 ? STOP : PROCEED));
            }
        }
        // Passing tracks at the third station: the outbound one holds a train waiting to be overtaken.
        segments.add(new Segment(1.82f, 2.18f, OUT_LOOP, OCCUPIED));
        segments.add(new Segment(1.82f, 2.18f, IN_LOOP, FREE));
        links.add(new Link(1.72f, OUT_MAIN, 1.82f, OUT_LOOP, FREE));
        links.add(new Link(2.18f, OUT_LOOP, 2.28f, OUT_MAIN, FREE));
        links.add(new Link(1.72f, IN_MAIN, 1.82f, IN_LOOP, FREE));
        links.add(new Link(2.18f, IN_LOOP, 2.28f, IN_MAIN, FREE));
        signals.add(new Signal(2.18f, OUT_LOOP, true, STOP));
        signals.add(new Signal(1.82f, IN_LOOP, false, STOP));
        // A crossover between the two main tracks after the third station.
        links.add(new Link(2.62f, IN_MAIN, 2.78f, OUT_MAIN, FREE));
        // Single track to the terminus.
        float[] single = {3.42f, 4, 4.6f, 5.2f};
        for (int i = 0; i + 1 < single.length; i++) {
            segments.add(new Segment(single[i], single[i + 1], SINGLE, i == 1 ? OCCUPIED : FREE));
            signals.add(new Signal(single[i], SINGLE, true, i == 0 ? STOP : PROCEED));
            signals.add(new Signal(single[i + 1], SINGLE, false, i == 1 ? CAUTION : PROCEED));
        }
        links.add(new Link(3.3f, OUT_MAIN, 3.42f, SINGLE, FREE));
        links.add(new Link(3.3f, IN_MAIN, 3.42f, SINGLE, FREE));
        for (int i = 0; i < 4; i++) {
            platforms.add(new Platform(i - .14f, i + .14f, OUT_MAIN, names.get(i)));
            platforms.add(new Platform(i - .14f, i + .14f, IN_MAIN, names.get(i)));
        }
        platforms.add(new Platform(1.88f, 2.12f, OUT_LOOP, names.get(2)));
        platforms.add(new Platform(1.88f, 2.12f, IN_LOOP, names.get(2)));
        platforms.add(new Platform(3.86f, 4.14f, SINGLE, names.get(4)));
        platforms.add(new Platform(4.86f, 5.14f, SINGLE, names.get(5)));
        var marks = List.of(new Mark(0, .82f, OUT_MAIN, true), new Mark(1, 2.7f, IN_MAIN, false), new Mark(2, 2, OUT_LOOP, true),
            new Mark(3, 4.1f, SINGLE, false), new Mark(4, .05f, OUT_MAIN, true), new Mark(5, .62f, IN_MAIN, false));
        return new DispatchDiagram(names.size(), List.copyOf(names), List.copyOf(segments), List.copyOf(links), List.copyOf(platforms),
            List.copyOf(signals), marks);
    }
}
