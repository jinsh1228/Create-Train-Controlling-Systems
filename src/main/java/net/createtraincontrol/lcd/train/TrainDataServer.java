package net.createtraincontrol.lcd.train;

import com.google.gson.JsonObject;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.Contraption;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.createtraincontrol.lcd.block.LcdBlock;
import net.createtraincontrol.lcd.network.TrainDataPayload;
import net.createtraincontrol.train.dispatch.DispatchPlans;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

public final class TrainDataServer {
    private static final Map<UUID, TrainJourney> JOURNEYS = new HashMap<>();
    private static final Map<Contraption, Boolean> DISPLAYS = new WeakHashMap<>();

    private TrainDataServer() {}

    public static void tick(ServerTickEvent.Post event) {
        long tick = event.getServer().overworld().getGameTime();
        StationDoors doors = StationDoors.get(event.getServer());
        StationNames names = StationNames.get(event.getServer());
        JOURNEYS.keySet().retainAll(Create.RAILWAYS.trains.keySet());
        if (tick % 20 == 0) {
            DISPLAYS.clear();
            doors.refresh(event.getServer());
            names.prune();
        }
        for (var train : Create.RAILWAYS.trains.values()) {
            TrainJourney journey = JOURNEYS.computeIfAbsent(train.id, key -> new TrainJourney());
            journey.observe(DispatchPlans.atTechnicalStop(train) ? null
                : TrainSnapshot.station(train.getCurrentStation(), train.graph, doors), tick);
            if (tick % 5 != 0) continue;
            JsonObject snapshot = null;
            for (int index = 0; index < train.carriages.size(); index++) {
                var carriage = train.carriages.get(index);
                for (var dimension : carriage.getPresentDimensions()) {
                    var entity = carriage.getDimensional(dimension).entity.get();
                    if (entity == null || entity.getContraption() == null) continue;
                    if (!DISPLAYS.computeIfAbsent(entity.getContraption(), contraption -> contraption.getBlocks().values().stream()
                            .anyMatch(block -> block.state().getBlock() instanceof LcdBlock))) continue;
                    if (snapshot == null) snapshot = TrainSnapshot.create(train, journey, tick, doors, names);
                    JsonObject data = snapshot.deepCopy();
                    JsonObject car = new JsonObject();
                    car.addProperty("index", index);
                    car.addProperty("number", index + 1);
                    car.addProperty("passengers", entity.getPassengers().size());
                    car.addProperty("x", entity.getX());
                    car.addProperty("y", entity.getY());
                    car.addProperty("z", entity.getZ());
                    car.addProperty("dimension", dimension.location().toString());
                    data.add("carriage", car);
                    data.addProperty("gameTick", tick);
                    data.addProperty("dayTime", entity.level().getDayTime());
                    data.addProperty("tickRate", event.getServer().tickRateManager().tickrate());
                    String json = data.toString();
                    if (json.length() <= TrainDataPayload.MAX_LENGTH) {
                        PacketDistributor.sendToPlayersTrackingEntity(entity, new TrainDataPayload(entity.getId(), json));
                    }
                }
            }
        }
    }

    public static void stopped(ServerStoppedEvent event) {
        JOURNEYS.clear();
        DISPLAYS.clear();
    }
}
