package net.createtraincontrol.lcd.train;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.condition.ScheduledDelay;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.createtraincontrol.lcd.compat.RailwaysNavigator;
import net.createtraincontrol.lcd.network.TrainDataPayload;
import net.createtraincontrol.train.dispatch.DispatchPlans;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class TrainSnapshot {
    /** Room left in a train payload for what {@link TrainDataServer} adds per carriage. */
    private static final int CARRIAGE_RESERVE = 1024;

    private TrainSnapshot() {}

    public static JsonObject station(GlobalStation station, TrackGraph graph, StationDoors doors) {
        if (station == null) return null;
        JsonObject result = new JsonObject();
        result.addProperty("id", station.id.toString());
        result.addProperty("name", station.name);
        result.addProperty("filter", station.name);
        result.addProperty("resolved", true);
        result.add("doors", doors.at(station, graph));
        return result;
    }

    public static JsonObject create(Train train, TrainJourney journey, long tick, StationDoors doors, StationNames names) {
        var runtime = train.runtime;
        var navigation = train.navigation;
        boolean technical = DispatchPlans.atTechnicalStop(train);
        var current = technical ? null : train.getCurrentStation();
        var next = navigation.destination;
        if (next != null && DispatchPlans.technicalStop(train, runtime.currentEntry)) {
            next = null;
        }
        boolean moving = Math.abs(train.speed) > 0.001;
        boolean stalled = train.speedBeforeStall != null || train.carriageWaitingForChunks != -1;
        boolean departing = journey.departure != null && tick - journey.departure.get("gameTick").getAsLong() < 100;
        String status = train.derailed ? "derailed" : stalled ? "stalled"
                : current != null && !moving ? "at_station"
                : navigation.waitingForSignal != null && !moving ? "waiting_signal"
                : moving && departing ? "departing"
                : moving && next != null && navigation.distanceToDestination < 32 ? "arriving"
                : moving ? "travelling" : "stopped";
        JsonObject result = new JsonObject();
        result.addProperty("id", train.id.toString());
        result.addProperty("name", train.name.getString());
        JsonObject navigator = RailwaysNavigator.train(train.id);
        result.add("service", navigator.get("service"));
        result.add("line", navigator.get("line"));
        var signs = ScheduleSigns.of(runtime);
        var service = net.createtraincontrol.train.dispatch.RailServices.sign(train.id);
        JsonElement destination = navigator.get("destination");
        if (service != null && !service.destination().isEmpty()) {
            if (!(destination instanceof JsonObject known) || !service.destination().equals(known.get("name").getAsString())) {
                var displayed = destination(JsonNull.INSTANCE, service.destination()).getAsJsonObject();
                displayed.addProperty("custom", false);
                destination = displayed;
            }
        } else if (DispatchPlans.stopAt(train, runtime.currentEntry) != null) {
            destination = JsonNull.INSTANCE;
        } else {
            destination = destination(destination, signs.destination());
        }
        result.add("destination", destination);
        result.addProperty("direction", signs.direction());
        result.addProperty("status", status);
        result.addProperty("speedMps", Math.abs(train.speed) * 20);
        result.addProperty("speedKmh", Math.abs(train.speed) * 72);
        result.addProperty("signedSpeedMps", train.speed * 20);
        result.addProperty("targetSpeedMps", Math.abs(train.targetSpeed) * 20);
        result.addProperty("maxSpeedMps", train.maxSpeed() * 20);
        result.addProperty("throttle", train.throttle);
        result.addProperty("reversing", train.currentlyBackwards);
        result.addProperty("derailed", train.derailed);
        result.addProperty("stalled", stalled);
        result.addProperty("automated", runtime.getSchedule() != null && !runtime.paused && !runtime.completed);
        result.addProperty("forwardConductor", train.hasForwardConductor());
        result.addProperty("backwardConductor", train.hasBackwardConductor());
        result.addProperty("carriageCount", train.carriages.size());
        result.addProperty("lengthMeters", train.getTotalLength());
        result.addProperty("playerPassengers", train.countPlayerPassengers());
        result.add("currentStation", station(current, train.graph, doors));
        result.add("nextStation", next == null ? nextScheduledStation(train, doors) : station(next, train.graph, doors));
        result.add("lastArrival", journey.arrival);
        result.add("lastDeparture", journey.departure);
        result.addProperty("distanceMeters", next == null ? null : finiteDistance(navigation.distanceToDestination));
        Double arrival = null;
        String estimateSource = null;
        if (next != null && !train.derailed && !stalled && navigation.waitingForSignal == null) {
            if (runtime.getSchedule() != null && !runtime.getSchedule().entries.isEmpty() && !runtime.paused && train.throttle > 0) {
                for (var prediction : runtime.submitPredictions()) {
                    if (prediction.destination.equals(next.name) && prediction.ticks >= 0) {
                        arrival = prediction.ticks / 20.0;
                        estimateSource = "create";
                        break;
                    }
                }
            }
            if (arrival == null && moving) {
                arrival = navigation.distanceToDestination / (Math.abs(train.speed) * 20);
                estimateSource = "current_speed";
            }
        }
        result.addProperty("arrivalSeconds", arrival == null ? null : finiteDistance(arrival));
        result.addProperty("arrivalEstimateSource", estimateSource);
        result.addProperty("departureSeconds", technical ? null : departureSeconds(runtime));
        JsonObject signals = new JsonObject();
        signals.addProperty("waiting", navigation.waitingForSignal != null);
        signals.addProperty("distanceMeters", navigation.waitingForSignal == null ? null : finiteDistance(navigation.distanceToSignal));
        signals.addProperty("waitSeconds", navigation.ticksWaitingForSignal / 20.0);
        result.add("signal", signals);
        result.add("schedule", schedule(train, doors));
        result.add("stationNames", stationNames(train, journey, current, next, destination, signs, doors, names,
                TrainDataPayload.MAX_LENGTH - CARRIAGE_RESERVE - result.toString().length()));
        return result;
    }

    /**
     * Navigator's destination, signed as {@code title} where the schedule sets one. {@code name} stays the terminus
     * Navigator knows and {@code custom} tells that {@code label} is the schedule's text.
     */
    private static JsonElement destination(JsonElement navigator, String title) {
        if (title == null) {
            return navigator;
        }
        JsonObject result = navigator instanceof JsonObject known ? known.deepCopy() : new JsonObject();
        if (!result.has("name")) {
            result.addProperty("name", title);
            result.add("platform", JsonNull.INSTANCE);
        }
        result.addProperty("label", title);
        result.addProperty("custom", true);
        return result;
    }

    /**
     * The spellings of the stations this snapshot names, keyed by the text the snapshot uses for them: a station's
     * Create name, the filter of a schedule stop that matches exactly one station, or a station name typed as the
     * schedule's destination or direction. Only stations with a spelling
     * are listed, and only as many as fit into {@code budget} characters, so that they never push a train payload over
     * its limit.
     */
    private static JsonObject stationNames(Train train, TrainJourney journey, GlobalStation current, GlobalStation next,
            JsonElement destinationLabel, ScheduleSigns.Signs signs, StationDoors doors, StationNames names, int budget) {
        Map<String, String> stations = new LinkedHashMap<>();
        for (var station : new GlobalStation[] {current, next}) {
            if (station != null) {
                stations.put(station.name, station.name);
            }
        }
        for (JsonObject event : new JsonObject[] {journey.arrival, journey.departure}) {
            if (event != null && event.getAsJsonObject("station").get("name").isJsonPrimitive()) {
                String name = event.getAsJsonObject("station").get("name").getAsString();
                stations.put(name, name);
            }
        }
        if (destinationLabel instanceof JsonObject destination) {
            String name = destination.get("name").getAsString();
            stations.put(name, name);
        }
        if (signs.destination() != null) {
            stations.put(signs.destination(), signs.destination());
        }
        signs.directionStations().forEach(name -> stations.put(name, name));
        var schedule = train.runtime.getSchedule();
        if (schedule != null) {
            for (int index = 0; index < schedule.entries.size(); index++) {
                var instruction = schedule.entries.get(index).instruction;
                if (instruction instanceof DestinationInstruction destination && !DispatchPlans.technicalStop(train, index)) {
                    var station = doors.uniqueStation(train.graph, destination);
                    stations.putIfAbsent(destination.getFilter(), station == null ? destination.getFilter() : station.name);
                }
            }
        }
        JsonObject result = new JsonObject();
        for (var station : stations.entrySet()) {
            var spellings = names.of(station.getValue());
            if (spellings.isEmpty()) {
                continue;
            }
            JsonObject json = spellings.json();
            budget -= new JsonPrimitive(station.getKey()).toString().length() + json.toString().length() + 2;
            if (budget < 0) {
                break;
            }
            result.add(station.getKey(), json);
        }
        return result;
    }

    private static Double finiteDistance(double distance) {
        return Double.isFinite(distance) ? Math.max(0, distance) : null;
    }

    private static JsonObject nextScheduledStation(Train train, StationDoors doors) {
        var runtime = train.runtime;
        var schedule = runtime.getSchedule();
        if (schedule == null || runtime.completed) return null;
        int start = runtime.currentEntry + (runtime.state == ScheduleRuntime.State.POST_TRANSIT ? 1 : 0);
        for (int offset = 0; offset < schedule.entries.size(); offset++) {
            int index = start + offset;
            if (index >= schedule.entries.size() && !schedule.cyclic) break;
            index %= schedule.entries.size();
            if (schedule.entries.get(index).instruction instanceof DestinationInstruction destination && !DispatchPlans.technicalStop(train, index)) {
                JsonObject station = new JsonObject();
                station.addProperty("id", (String) null);
                station.addProperty("name", destination.getFilter().contains("*") ? null : destination.getFilter());
                station.addProperty("filter", destination.getFilter());
                station.addProperty("resolved", false);
                station.add("doors", doors.at(doors.uniqueStation(train.graph, destination), train.graph));
                return station;
            }
        }
        return null;
    }

    private static JsonObject schedule(Train train, StationDoors doors) {
        var runtime = train.runtime;
        var schedule = runtime.getSchedule();
        JsonObject result = new JsonObject();
        result.addProperty("present", schedule != null);
        result.addProperty("paused", runtime.paused);
        result.addProperty("completed", runtime.completed);
        result.addProperty("cyclic", schedule != null && schedule.cyclic);
        result.addProperty("automatic", runtime.isAutoSchedule);
        result.addProperty("state", runtime.state.name().toLowerCase(Locale.ROOT));
        result.addProperty("entryIndex", runtime.currentEntry);
        result.addProperty("title", runtime.currentTitle);
        JsonArray stops = new JsonArray();
        java.util.Map<Integer, Integer> sectionColors = null;
        int count = 0;
        if (schedule != null) {
            for (int index = 0; index < schedule.entries.size(); index++) {
                if (!(schedule.entries.get(index).instruction instanceof DestinationInstruction destination)
                        || DispatchPlans.technicalStop(train, index)) continue;
                count++;
                if (stops.size() >= 64) continue;
                JsonObject stop = new JsonObject();
                stop.addProperty("entryIndex", index);
                stop.addProperty("filter", destination.getFilter());
                Integer outgoingColor = net.createtraincontrol.train.dispatch.RailServices.outgoingColor(train, index);
                if (outgoingColor == null) {
                    if (sectionColors == null) {
                        sectionColors = RailwaysNavigator.sectionColors(train.id);
                    }
                    outgoingColor = sectionColors.get(index);
                }
                stop.addProperty("outgoingColor", outgoingColor == null ? null : String.format(Locale.ROOT, "#%06x", outgoingColor & 0xffffff));
                stop.add("doors", doors.at(doors.uniqueStation(train.graph, destination), train.graph));
                int learned = index < runtime.predictionTicks.size() ? runtime.predictionTicks.get(index) : -1;
                stop.addProperty("learnedTravelSeconds", learned < 0 ? null : learned / 20.0);
                stops.add(stop);
            }
        }
        result.add("stops", stops);
        result.addProperty("totalStops", count);
        result.addProperty("truncated", count > stops.size());
        return result;
    }

    public static Double departureSeconds(ScheduleRuntime runtime) {
        var schedule = runtime.getSchedule();
        if (schedule == null || runtime.paused || runtime.completed || runtime.state != ScheduleRuntime.State.POST_TRANSIT
                || runtime.currentEntry >= schedule.entries.size()) return null;
        var columns = schedule.entries.get(runtime.currentEntry).conditions;
        Double earliest = null;
        for (int column = 0; column < columns.size(); column++) {
            if (column >= runtime.conditionProgress.size() || column >= runtime.conditionContext.size()) continue;
            int progress = runtime.conditionProgress.get(column);
            var conditions = columns.get(column);
            double ticks = 0;
            boolean timed = true;
            for (int row = progress; row < conditions.size(); row++) {
                if (!(conditions.get(row) instanceof ScheduledDelay delay)) {
                    timed = false;
                    break;
                }
                ticks += Math.max(0, delay.totalWaitTicks() - (row == progress ? runtime.conditionContext.get(column).getInt("Time") : 0));
            }
            // Other OR branches can finish earlier; an exact countdown is unavailable in that case.
            if (!timed) return null;
            earliest = earliest == null ? ticks / 20 : Math.min(earliest, ticks / 20);
        }
        return earliest;
    }
}
