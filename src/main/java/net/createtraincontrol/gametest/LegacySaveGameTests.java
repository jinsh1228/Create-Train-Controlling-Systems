package net.createtraincontrol.gametest;

import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.EdgePointStorage;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.schedule.destination.ScheduleInstruction;
import java.util.UUID;
import net.createmod.catnip.data.Couple;
import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTTrains;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Saves from CFS 0.23.x name this mod's schedule instructions and track points by CFS ids. */
@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class LegacySaveGameTests {
    @GameTest(template = "test_empty")
    public static void cfsScheduleInstructionsLoadAsThisModsInstructions(GameTestHelper h) {
        var registries = h.getLevel().registryAccess();
        for (String path : java.util.List.of("direction", "follow_dispatch", "rail_service_pattern")) {
            var tag = new CompoundTag();
            tag.putString("Id", "create_frontier_science:" + path);
            tag.put("Data", new CompoundTag());
            var instruction = ScheduleInstruction.fromTag(registries, tag);
            h.assertTrue(instruction.getId().equals(CreateTrainControl.location(path)), "create_frontier_science:" + path + " loaded as " + instruction.getId());
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void cfsSpeedLimitPointsLoadFromOldTrackGraphs(GameTestHelper h) {
        var registries = h.getLevel().registryAccess();
        var point = CTTrains.SPEED_LIMIT.create();
        point.setId(UUID.randomUUID());
        point.limit(40);
        point.setLocation(Couple.create(new TrackNodeLocation(Vec3.ZERO).in(h.getLevel()), new TrackNodeLocation(new Vec3(8, 0, 0)).in(h.getLevel())), 2);
        point.blockEntityPos = BlockPos.ZERO;
        point.blockEntityDimension = h.getLevel().dimension();
        var saved = new EdgePointStorage();
        saved.put(CTTrains.SPEED_LIMIT, point);
        var palette = new DimensionPalette();
        var tag = saved.write(registries, palette);
        tag.put("create_frontier_science:speed_limit", tag.get(CTTrains.SPEED_LIMIT.getId().toString()));
        tag.remove(CTTrains.SPEED_LIMIT.getId().toString());
        var loaded = new EdgePointStorage();
        loaded.read(tag, registries, palette);
        var points = loaded.values(CTTrains.SPEED_LIMIT);
        h.assertTrue(points.size() == 1 && points.iterator().next().limit() == 40, "Old speed limit points read: " + points.size());
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void cfsSpeedLimitSignsStayOnTheirTrackEdges(GameTestHelper h) throws Exception {
        var registries = h.getLevel().registryAccess();
        var graph = new com.simibubi.create.content.trains.graph.TrackGraph();
        Vec3 origin = Vec3.atCenterOf(h.absolutePos(new BlockPos(1, 2, 1)));
        var a = new TrackNodeLocation.DiscoveredLocation(h.getLevel(), origin).withNormal(new Vec3(0, 1, 0))
            .materialA(com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE);
        var b = new TrackNodeLocation.DiscoveredLocation(h.getLevel(), origin.add(16, 0, 0)).withNormal(new Vec3(0, 1, 0))
            .materialA(com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE);
        graph.createNodeIfAbsent(a);
        graph.createNodeIfAbsent(b);
        graph.connectNodes(h.getLevel(), a, b, null);
        var point = CTTrains.SPEED_LIMIT.create();
        point.setId(UUID.randomUUID());
        point.limit(25);
        point.setLocation(Couple.create(a, b), 4);
        point.blockEntityPos = BlockPos.ZERO;
        point.blockEntityDimension = h.getLevel().dimension();
        graph.addPoint(CTTrains.SPEED_LIMIT, point);
        var palette = new DimensionPalette();
        // A world saved by CFS names the type with its own id, both in the graph's point list and on each edge.
        String snbt = graph.write(registries, palette).toString()
            .replace(CTTrains.SPEED_LIMIT.getId().toString(), "create_frontier_science:speed_limit");
        var loaded = com.simibubi.create.content.trains.graph.TrackGraph.read(net.minecraft.nbt.TagParser.parseTag(snbt), registries, palette);
        var na = loaded.locateNode(a);
        var nb = loaded.locateNode(b);
        for (var edge : java.util.List.of(loaded.getConnectionsFrom(na).get(nb), loaded.getConnectionsFrom(nb).get(na))) {
            var on = edge.getEdgeData().getPoints().stream().filter(p -> p instanceof net.createtraincontrol.train.SpeedLimitPoint).toList();
            h.assertTrue(on.size() == 1 && ((net.createtraincontrol.train.SpeedLimitPoint) on.getFirst()).limit() == 25,
                "A CFS-era sign is listed on its edge, where passing trains and ATS look for it: " + on.size());
        }
        h.succeed();
    }
}
