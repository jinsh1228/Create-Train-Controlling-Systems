package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;

import net.createtraincontrol.lcd.*;
import net.createfrontier.CreateFrontier;
import net.createfrontier.registry.FSBlocks;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.destination.ChangeTitleInstruction;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.schedule.destination.ScheduleInstruction;
import de.mrjulsen.crn.api.core.StopVisitState;
import de.mrjulsen.crn.api.core.ref.LineRef;
import de.mrjulsen.crn.api.core.ref.StationRef;
import de.mrjulsen.crn.api.core.ref.TrainCategoryRef;
import de.mrjulsen.crn.api.core.snapshot.BoardEntry;
import de.mrjulsen.crn.core.timing.StopTimes;
import de.mrjulsen.crn.core.train.ServiceState;
import net.createtraincontrol.lcd.train.DirectionInstruction;
import net.createtraincontrol.lcd.train.ScheduleSigns;
import net.createtraincontrol.lcd.train.StationBoards;
import net.createtraincontrol.lcd.train.StationTarget;
import de.mrjulsen.crn.api.core.RailwayBackendApi;
import de.mrjulsen.crn.core.TrainManager;
import de.mrjulsen.crn.data.schedule.instruction.TravelSectionInstruction;
import de.mrjulsen.crn.data.settings.GlobalSettings;
import de.mrjulsen.mcdragonlib.util.DLColor;
import de.mrjulsen.mcdragonlib.util.time.DLTime;
import de.mrjulsen.mcdragonlib.util.time.TimeContext;
import de.mrjulsen.mcdragonlib.util.time.VanillaTimeSystem;
import de.mrjulsen.mcdragonlib.util.time.format.TimeFormat24Hours;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.createtraincontrol.lcd.compat.RailwaysNavigator;
import net.createtraincontrol.lcd.train.StationDoors;
import net.createtraincontrol.lcd.train.StationNames;
import net.createtraincontrol.lcd.train.TrainJourney;
import net.createtraincontrol.lcd.train.TrainSnapshot;

import java.util.List;
import java.util.UUID;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TrainLcdNavigatorGameTests {
    @GameTest(template = "test_empty")
    public static void clockMatchesNavigatorsTimeBaseAndFormatter(GameTestHelper helper) {
        var level = helper.getLevel().getServer().overworld();
        long previous = level.getDayTime();
        try {
            for (long dayTime : new long[]{0, 6000, 18000, 23999, 48000}) {
                level.setDayTime(dayTime);
                var clock = RailwaysNavigator.clock();
                helper.assertTrue(clock != null && clock.source().equals("createrailwaysnavigator"), "Must use Navigator when installed");
                helper.assertTrue(clock.navigatorTicks() == RailwayBackendApi.getCurrentTime(), "Must preserve Navigator's time base");
                String expected = DLTime.fromGameTicks(clock.navigatorTicks(), VanillaTimeSystem.INSTANCE)
                        .format(TimeFormat24Hours.INSTANCE, TimeContext.INGAME, DLTime.defaultTimeSystem());
                String actual = String.format(java.util.Locale.ROOT, "%02d:%02d", clock.hour(), clock.minute());
                helper.assertTrue(actual.equals(expected), "Clock must agree with Navigator: " + actual + " / " + expected);
                helper.assertTrue(clock.second() >= 0 && clock.second() < 60, "Seconds must be in range");
            }
        } finally {
            level.setDayTime(previous);
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void readsCurrentCategoryAndFollowsSectionAndNameChanges(GameTestHelper helper) {
        helper.assertTrue(RailwayBackendApi.isActive(), "Navigator backend must be running");
        var train = new Train(UUID.randomUUID(), UUID.randomUUID(), new TrackGraph(), List.of(), List.of(), false, 0);
        var schedule = new Schedule();
        var settings = GlobalSettings.getInstance();
        String[] names = {"普通", "快速", "急行", "特急"};
        for (String name : names) {
            var category = settings.createOrGetTrainCategory(name);
            category.setColor(DLColor.fromInt(0xff123456));
            var section = new TravelSectionInstruction();
            section.getData().putUUID("TrainCategory", category.getId());
            section.getData().putBoolean("Usable", true);
            schedule.entries.add(new ScheduleEntry(section, List.of()));
            var destination = new DestinationInstruction();
            destination.getData().putString("Text", "Category test " + name);
            schedule.entries.add(new ScheduleEntry(destination, List.of()));
        }
        schedule.entries.add(new ScheduleEntry(new TravelSectionInstruction(), List.of()));
        var unassigned = new DestinationInstruction();
        unassigned.getData().putString("Text", "Category test unassigned");
        schedule.entries.add(new ScheduleEntry(unassigned, List.of()));
        train.runtime.setSchedule(schedule, false);
        train.runtime.currentEntry = 1;
        Create.RAILWAYS.trains.put(train.id, train);
        try {
            var manager = TrainManager.getInstance();
            manager.synchronizeWithWorld();
            var tracked = manager.getTrain(train.id).orElseThrow();
            tracked.prepareFullUpdate(0);
            for (int index = 0; index < names.length; index++) {
                train.runtime.currentEntry = index * 2 + 1;
                var snapshot = TrainSnapshot.create(train, new TrainJourney(), 0, new StationDoors(), new StationNames());
                var service = snapshot.getAsJsonObject("service");
                helper.assertTrue(service != null, "Navigator category must reach TrainLCD");
                helper.assertTrue(service.get("name").getAsString().equals(names[index]), "Category must follow the active section");
                helper.assertTrue(service.get("color").getAsString().equals("#123456ff"), "ARGB must become a CSS RGBA color");
                helper.assertTrue(service.get("id").getAsString().equals(settings.getTrainCategoryByName(names[index]).orElseThrow().getId().toString()), "Category UUID must be preserved");
            }
            var category = settings.getTrainCategoryByName("特急").orElseThrow();
            category.setName("臨時特急");
            category.setColor(DLColor.TRANSPARENT);
            var renamed = RailwaysNavigator.service(train.id);
            helper.assertTrue(renamed.get("name").getAsString().equals("臨時特急"), "Renames must not remain cached");
            helper.assertTrue(renamed.get("color").isJsonNull(), "Unconfigured color must stay unknown");
            train.runtime.currentEntry = names.length * 2 + 1;
            helper.assertTrue(RailwaysNavigator.service(train.id) == null, "Unassigned categories must not default to a local service");
            helper.assertTrue(RailwaysNavigator.service(UUID.randomUUID()) == null, "Untracked trains must not default to a local service");
        } finally {
            Create.RAILWAYS.trains.remove(train.id);
            TrainManager.getInstance().hardReset(train.id);
        }
        helper.succeed();
    }

    /**
     * A train that leaves station 1 signed for 3 and 4, is signed for 6 and 7 from station 4 on, and changes its
     * destination where it turns back at station 7.
     */
    @GameTest(template = "test_empty")
    public static void scheduleSignsDirectionAndDestinationFromTheStopAfterTheInstruction(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        var schedule = new Schedule();
        schedule.entries.add(new ScheduleEntry(sign(new DirectionInstruction(), "3・4方面ゆき"), List.of()));    // 0
        schedule.entries.add(new ScheduleEntry(sign(new ChangeTitleInstruction(), "Sign 7"), List.of()));       // 1
        for (String stop : new String[] {"Sign 1", "Sign 2", "Sign 3"}) {                                       // 2, 3, 4
            schedule.entries.add(new ScheduleEntry(sign(new DestinationInstruction(), stop), List.of()));
        }
        schedule.entries.add(new ScheduleEntry(sign(new DirectionInstruction(), " 6、7 "), List.of()));          // 5
        for (String stop : new String[] {"Sign 4", "Sign 5", "Sign 6"}) {                                       // 6, 7, 8
            schedule.entries.add(new ScheduleEntry(sign(new DestinationInstruction(), stop), List.of()));
        }
        schedule.entries.add(new ScheduleEntry(sign(new ChangeTitleInstruction(), "Sign 1"), List.of()));       // 9
        schedule.entries.add(new ScheduleEntry(sign(new DirectionInstruction(), ""), List.of()));               // 10
        schedule.entries.add(new ScheduleEntry(sign(new DestinationInstruction(), "Sign 7"), List.of()));       // 11
        schedule.cyclic = true;

        var saved = ScheduleInstruction.fromTag(registries, schedule.entries.get(0).instruction.write(registries));
        helper.assertTrue(saved instanceof DirectionInstruction direction && direction.direction().equals("3・4方面ゆき"),
                "Create must load the direction instruction back from a saved schedule");
        for (int stop : new int[] {2, 3, 4}) {
            helper.assertTrue(ScheduleSigns.at(schedule, stop).equals(new ScheduleSigns.Signs("3・4", "Sign 7")),
                    "Stations 1 to 3 are signed for 3 and 4 without the typed 方面ゆき: " + ScheduleSigns.at(schedule, stop));
        }
        for (int stop : new int[] {6, 7, 8}) {
            helper.assertTrue(ScheduleSigns.at(schedule, stop).equals(new ScheduleSigns.Signs("6、7", "Sign 7")),
                    "From station 4 on the train is signed for 6 and 7: " + ScheduleSigns.at(schedule, stop));
        }
        helper.assertTrue(ScheduleSigns.at(schedule, 11).equals(new ScheduleSigns.Signs(null, "Sign 1")),
                "An empty direction ends the one before it, and the turn-back station takes the new destination");
        helper.assertTrue(ScheduleSigns.at(schedule, 6).directionStations().equals(List.of("6", "7")), "A direction names its stations");

        var train = new Train(UUID.randomUUID(), UUID.randomUUID(), new TrackGraph(), List.of(), List.of(), false, 0);
        train.runtime.setSchedule(schedule, false);
        helper.assertTrue(direction(train, 6, ScheduleRuntime.State.IN_TRANSIT).equals("3・4"), "On the way to station 4 the train is still signed for 3 and 4");
        helper.assertTrue(direction(train, 5, ScheduleRuntime.State.PRE_TRANSIT).equals("3・4"), "The instruction itself being the current entry changes nothing");
        helper.assertTrue(direction(train, 6, ScheduleRuntime.State.POST_TRANSIT).equals("6、7"), "The sign changes on arrival at station 4");
        helper.assertTrue(direction(train, 8, ScheduleRuntime.State.IN_TRANSIT).equals("6、7"), "The sign lasts until the next instruction");
        helper.assertTrue(direction(train, 12, ScheduleRuntime.State.PRE_TRANSIT) == null, "An entry past the end must be read as the last stop");
        helper.assertTrue(direction(train, 2, ScheduleRuntime.State.IN_TRANSIT) == null
                        && ScheduleSigns.of(train.runtime).destination().equals("Sign 1"),
                "A cyclic schedule carries the last signs over to the way back to the first stop");
        schedule.cyclic = false;
        helper.assertTrue(direction(train, 2, ScheduleRuntime.State.IN_TRANSIT).equals("3・4"),
                "Without a stop behind it the train takes the signs of its first stop");
        helper.assertTrue(ScheduleSigns.at(schedule, 2).equals(new ScheduleSigns.Signs("3・4", "Sign 7")), "The first stop keeps what stands before it");
        schedule.entries.subList(0, 2).clear();
        helper.assertTrue(ScheduleSigns.at(schedule, 0).equals(ScheduleSigns.Signs.NONE), "A schedule that does not repeat must not wrap around");
        schedule.cyclic = true;
        helper.assertTrue(ScheduleSigns.at(schedule, 0).equals(new ScheduleSigns.Signs(null, "Sign 1")), "A repeating schedule wraps around");
        train.runtime.currentEntry = 3;
        train.runtime.state = ScheduleRuntime.State.PRE_TRANSIT;
        new DirectionInstruction().start(train.runtime, helper.getLevel());
        helper.assertTrue(train.runtime.currentEntry == 4 && train.runtime.state == ScheduleRuntime.State.PRE_TRANSIT,
                "The instruction must hand over to the next entry at once");

        // Stops are now 0, 1, 2 (stations 1 to 3), 4, 5, 6 (stations 4 to 6) and 9 (station 7), with 「6、7」 at 3.
        var names = new StationNames();
        names.set("Sign 7", new StationNames.Spellings("七番", "", "Seven"));
        names.set("6", new StationNames.Spellings("", "ろく", ""));
        direction(train, 4, ScheduleRuntime.State.POST_TRANSIT);
        Create.RAILWAYS.trains.put(train.id, train);
        try {
            var snapshot = TrainSnapshot.create(train, new TrainJourney(), 0, new StationDoors(), names);
            helper.assertTrue(snapshot.get("direction").getAsString().equals("6、7"), "The train data must carry the direction");
            var spelled = snapshot.getAsJsonObject("stationNames");
            helper.assertTrue(spelled.getAsJsonObject("6").get("kana").getAsString().equals("ろく") && !spelled.has("7"),
                    "A station named in the direction must bring its spellings");
            schedule.entries.add(0, new ScheduleEntry(sign(new ChangeTitleInstruction(), "Sign 7"), List.of()));
            direction(train, 5, ScheduleRuntime.State.POST_TRANSIT);
            var destination = TrainSnapshot.create(train, new TrainJourney(), 0, new StationDoors(), names).getAsJsonObject("destination");
            helper.assertTrue(destination.get("label").getAsString().equals("Sign 7") && destination.get("custom").getAsBoolean()
                            && destination.get("name").getAsString().equals("Sign 7") && destination.get("platform").isJsonNull(),
                    "A destination set in the schedule must reach the train data: " + destination);

            var manager = TrainManager.getInstance();
            manager.synchronizeWithWorld();
            manager.getTrain(train.id).orElseThrow().prepareFullUpdate(0);
            var stops = RailwayBackendApi.getJourney(train.id).orElseThrow().stops().stream().map(stop -> stop.entryIndex()).sorted().toList();
            helper.assertTrue(stops.equals(List.of(1, 2, 3, 5, 6, 7, 10)), "Navigator must number stops by their schedule entry: " + stops);
            // A signal box hidden from the boards that Navigator keeps in as the current stop stays off the boards' journey.
            var journey = RailwayBackendApi.getJourney(train.id).orElseThrow();
            var box = journey.stops().get(2);
            var atBox = new de.mrjulsen.crn.api.core.snapshot.JourneySnapshot(journey.trainId(), journey.trainName(), journey.line(),
                    journey.cyclic(), journey.totalDuration(), journey.stops(), journey.sections(), 2, journey.currentSectionIndex());
            helper.assertTrue(StationBoards.shown(atBox) == atBox, "A current stop the boards show must stay");
            var settings = de.mrjulsen.crn.data.settings.GlobalSettings.getInstance();
            // blacklistStation only takes names of stations in the world
            var blacklist = stationBlacklist(settings);
            blacklist.add(box.station().name());
            try {
                var shown = StationBoards.shown(atBox);
                helper.assertTrue(shown.stops().size() == journey.stops().size() - 1 && shown.currentStopIndex() == -1
                        && shown.stops().stream().noneMatch(stop -> stop.stopIndex() == box.stopIndex())
                        && shown.sections().stream().allMatch(section -> section.stops().stream().noneMatch(stop -> stop.stopIndex() == box.stopIndex())),
                        "A hidden current stop must leave the boards' journey and its section: " + shown.stops());
            } finally {
                blacklist.remove(box.station().name());
            }
            var station = new StationRef("Sign 4", "Sign 4", UUID.randomUUID(), new de.mrjulsen.crn.data.settings.StationTag.StationInfo("1"));
            var category = new TrainCategoryRef(UUID.randomUUID(), "普通", DLColor.fromInt(0xff123456));
            var entries = new java.util.ArrayList<BoardEntry>();
            for (int stop : new int[] {5, 10, 4}) {
                entries.add(new BoardEntry(train.id, UUID.randomUUID(), "Train", 2, LineRef.NONE, category, LineRef.NONE,
                        category, station, station, StationRef.NONE, "Navigator's text", StationRef.NONE,
                        new StopTimes(0, 6000 + stop, 6000 + stop), new StopTimes(9000, 10000 + stop, 10000 + stop), ServiceState.IN_SERVICE,
                        StopVisitState.UPCOMING, stop, 0, false, false, false, List.of(), List.of()));
                var row = StationBoards.snapshot(new StationTarget("name", "Sign 4", "1"), "Sign 4", 0, "ok", entries.subList(entries.size() - 1, entries.size()), names)
                        .getAsJsonArray("entries").get(0).getAsJsonObject();
                String shown = row.get("destination").getAsString() + " / " + (row.get("direction").isJsonNull() ? null : row.get("direction").getAsString());
                String expected = stop == 5 ? "Sign 7 / 6、7" : stop == 10 ? "Sign 1 / null" : "Navigator's text / null";
                helper.assertTrue(shown.equals(expected), "A departure must be signed as its stop is, and an entry that is no stop left alone: " + shown);
            }
            var board = StationBoards.snapshot(new StationTarget("name", "Sign 4", "1"), "Sign 4", 0, "ok", entries.subList(0, 1), names);
            helper.assertTrue(board.getAsJsonObject("stationNames").getAsJsonObject("Sign 7").get("en").getAsString().equals("Seven")
                            && board.getAsJsonObject("stationNames").has("6"),
                    "A board must spell a destination and a direction typed as station names");
        } finally {
            Create.RAILWAYS.trains.remove(train.id);
            TrainManager.getInstance().hardReset(train.id);
        }
        helper.succeed();
    }

    private static <T extends ScheduleInstruction> T sign(T instruction, String text) {
        instruction.getData().putString("Text", text);
        return instruction;
    }

    private static String direction(Train train, int entry, ScheduleRuntime.State state) {
        train.runtime.currentEntry = entry;
        train.runtime.state = state;
        return ScheduleSigns.of(train.runtime).direction();
    }

    @SuppressWarnings("unchecked")
    private static java.util.Set<String> stationBlacklist(de.mrjulsen.crn.data.settings.GlobalSettings settings) {
        try {
            var field = de.mrjulsen.crn.data.settings.GlobalSettings.class.getDeclaredField("stationBlacklist");
            field.setAccessible(true);
            return (java.util.Set<String>) field.get(settings);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }
}
