package net.createtraincontrol.lcd.train;

import com.google.gson.JsonObject;
import com.simibubi.create.Create;
import com.simibubi.create.content.decoration.slidingDoor.DoorControl;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

public final class StationDoors extends SavedData {
    private final Map<UUID, DoorControl> modes = new HashMap<>();
    private final Set<UUID> loaded = new HashSet<>();
    private final Map<TrackGraph, Map<String, GlobalStation>> destinations = new IdentityHashMap<>();

    public static StationDoors get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(StationDoors::new, StationDoors::load), "create_frontier_science_lcd_station_doors");
    }

    public void refresh(MinecraftServer server) {
        Set<UUID> stations = new HashSet<>();
        loaded.clear();
        destinations.clear();
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var station : graph.getPoints(EdgePointType.STATION)) {
                stations.add(station.id);
                if (station.getBlockEntityDimension() == null || station.getBlockEntityPos() == null) continue;
                var level = server.getLevel(station.getBlockEntityDimension());
                if (level == null || !level.isLoaded(station.getBlockEntityPos())) continue;
                if (!(level.getBlockEntity(station.getBlockEntityPos()) instanceof StationBlockEntity block)) {
                    if (modes.remove(station.id) != null) setDirty();
                    continue;
                }
                var point = block.edgePoint.getEdgePoint();
                if (point == null || !station.id.equals(point.id)) continue;
                loaded.add(station.id);
                if (modes.put(station.id, block.doorControls.mode) != block.doorControls.mode) setDirty();
            }
        }
        if (modes.keySet().retainAll(stations)) setDirty();
    }

    /** Last known setting. This also works for station blocks in unloaded chunks. */
    public DoorControl mode(UUID station) {
        return modes.get(station);
    }

    public JsonObject at(GlobalStation station, TrackGraph graph) {
        DoorControl mode = station == null ? null : mode(station.id);
        if (mode == null) return null;
        Vec3 direction = Vec3.ZERO;
        if (graph != null && station.edgeLocation != null) {
            var edge = graph.getConnection(station.edgeLocation.map(graph::locateNode));
            if (edge != null && !edge.isInterDimensional() && edge.getLength() > 0) {
                // Create accepts arrival toward edgeLocation.second, including reverse-running trains.
                direction = edge.getDirectionAt(station.position);
            }
        }
        JsonObject result = new JsonObject();
        result.addProperty("mode", mode.name().toLowerCase(Locale.ROOT));
        result.addProperty("side", side(mode, direction));
        result.addProperty("source", loaded.contains(station.id) ? "live" : "cached");
        return result;
    }

    public GlobalStation uniqueStation(TrackGraph graph, DestinationInstruction instruction) {
        if (graph == null) return null;
        var cached = destinations.computeIfAbsent(graph, key -> new HashMap<>());
        String regex = instruction.getFilterForRegex();
        if (cached.containsKey(regex)) return cached.get(regex);
        Pattern filter = Pattern.compile(regex);
        GlobalStation match = null;
        for (var station : graph.getPoints(EdgePointType.STATION)) {
            if (station.assembling || !filter.matcher(station.name).matches()) continue;
            if (match != null) {
                match = null;
                break;
            }
            match = station;
        }
        cached.put(regex, match);
        return match;
    }

    public static String side(DoorControl mode, Vec3 arrivalDirection) {
        if (mode == DoorControl.ALL) return "both";
        if (mode == DoorControl.NONE) return "none";
        Direction facing = Direction.byName(mode.name().toLowerCase(Locale.ROOT));
        double forward = arrivalDirection.x * facing.getStepX() + arrivalDirection.z * facing.getStepZ();
        double left = arrivalDirection.z * facing.getStepX() - arrivalDirection.x * facing.getStepZ();
        if (Math.abs(Math.abs(forward) - Math.abs(left)) < 1e-6) return null;
        return Math.abs(left) > Math.abs(forward) ? left > 0 ? "left" : "right" : forward > 0 ? "front" : "rear";
    }

    public static StationDoors load(CompoundTag tag, HolderLookup.Provider registries) {
        StationDoors data = new StationDoors();
        for (Tag entry : tag.getList("Stations", Tag.TAG_COMPOUND)) {
            CompoundTag station = (CompoundTag) entry;
            if (!station.hasUUID("Id")) continue;
            for (DoorControl mode : DoorControl.values()) {
                if (mode.name().equals(station.getString("Mode"))) data.modes.put(station.getUUID("Id"), mode);
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag stations = new ListTag();
        modes.forEach((id, mode) -> {
            CompoundTag station = new CompoundTag();
            station.putUUID("Id", id);
            station.putString("Mode", mode.name());
            stations.add(station);
        });
        tag.put("Stations", stations);
        return tag;
    }
}
