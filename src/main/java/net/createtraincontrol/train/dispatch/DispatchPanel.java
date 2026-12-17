package net.createtraincontrol.train.dispatch;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

/**
 * Snapshot of one dispatch computer, sent to the linked LCD board. {@code interval} is the target arrival interval and
 * {@code dwell} the line's target stop time, both in seconds. The board and the
 * server lay it out with {@link DispatchLayout}, so a click hits what the board shows.
 */
public record DispatchPanel(String line, int color, String status, String time, boolean lineChoice, int interval,
                            boolean enabled, boolean stopped, boolean confirm, int pattern, int patterns, int page,
                            int dwell, List<Stop> stops, List<Train> trains, DispatchDiagram diagram) {
    public static final String PREFIX = "machine.create_train_controlling_systems.dispatch.";
    /** Map page that shows the selected train, set when the train was chosen on the control panel rather than the monitor. */
    public static final int FOLLOW_SELECTED = -1;
    /** Map position of a train that is not on the shown stopping pattern. */
    public static final float OFF_MAP = -100;
    public static final DispatchPanel EMPTY = new DispatchPanel("", 0x62c5af, "offline", "", false, 120, false, false, false,
        0, 0, 0, 0, List.of(), List.of());

    /** A panel without a track diagram: the monitor draws the stopping pattern as its line map. */
    public DispatchPanel(String line, int color, String status, String time, boolean lineChoice, int interval, boolean enabled,
                         boolean stopped, boolean confirm, int pattern, int patterns, int page, int dwell, List<Stop> stops, List<Train> trains) {
        this(line, color, status, time, lineChoice, interval, enabled, stopped, confirm, pattern, patterns, page, dwell, stops, trains,
            DispatchDiagram.EMPTY);
    }

    /**
     * One call of the shown stopping pattern.
     *
     * @param name the station name as Railways Navigator shows it
     * @param station the Create station name, the same for both directions of a station
     * @param gap the last measured arrival interval at this call in seconds, or -1
     * @param dwell this stop's own target stop time in seconds, or -1 when it follows the line's
     */
    public record Stop(String name, String station, long gap, int dwell, boolean selected) {
        public int dwellOr(int line) {
            return dwell >= 0 ? dwell : line;
        }
    }

    /** Speeds are km/h. A limit of -1 is lifted, -2 is unknown. Signal 0 means no aspect was read. */
    public record Protection(int ats, int limit, int nextLimit, int signal, int signalDistance, boolean signalWait) {
        public static final int UNKNOWN = -2, LIFTED = -1;
        public static final int ATS_UNKNOWN = 0, ATS_ABSENT = 1, ATS_OFF = 2, ATS_READY = 3, ATS_BRAKING = 4, ATS_CUT_OUT = 5,
            /** ATS is powered but the train cannot draw traction: low main reservoir, or no usable line voltage. */
            TRACTION_AIR = 6, TRACTION_OFF = 7;
        public static final Protection NONE = new Protection(ATS_UNKNOWN, UNKNOWN, UNKNOWN, 0, -1, false);

        private CompoundTag save() {
            var tag = new CompoundTag();
            tag.putInt("Ats", ats);
            tag.putInt("Limit", limit);
            tag.putInt("NextLimit", nextLimit);
            tag.putInt("Signal", signal);
            tag.putInt("SignalDistance", signalDistance);
            tag.putBoolean("SignalWait", signalWait);
            return tag;
        }

        private static Protection load(CompoundTag tag) {
            return new Protection(Math.clamp(tag.getInt("Ats"), ATS_UNKNOWN, ATS_CUT_OUT),
                Math.clamp(tag.getInt("Limit"), UNKNOWN, 400), Math.clamp(tag.getInt("NextLimit"), UNKNOWN, 400),
                Math.clamp(tag.getInt("Signal"), 0, 4), Math.max(-1, tag.getInt("SignalDistance")), tag.getBoolean("SignalWait"));
        }
    }

    public record Run(String service, String section, int actual, int target, int period, boolean unresolved,
                      String pending, String choice, int choices, String singleTrack, UUID train, String choiceKey, int color) {
        public static final Run NONE = new Run("", "", 0, 0, 0, false, "", "", 0, "", null, "", 0);

        public Run(String service, String section, int actual, int target, int period, boolean unresolved, String pending,
                   String choice, int choices, String singleTrack, UUID train, String choiceKey) {
            this(service, section, actual, target, period, unresolved, pending, choice, choices, singleTrack, train, choiceKey, 0);
        }

        CompoundTag save() {
            var tag = new CompoundTag();
            tag.putString("Service", service);
            tag.putString("Section", section);
            tag.putInt("Actual", actual);
            tag.putInt("Target", target);
            tag.putInt("Period", period);
            tag.putBoolean("Unresolved", unresolved);
            tag.putString("Pending", pending);
            tag.putString("Choice", choice);
            tag.putInt("Choices", choices);
            tag.putString("SingleTrack", singleTrack);
            tag.putInt("Color", color);
            if (train != null && !choiceKey.isEmpty()) {
                tag.putUUID("DestinationTrain", train);
                tag.putString("ChoiceKey", choiceKey);
            }
            return tag;
        }

        static Run load(CompoundTag tag) {
            return new Run(tag.getString("Service"), tag.getString("Section"), tag.getInt("Actual"), tag.getInt("Target"),
                tag.getInt("Period"), tag.getBoolean("Unresolved"), tag.getString("Pending"), tag.getString("Choice"), tag.getInt("Choices"),
                tag.getString("SingleTrack"), tag.hasUUID("DestinationTrain") ? tag.getUUID("DestinationTrain") : null,
                tag.getString("ChoiceKey"), tag.getInt("Color") & 0xffffff);
        }
    }

    /**
     * A train as Railways Navigator tracks it. The board names a train by its destination and its number of cars; train
     * details may include the registered CFS service and section.
     *
     * @param position index along {@link #stops()}; fractions lie between two stops, {@link #OFF_MAP} is not drawn
     * @param stop the current station at a platform, otherwise the next stop; empty when unknown
     * @param eta seconds until the next stop by Navigator's prediction; at a station, seconds until it leaves; -1 when unknown
     * @param delay seconds behind the schedule by Navigator's prediction for that stop, or 0
     * @param cars number of cars as Railways Navigator counts them, or 0 when unknown
     */
    public record Train(String destination, float position, String state, String coordinates,
                        int kmh, String stop, boolean atStation, int eta, int delay, boolean held, boolean controllable,
                        boolean selected, Protection protection, int cars, Run run, String name) {
        public Train(String destination, float position, String state, String coordinates, int kmh, String stop,
                     boolean atStation, int eta, int delay, boolean held, boolean controllable, boolean selected,
                     Protection protection, int cars, Run run) {
            this(destination, position, state, coordinates, kmh, stop, atStation, eta, delay, held, controllable, selected, protection, cars, run, "");
        }

        public Train(String destination, float position, String state, String coordinates, int kmh, String stop,
                     boolean atStation, int eta, int delay, boolean held, boolean controllable, boolean selected,
                     Protection protection, int cars) {
            this(destination, position, state, coordinates, kmh, stop, atStation, eta, delay, held, controllable, selected, protection, cars, Run.NONE);
        }

        public Train(String destination, float position, String state, String coordinates, int kmh, String stop,
                     boolean atStation, int eta, int delay, boolean held, boolean controllable, boolean selected) {
            this(destination, position, state, coordinates, kmh, stop, atStation, eta, delay, held, controllable, selected, Protection.NONE, 0);
        }

        public boolean onMap() {
            return position > OFF_MAP / 2;
        }
    }

    public static Component label(String key, Object... arguments) {
        return Component.translatable(PREFIX + key, arguments);
    }

    public Train selectedTrain() {
        return trains.stream().filter(Train::selected).findFirst().orElse(null);
    }

    public int selectedStop() {
        for (int i = 0; i < stops.size(); i++) {
            if (stops.get(i).selected()) {
                return i;
            }
        }
        return -1;
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putString("Line", line);
        tag.putInt("Color", color);
        tag.putString("Status", status);
        tag.putString("Time", time);
        tag.putBoolean("LineChoice", lineChoice);
        tag.putInt("Interval", interval);
        tag.putBoolean("Enabled", enabled);
        tag.putBoolean("Stopped", stopped);
        tag.putBoolean("Confirm", confirm);
        tag.putInt("Pattern", pattern);
        tag.putInt("Patterns", patterns);
        tag.putInt("Page", page);
        tag.putInt("Dwell", dwell);
        var stopsTag = new ListTag();
        for (var stop : stops) {
            var entry = new CompoundTag();
            entry.putString("Name", stop.name());
            entry.putString("Station", stop.station());
            entry.putLong("Gap", stop.gap());
            entry.putInt("Dwell", stop.dwell());
            entry.putBoolean("Selected", stop.selected());
            stopsTag.add(entry);
        }
        tag.put("Stops", stopsTag);
        var trainsTag = new ListTag();
        for (var train : trains) {
            var entry = new CompoundTag();
            entry.putString("Destination", train.destination());
            entry.putFloat("Position", train.position());
            entry.putString("State", train.state());
            entry.putString("Coordinates", train.coordinates());
            entry.putInt("Kmh", train.kmh());
            entry.putString("Stop", train.stop());
            entry.putBoolean("AtStation", train.atStation());
            entry.putInt("Eta", train.eta());
            entry.putInt("Delay", train.delay());
            entry.putBoolean("Held", train.held());
            entry.putBoolean("Controllable", train.controllable());
            entry.putBoolean("Selected", train.selected());
            if (!train.protection().equals(Protection.NONE)) {
                entry.put("Protection", train.protection().save());
            }
            if (train.cars() > 0) {
                entry.putInt("Cars", train.cars());
            }
            if (!train.run().equals(Run.NONE)) {
                entry.put("Run", train.run().save());
            }
            if (!train.name().isEmpty()) {
                entry.putString("Name", train.name());
            }
            trainsTag.add(entry);
        }
        tag.put("Trains", trainsTag);
        if (diagram.columns() > 0) {
            tag.put("Diagram", diagram.save());
        }
        return tag;
    }

    public static DispatchPanel load(CompoundTag tag) {
        var stops = new ArrayList<Stop>();
        var stopsTag = tag.getList("Stops", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(stopsTag.size(), LineDispatch.MAX_STOPS); i++) {
            CompoundTag stop = stopsTag.getCompound(i);
            stops.add(new Stop(stop.getString("Name"), stop.getString("Station"), stop.getLong("Gap"),
                stop.contains("Dwell") ? stop.getInt("Dwell") : -1, stop.getBoolean("Selected")));
        }
        var trains = new ArrayList<Train>();
        var trainsTag = tag.getList("Trains", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(trainsTag.size(), LineDispatch.MAX_TRAINS); i++) {
            CompoundTag train = trainsTag.getCompound(i);
            trains.add(new Train(train.getString("Destination"), train.getFloat("Position"), train.getString("State"), train.getString("Coordinates"), train.getInt("Kmh"),
                train.getString("Stop"), train.getBoolean("AtStation"), train.getInt("Eta"), train.getInt("Delay"),
                train.getBoolean("Held"), train.getBoolean("Controllable"), train.getBoolean("Selected"),
                train.contains("Protection", Tag.TAG_COMPOUND) ? Protection.load(train.getCompound("Protection")) : Protection.NONE,
                Math.clamp(train.getInt("Cars"), 0, 99), Run.load(train.getCompound("Run")), train.getString("Name")));
        }
        return new DispatchPanel(tag.getString("Line"), tag.getInt("Color"), tag.getString("Status"), tag.getString("Time"), tag.getBoolean("LineChoice"),
            tag.getInt("Interval"), tag.getBoolean("Enabled"), tag.getBoolean("Stopped"), tag.getBoolean("Confirm"),
            tag.getInt("Pattern"), tag.getInt("Patterns"), tag.getInt("Page"), tag.getInt("Dwell"),
            List.copyOf(stops), List.copyOf(trains),
            tag.contains("Diagram", Tag.TAG_COMPOUND) ? DispatchDiagram.load(tag.getCompound("Diagram")) : DispatchDiagram.EMPTY);
    }

    /** Fixed example used by the Ponder scene: an out-and-back line with nothing, a train or a station selected. */
    public static DispatchPanel example(boolean selectTrain, boolean selectStation) {
        String[] names = {"Depot", "Frontier", "Quarry", "Summit"};
        long[] gaps = {-1, 118, 131, 96, 124, 140};
        var stops = new ArrayList<Stop>();
        for (int i = 0; i < 6; i++) {
            int station = i <= 3 ? i : 6 - i;
            stops.add(new Stop(names[station], names[station], gaps[i], i == 1 ? 35 : -1, selectStation && i == 1));
        }
        var trains = List.of(
            new Train("Summit", 1.55f, "running", "240, 72, 0", 68, "Quarry", false, 24, 0, false, true, selectTrain,
                new Protection(Protection.ATS_READY, 75, 45, 2, 32, false), 3),
            new Train("Depot", 4f, "station", "420, 74, 0", 0, "Quarry", true, 22, 0, false, true, false, Protection.NONE, 3),
            new Train("Summit", .4f, "signal", "96, 70, 0", 0, "Frontier", false, 40, 75, false, true, false, Protection.NONE, 2));
        return new DispatchPanel("Frontier Line", 0x62c5af, "running", "15:42", true, 120, true, false, false, 0, 1, 0,
            20, List.copyOf(stops), trains);
    }

    /**
     * Fixed example of a physical route's track diagram for the board check, the documentation and Ponder: six trains on
     * double and single track, one waiting on a passing track, with nothing, the first train or the third station selected.
     */
    public static DispatchPanel diagramExample(boolean selectTrain, boolean selectStation) {
        return diagramExample(selectTrain, selectStation, false);
    }

    public static DispatchPanel diagramExample(boolean selectTrain, boolean selectStation, boolean closure) {
        var names = List.of("海浜", "中央", "学園前", "北町", "峠", "山上");
        var stops = new ArrayList<Stop>();
        for (int i = 0; i < names.size(); i++) {
            stops.add(new Stop(names.get(i), names.get(i), -1, -1, selectStation && i == 2));
        }
        int local = 0x3a9a4c, rapid = 0xe04a8a;
        String[][] trains = {
            {"101", "普", "山上", "running"}, {"203", "快", "海浜", "running"}, {"105", "普", "山上", "waiting"},
            {"307", "普", "海浜", "station"}, {"209", "快", "北町", "station"}, {"111", "普", "海浜", "signal"}};
        var list = new ArrayList<Train>();
        for (int i = 0; i < trains.length; i++) {
            var value = trains[i];
            var run = new Run(value[1], "", 0, 0, 0, false, "", "", 0, "", null, "", value[1].equals("快") ? rapid : local);
            list.add(new Train(value[2], DispatchPanel.OFF_MAP, value[3], "", value[3].equals("running") ? 72 : 0, "",
                !value[3].equals("running") && !value[3].equals("signal"), -1, 0, false, true, selectTrain && i == 0,
                Protection.NONE, 4, run, value[0]));
        }
        return new DispatchPanel("臨海線", 0x3a9a4c, "running", "08:05", true, 120, true, false, false, 0, 1, 0, 20,
            List.copyOf(stops), List.copyOf(list), DispatchDiagram.example(names, closure));
    }

    public static DispatchPanel serviceExample() {
        var base = example(true, false);
        var trains = new ArrayList<>(base.trains());
        var train = trains.getFirst();
        trains.set(0, new Train(train.destination(), 1f, "waiting", "240, 72, 0", 0, "Frontier",
            true, -1, 0, false, true, true, Protection.NONE, train.cars(),
            new Run("普通", "本線 A → B", 4, 4, 720, false, "", "B折返し", 2, "single_wait", new UUID(0, 1), "short")));
        return new DispatchPanel(base.line(), base.color(), base.status(), base.time(), base.lineChoice(), base.interval(), base.enabled(),
            base.stopped(), base.confirm(), base.pattern(), base.patterns(), base.page(), base.dwell(), base.stops(), List.copyOf(trains));
    }

}
