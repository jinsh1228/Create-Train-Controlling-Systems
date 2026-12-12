package net.createtraincontrol.lcd;

import com.simibubi.create.content.decoration.slidingDoor.DoorControl;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.track.TrackMaterial;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.createtraincontrol.lcd.train.StationDoors;
import net.createtraincontrol.lcd.train.TrainSnapshot;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class StationDoorsTest {
    @Test
    void convertsWorldDirectionsRelativeToArrivalWithoutGuessingAmbiguousAngles() {
        for (Direction forward : Direction.Plane.HORIZONTAL) {
            Vec3 vector = Vec3.atLowerCornerOf(forward.getNormal());
            assertEquals("left", StationDoors.side(mode(forward.getCounterClockWise()), vector));
            assertEquals("right", StationDoors.side(mode(forward.getClockWise()), vector));
            assertEquals("front", StationDoors.side(mode(forward), vector));
            assertEquals("rear", StationDoors.side(mode(forward.getOpposite()), vector));
        }
        assertEquals("both", StationDoors.side(DoorControl.ALL, Vec3.ZERO));
        assertEquals("none", StationDoors.side(DoorControl.NONE, Vec3.ZERO));
        assertNull(StationDoors.side(DoorControl.NORTH, Vec3.ZERO));
        assertNull(StationDoors.side(DoorControl.NORTH, new Vec3(1, 0, 1)));
        assertEquals("left", StationDoors.side(DoorControl.NORTH, new Vec3(1, 0, .2).normalize()));
    }

    @Test
    void persistsSettingsAndUsesTheStationEdgeInsteadOfTheTrainsCurrentHeading() {
        TrackGraph graph = graph();
        GlobalStation station = station(graph, "Central", 10);
        StationDoors doors = saved(station, "NORTH");
        var result = TrainSnapshot.station(station, graph, doors).getAsJsonObject("doors");
        assertEquals("north", result.get("mode").getAsString());
        assertEquals("left", result.get("side").getAsString());
        assertEquals("cached", result.get("source").getAsString());
        StationDoors restored = StationDoors.load(doors.save(new CompoundTag(), null), null);
        assertEquals(result, restored.at(station, graph));
        station.edgeLocation = station.edgeLocation.swap();
        station.position = 90;
        assertEquals("right", restored.at(station, graph).get("side").getAsString());
        assertTrue(restored.at(station, null).get("side").isJsonNull());
        assertNull(new StationDoors().at(station, graph));
        assertNull(saved(station, "INVALID").at(station, graph));
    }

    @Test
    void onlySuppliesPlannedStopInformationForOneMatchingStation() {
        TrackGraph graph = graph();
        GlobalStation central = station(graph, "Central", 10);
        station(graph, "Harbour", 40);
        StationDoors doors = new StationDoors();
        assertSame(central, doors.uniqueStation(graph, instruction("Central")));
        assertSame(central, doors.uniqueStation(graph, instruction("Cen*")));
        assertNull(doors.uniqueStation(graph, instruction("*")));
        assertNull(doors.uniqueStation(graph, instruction("Missing")));
        station(graph, "Central", 70);
        assertNull(new StationDoors().uniqueStation(graph, instruction("Central")));
        assertNull(doors.uniqueStation(null, instruction("Central")));
    }

    private static DoorControl mode(Direction direction) {
        return DoorControl.valueOf(direction.name());
    }

    private static DestinationInstruction instruction(String filter) {
        var instruction = new DestinationInstruction();
        instruction.getData().putString("Text", filter);
        return instruction;
    }

    private static StationDoors saved(GlobalStation station, String mode) {
        CompoundTag tag = new CompoundTag();
        CompoundTag entry = new CompoundTag();
        entry.putUUID("Id", station.id);
        entry.putString("Mode", mode);
        ListTag entries = new ListTag();
        entries.add(entry);
        tag.put("Stations", entries);
        return StationDoors.load(tag, null);
    }

    private static TrackGraph graph() {
        TrackGraph graph = new TrackGraph();
        var first = new TrackNodeLocation(0, 0, 0).in(Level.OVERWORLD);
        var second = new TrackNodeLocation(100, 0, 0).in(Level.OVERWORLD);
        graph.loadNode(first, 1, new Vec3(0, 1, 0));
        graph.loadNode(second, 2, new Vec3(0, 1, 0));
        var a = graph.locateNode(first);
        var b = graph.locateNode(second);
        graph.putConnection(a, b, new TrackEdge(a, b, null, TrackMaterial.ANDESITE));
        graph.putConnection(b, a, new TrackEdge(b, a, null, TrackMaterial.ANDESITE));
        return graph;
    }

    private static GlobalStation station(TrackGraph graph, String name, double position) {
        GlobalStation station = EdgePointType.STATION.create();
        station.id = UUID.randomUUID();
        station.name = name;
        var nodes = Couple.create(new TrackNodeLocation(0, 0, 0).in(Level.OVERWORLD), new TrackNodeLocation(100, 0, 0).in(Level.OVERWORLD));
        station.setLocation(nodes, position);
        graph.addPoint(EdgePointType.STATION, station);
        return station;
    }
}
