package net.createtraincontrol.gametest;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import com.simibubi.create.Create;
import com.simibubi.create.api.behaviour.display.DisplaySource;
import com.simibubi.create.content.trains.display.GlobalTrainDisplayData;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation.DiscoveredLocation;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.track.TrackMaterial;

import net.createmod.catnip.data.Couple;
import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.compat.Mods;
import net.createtraincontrol.lcd.train.StationNames;
import net.createtraincontrol.lcd.train.StationTarget;
import net.createtraincontrol.lcd.train.TimetableBoards;
import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTDisplays;
import net.createtraincontrol.registry.CTItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** What has to hold with every set of optional mods; run with and without -Pstandalone. */
@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class OptionalModsGameTests {
    @GameTest(template = "test_empty")
    public static void everyItemCanBeMade(GameTestHelper h) {
        var level = h.getLevel();
        var crafted = new HashSet<String>();
        for (var holder : level.getRecipeManager().getRecipes()) {
            if (!holder.id().getNamespace().equals(CreateTrainControl.MOD_ID)) {
                continue;
            }
            for (var ingredient : holder.value().getIngredients()) {
                h.assertTrue(ingredient.isEmpty() || !ingredient.hasNoItems(), "Every ingredient exists in " + holder.id());
            }
            String result = BuiltInRegistries.ITEM.getKey(holder.value().getResultItem(level.registryAccess()).getItem()).getPath();
            // The ore, the raw silicon and the furnaces are different ways to the same material.
            h.assertTrue(crafted.add(result) || List.of("silicon", "raw_silicon").contains(result), "One recipe makes each item: " + result);
        }
        for (var item : CTItems.all()) {
            String name = BuiltInRegistries.ITEM.getKey(item.get().asItem()).getPath();
            // the speakers and what is made from them come from Create: Media Systems' speaker
            boolean speaker = List.of("train_speaker", "platform_speaker").contains(name);
            boolean dispatch = name.equals("rail_dispatch_computer");
            h.assertTrue(crafted.contains(name) || name.endsWith("silicon_ore") || speaker && !Mods.loaded("create_media_systems")
                || dispatch && !Mods.NAVIGATOR, "No recipe makes " + name);
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void integrationsFollowTheModsPresent(GameTestHelper h) {
        h.assertTrue(!net.neoforged.fml.ModList.get().isLoaded("create_frontier_science") || CTBlocks.SERVER_RACK.getId().getNamespace().equals(CreateTrainControl.MOD_ID),
            "The control computer is this mod's own");
        for (var type : List.of(CTBlocks.TRAIN_MONITOR_ENTITY.get(), CTBlocks.UNDERFLOOR_ENTITY.get())) {
            var sources = DisplaySource.BY_BLOCK_ENTITY.get(type);
            h.assertTrue(sources.size() == 1 && sources.contains(CTDisplays.TRAIN_READINGS.get()),
                "One display source reads the train instruments, whichever mods are present");
        }
        for (String id : List.of("create:train", "create:display_link")) {
            h.assertTrue(h.getLevel().getServer().getAdvancements().get(net.minecraft.resources.ResourceLocation.parse(id)) != null,
                "Our advancements hang on " + id);
        }
        for (String id : List.of("vvvf", "ats", "train_lcd")) {
            h.assertTrue(h.getLevel().getServer().getAdvancements().tree().get(CreateTrainControl.location(id)) != null, id + " is in the tree");
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void createTimetableFillsTheDepartureBoard(GameTestHelper h) {
        String here = "CTCS Timetable " + UUID.randomUUID();
        var graph = new TrackGraph();
        var origin = Vec3.atCenterOf(h.absolutePos(new BlockPos(1, 2, 0)));
        var first = new DiscoveredLocation(h.getLevel(), origin).withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        var last = new DiscoveredLocation(h.getLevel(), origin.add(0, 0, 10)).withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        graph.createNodeIfAbsent(first);
        graph.createNodeIfAbsent(last);
        graph.connectNodes(h.getLevel(), first, last, null);
        var station = EdgePointType.STATION.create();
        station.setId(UUID.randomUUID());
        station.name = here;
        station.setLocation(Couple.create(first, last), 2);
        graph.addPoint(EdgePointType.STATION, station);

        var train = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState()).train();
        var schedule = new Schedule();
        for (String stop : List.of(here, "Middle", "Far End", "Middle")) {
            var entry = new ScheduleEntry();
            var instruction = new DestinationInstruction();
            instruction.getData().putString("Text", stop);
            entry.instruction = instruction;
            schedule.entries.add(entry);
        }
        schedule.cyclic = true;
        train.runtime.setSchedule(schedule, false);
        var names = new StationNames();
        names.set("Far End", new StationNames.Spellings("終点", "しゅうてん", "Far End"));
        Create.RAILWAYS.trackNetworks.put(graph.id, graph);
        try {
            GlobalTrainDisplayData.statusByDestination.put(here, List.of(
                new GlobalTrainDisplayData.TrainDeparturePrediction(train, 1500, Component.literal(""), here),
                new GlobalTrainDisplayData.TrainDeparturePrediction(train, 500, Component.literal(""), here)));
            var board = TimetableBoards.load(new StationTarget("name", here), names, 6000);
            var rows = board.getAsJsonArray("entries");
            h.assertTrue(board.get("status").getAsString().equals("ok") && rows.size() == 1, "A train is listed once, for its next call: " + board);
            var row = rows.get(0).getAsJsonObject();
            h.assertTrue(row.get("departureTime").getAsString().equals("12:30") && row.get("departureTick").getAsLong() == 6500,
                "500 ticks after noon is half past twelve: " + row);
            h.assertTrue(row.get("destination").getAsString().equals("Far End") && row.getAsJsonArray("via").toString().equals("[\"Middle\",\"Far End\"]"),
                "A train turning back is bound for where it turns: " + row);
            h.assertTrue(board.getAsJsonObject("stationNames").has("Far End"), "The destination carries its spellings");
            h.assertTrue(TimetableBoards.load(new StationTarget("name", here + "?"), names, 0).get("status").getAsString().equals("missing"),
                "An unknown station is reported");
        } finally {
            Create.RAILWAYS.trackNetworks.remove(graph.id);
            GlobalTrainDisplayData.statusByDestination.remove(here);
        }
        h.succeed();
    }
}
