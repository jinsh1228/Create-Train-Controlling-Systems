package net.createtraincontrol.lcd.train;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.display.GlobalTrainDisplayData;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;

import net.createtraincontrol.announce.TrainBroadcasts;
import net.createtraincontrol.lcd.network.StationPayloads;
import net.createtraincontrol.screen.ClockSnapshot;
import net.createtraincontrol.train.dispatch.DispatchPlans;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.UUID;

/**
 * The departure boards without Create Railways Navigator: the arrivals Create predicts from its own timetables, as its station
 * summary shows them. Rows have the members of {@link StationBoards#snapshot}. What only Navigator knows (line, category, tagged
 * platform, delay, the strip of stations a train is coming from) stays empty.
 */
public final class TimetableBoards {
    private static final int MAX_ROWS = 20;

    private TimetableBoards() { }

    /** The names of the Create stations there are. */
    static Collection<String> stations() {
        var names = new TreeSet<String>();
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var station : graph.getPoints(EdgePointType.STATION)) {
                if (!station.name.isBlank() && station.name.length() <= StationTarget.MAX_NAME) {
                    names.add(station.name);
                }
            }
        }
        return names;
    }

    /** {@code now} is the world's time of day, which the screens' clock shows too. */
    public static JsonObject load(StationTarget target, StationNames names, long now) {
        var result = new JsonObject();
        var identity = new JsonObject();
        identity.addProperty("key", target.key());
        identity.addProperty("label", target.kind().equals("name") ? target.value() : "");
        identity.addProperty("platform", target.platform());
        result.add("target", identity);
        result.addProperty("now", now);
        var rows = new JsonArray();
        var spelled = new JsonObject();
        String status = !target.configured() ? "unconfigured" : target.kind().equals("tag") ? "inactive"
            : stations().contains(target.value()) ? "ok" : "missing";
        result.addProperty("status", status);
        result.add("entries", rows);
        result.add("stationNames", spelled);
        if (!status.equals("ok")) {
            return result;
        }
        spell(spelled, names, target.value());
        var seen = new HashSet<UUID>();
        var predictions = GlobalTrainDisplayData.statusByDestination.getOrDefault(target.value(), List.of()).stream()
            .filter(prediction -> prediction.ticks >= 0)
            .sorted(Comparator.comparingInt(prediction -> prediction.ticks)).toList();
        for (var prediction : predictions) {
            var train = prediction.train;
            int entry = entry(train, target.value());
            if (rows.size() >= MAX_ROWS || entry < 0 || DispatchPlans.technicalStop(train, entry) || !seen.add(train.id)) {
                continue;
            }
            rows.add(row(train, entry, target.value(), now, now + prediction.ticks, spelled, names));
            if (result.toString().getBytes(StandardCharsets.UTF_8).length > StationPayloads.MAX_JSON) {
                rows.remove(rows.size() - 1);
                break;
            }
        }
        return result;
    }

    private static JsonObject row(Train train, int entry, String here, long now, long tick, JsonObject spelled, StationNames names) {
        var schedule = train.runtime.getSchedule();
        var signs = ScheduleSigns.at(schedule, entry);
        var following = following(schedule, entry);
        String destination = signs.destination() != null ? signs.destination() : following.isEmpty() ? here : following.getLast();
        var via = new JsonArray();
        following.stream().limit(StationBoards.VIA_STOPS).forEach(via::add);
        following.forEach(station -> spell(spelled, names, station));
        spell(spelled, names, destination);
        signs.directionStations().forEach(station -> spell(spelled, names, station));
        var current = train.getCurrentStation();
        boolean standing = current != null && current.name.equals(here);
        var stretch = standing ? null : TrainBroadcasts.lastStretch(train.id);
        String time = time(tick);

        var row = new JsonObject();
        row.addProperty("trainId", train.id.toString());
        row.addProperty("name", cut(train.name.getString()));
        row.addProperty("destination", cut(destination));
        row.addProperty("direction", signs.direction());
        row.add("service", null);
        row.add("serviceColor", null);
        row.addProperty("serviceColorSet", false);
        row.add("serviceLedColor", null);
        row.addProperty("platform", "");
        row.add("line", null);
        row.addProperty("carriages", train.carriages.size());
        row.add("via", via);
        row.add("approach", null);
        row.addProperty("scheduledTime", time);
        row.addProperty("departureTime", time);
        row.addProperty("departureTick", tick);
        row.addProperty("standing", standing);
        row.addProperty("leaving", standing && TrainBroadcasts.leavingSoon(train));
        row.addProperty("arriving", stretch != null && stretch.name.equals(here));
        row.addProperty("cancelled", false);
        row.addProperty("delayed", false);
        return row;
    }

    /** The entry of the train's next call at {@code station}, or of the one it stands at; -1 for none. */
    private static int entry(Train train, String station) {
        var schedule = train.runtime.getSchedule();
        if (schedule == null || train.runtime.completed) {
            return -1;
        }
        int size = schedule.entries.size();
        for (int step = 0; step < size; step++) {
            int index = train.runtime.currentEntry + step;
            if (index >= size && !schedule.cyclic) {
                return -1;
            }
            if (station.equals(stop(schedule, index % size))) {
                return index % size;
            }
        }
        return -1;
    }

    private static String stop(Schedule schedule, int index) {
        return schedule.entries.get(index).instruction instanceof DestinationInstruction destination
            && !destination.getFilter().contains("*") ? destination.getFilter() : null;
    }

    /** The stops after entry {@code from} up to where the train turns back, or up to the round's start. */
    static List<String> following(Schedule schedule, int from) {
        var visits = new ArrayList<String>();
        int size = schedule.entries.size();
        for (int step = 0; step < size && (schedule.cyclic || from + step < size); step++) {
            String stop = stop(schedule, (from + step) % size);
            if (stop != null && (visits.isEmpty() || !visits.getLast().equals(stop))) {
                visits.add(stop);
            }
        }
        if (schedule.cyclic && !visits.isEmpty()) {
            visits.add(visits.getFirst());
        }
        return leg(visits);
    }

    /** The stops after the first until one the train leaves for the station it came from; a round ends before its start. */
    static List<String> leg(List<String> visits) {
        var stops = new ArrayList<String>();
        for (int i = 1; i < visits.size(); i++) {
            if (visits.get(i).equals(visits.getFirst())) {
                break;
            }
            stops.add(visits.get(i));
            if (i + 1 < visits.size() && visits.get(i + 1).equals(visits.get(i - 1))) {
                break;
            }
        }
        return stops;
    }

    private static String time(long tick) {
        var clock = ClockSnapshot.world(tick);
        return String.format(Locale.ROOT, "%02d:%02d", clock.hour(), clock.minute());
    }

    private static String cut(String value) {
        return value.substring(0, Math.min(value.length(), StationTarget.MAX_NAME));
    }

    private static void spell(JsonObject spelled, StationNames names, String station) {
        var spellings = names.of(station);
        if (!spellings.isEmpty()) {
            spelled.add(cut(station), spellings.json());
        }
    }
}
