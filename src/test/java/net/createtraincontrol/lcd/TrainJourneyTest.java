package net.createtraincontrol.lcd;

import com.google.gson.JsonObject;
import net.createtraincontrol.lcd.train.TrainJourney;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TrainJourneyTest {
    @Test
    void observesRealDeparturesAndArrivalsWithoutInventingAnArrivalOnLoadOrRename() {
        TrainJourney journey = new TrainJourney();
        journey.observe(station("central", "Central"), 100);
        journey.observe(station("central", "New Central"), 101);
        assertNull(journey.arrival);
        assertNull(journey.departure);
        journey.observe(null, 120);
        assertEquals("New Central", journey.departure.getAsJsonObject("station").get("name").getAsString());
        assertEquals(120, journey.departure.get("gameTick").getAsLong());
        journey.observe(null, 140);
        journey.observe(station("foundry", "Foundry"), 200);
        assertEquals(2, journey.arrival.get("sequence").getAsLong());
        journey.observe(station("foundry", "Foundry"), 220);
        assertEquals(200, journey.arrival.get("gameTick").getAsLong());
    }

    private static JsonObject station(String id, String name) {
        JsonObject station = new JsonObject();
        station.addProperty("id", id);
        station.addProperty("name", name);
        return station;
    }
}
