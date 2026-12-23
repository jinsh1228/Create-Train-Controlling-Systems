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
    private static final String PREVIOUS = "create_train_controlling_systems";

    /** The mod was create_train_controlling_systems until 0.2.3: every entry of every registry still answers to that id. */
    @GameTest(template = "test_empty")
    public static void everyEntryAnswersToThePreviousModId(GameTestHelper h) {
        int checked = 0;
        for (var registry : net.minecraft.core.registries.BuiltInRegistries.REGISTRY) {
            for (var id : registry.keySet()) {
                if (id.getNamespace().equals(CreateTrainControl.MOD_ID)) {
                    var old = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(PREVIOUS, id.getPath());
                    h.assertTrue(registry.get(old) == registry.get(id), registry.key().location() + " does not know " + old);
                    checked++;
                }
            }
        }
        h.assertTrue(checked > 100, "Only " + checked + " entries were found");
        h.succeed();
    }

    /** What is saved by name outside a registry: schedule steps, track points, screens and the desktop app a board shows. */
    @GameTest(template = "test_empty")
    public static void namesSavedUnderThePreviousModIdStillLoad(GameTestHelper h) {
        var registries = h.getLevel().registryAccess();
        var tag = new CompoundTag();
        tag.putString("Id", PREVIOUS + ":direction");
        tag.put("Data", new CompoundTag());
        h.assertTrue(ScheduleInstruction.fromTag(registries, tag).getId().equals(CreateTrainControl.location("direction")), "The direction step was lost");
        for (var entry : net.createtraincontrol.lcd.ScreenCatalog.ENTRIES) {
            String old = entry.id().replace(CreateTrainControl.MOD_ID + ":", PREVIOUS + ":");
            h.assertTrue(net.createtraincontrol.lcd.TrainScreens.current(old).equals(entry.id()), old + " is not a screen any more");
        }
        for (var app : net.createtraincontrol.displayboard.ComputerApp.values()) {
            String old = app.key().replace(CreateTrainControl.MOD_ID + ":", PREVIOUS + ":");
            h.assertTrue(net.createtraincontrol.displayboard.ComputerApp.byKey(old) == app, old + " is not a desktop app any more");
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void cfsScheduleInstructionsLoadAsThisModsInstructions(GameTestHelper h) {
        var registries = h.getLevel().registryAccess();
        var paths = net.createtraincontrol.compat.Mods.NAVIGATOR ? java.util.List.of("direction", "follow_dispatch", "rail_service_pattern")
            : java.util.List.of("direction");
        for (String path : paths) {
            var tag = new CompoundTag();
            tag.putString("Id", "create_frontier_science:" + path);
            tag.put("Data", new CompoundTag());
            var instruction = ScheduleInstruction.fromTag(registries, tag);
            h.assertTrue(instruction.getId().equals(CreateTrainControl.location(path)), "create_frontier_science:" + path + " loaded as " + instruction.getId());
        }
        h.succeed();
    }

    /** The computers, boards and materials moved here in 0.2.2; chips and clusters carried a CPU design. */
    @GameTest(template = "test_empty")
    public static void cfsComputerItemsLoadAsThisModsItems(GameTestHelper h) {
        var registries = h.getLevel().registryAccess();
        var items = java.util.Map.of("microprocessor", "microprocessor", "cpu_cluster", "cpu_cluster", "metallurgical_silicon", "silicon",
            "me_optical_fiber", "optical_fiber", "lcd_display_board", "lcd_display_board");
        items.forEach((old, now) -> {
            var tag = new CompoundTag();
            tag.putString("id", "create_frontier_science:" + old);
            tag.putInt("count", 3);
            var chip = new CompoundTag();
            chip.put("design", new CompoundTag());
            chip.putBoolean("simple", true);
            var components = new CompoundTag();
            components.put("create_frontier_science:cpu_chip", chip);
            tag.put("components", components);
            var stack = net.minecraft.world.item.ItemStack.parseOptional(registries, tag);
            h.assertTrue(stack.getCount() == 3 && net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem())
                .equals(CreateTrainControl.location(now)), old + " loaded as " + stack);
        });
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
        var previous = tag.copy();
        previous.put(PREVIOUS + ":speed_limit", previous.get("create_frontier_science:speed_limit"));
        previous.remove("create_frontier_science:speed_limit");
        for (var old : java.util.List.of(tag, previous)) {
            var loaded = new EdgePointStorage();
            loaded.read(old, registries, palette);
            var points = loaded.values(CTTrains.SPEED_LIMIT);
            h.assertTrue(points.size() == 1 && points.iterator().next().limit() == 40, "Old speed limit points read: " + points.size());
        }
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
