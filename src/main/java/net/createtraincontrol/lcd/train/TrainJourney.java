package net.createtraincontrol.lcd.train;

import com.google.gson.JsonObject;

import java.util.Objects;

public final class TrainJourney {
    private boolean initialized;
    private JsonObject current;
    private long sequence;
    public JsonObject arrival;
    public JsonObject departure;

    public void observe(JsonObject station, long tick) {
        if (initialized && !Objects.equals(current == null ? null : current.get("id"), station == null ? null : station.get("id"))) {
            if (current != null) departure = event(current, tick);
            if (station != null) arrival = event(station, tick);
        }
        initialized = true;
        current = station;
    }

    private JsonObject event(JsonObject station, long tick) {
        JsonObject event = new JsonObject();
        event.addProperty("sequence", ++sequence);
        event.addProperty("gameTick", tick);
        event.add("station", station);
        return event;
    }
}
