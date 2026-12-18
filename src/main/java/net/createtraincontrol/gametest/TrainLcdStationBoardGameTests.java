package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;

import net.createtraincontrol.lcd.train.*;
import net.createfrontier.CreateFrontier;
import net.createfrontier.registry.FSBlocks;

import de.mrjulsen.crn.api.core.StopVisitState;
import de.mrjulsen.crn.api.core.ref.LineRef;
import de.mrjulsen.crn.api.core.ref.StationRef;
import de.mrjulsen.crn.api.core.ref.TrainCategoryRef;
import de.mrjulsen.crn.api.core.snapshot.BoardEntry;
import de.mrjulsen.crn.core.timing.StopTimes;
import de.mrjulsen.crn.core.train.ServiceState;
import de.mrjulsen.crn.data.settings.StationTag;
import de.mrjulsen.mcdragonlib.util.DLColor;
import de.mrjulsen.mcdragonlib.util.time.DLTime;
import de.mrjulsen.mcdragonlib.util.time.TimeContext;
import de.mrjulsen.mcdragonlib.util.time.VanillaTimeSystem;
import de.mrjulsen.mcdragonlib.util.time.format.TimeFormat24Hours;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.createtraincontrol.lcd.network.StationPayloads;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TrainLcdStationBoardGameTests {
    @GameTest(template = "test_empty")
    public static void exposesNavigatorTimesPlatformsAndKnownCancellationWithoutInventingMissingData(GameTestHelper helper) {
        var station = new StationRef("Central 1", "Central", UUID.randomUUID(), new StationTag.StationInfo("1"));
        var category = new TrainCategoryRef(UUID.randomUUID(), "快速", DLColor.fromInt(0xff123456));
        var entry = entry(station, category, "Train", "Harbour", ServiceState.DISRUPTED,
                new StopTimes(0, 6000, 6000));
        var target = new StationTarget("name", "Central 1", "1");
        var names = new StationNames();
        names.set("Central 1", new StationNames.Spellings("中央", "ちゅうおう", "Central"));
        names.set("Foundry", new StationNames.Spellings("", "", "Foundry Works"));
        var data = StationBoards.snapshot(target, "Central 1", 100, "ok", List.of(entry), names);
        helper.assertTrue(data.getAsJsonObject("stationNames").getAsJsonObject("Central 1").get("kana").getAsString().equals("ちゅうおう")
                        && data.getAsJsonObject("stationNames").size() == 1,
                "The board's own station must carry its spellings; a destination Navigator cannot name gets none");
        var row = data.getAsJsonArray("entries").get(0).getAsJsonObject();
        helper.assertTrue(data.get("now").getAsLong() == 100 && data.get("status").getAsString().equals("ok"), "Must retain the Navigator time base and board status");
        helper.assertTrue(row.get("platform").getAsString().equals("1") && row.get("destination").getAsString().equals("Harbour"), "Must expose the selected call's platform and destination");
        helper.assertTrue(row.get("service").getAsString().equals("快速") && row.get("serviceColor").getAsString().equals("#123456ff"), "Must use the call's departure category and CSS color");
        helper.assertTrue(row.get("cancelled").getAsBoolean() && row.get("delayed").getAsBoolean(), "Known cancellations and departure delays must reach the board");
        String expected = DLTime.fromGameTicks(10000, VanillaTimeSystem.INSTANCE)
                .format(TimeFormat24Hours.INSTANCE, TimeContext.INGAME, DLTime.defaultTimeSystem());
        helper.assertTrue(row.get("departureTime").getAsString().equals(expected), "Departure time must use Navigator's formatter/time system");
        helper.assertTrue(row.get("carriages").getAsInt() == 2, "Must expose Navigator's carriage count");
        helper.assertTrue(row.get("line").isJsonNull() && row.getAsJsonArray("via").isEmpty(), "Unknown lines and stopovers must stay empty");
        helper.assertTrue(row.get("approach").isJsonNull(), "A train Navigator does not track must not get an invented position");
        var line = new LineRef(UUID.randomUUID(), "京浜東北線", DLColor.fromInt(0xff00b2e5));
        var lined = new BoardEntry(UUID.randomUUID(), UUID.randomUUID(), "Train", 10, line, category, line, category, station, station,
                StationRef.NONE, "Harbour", StationRef.NONE, StopTimes.UNKNOWN, new StopTimes(9000, 10000, 10000), ServiceState.IN_SERVICE,
                StopVisitState.UPCOMING, 1, 0, false, false, false,
                List.of(StationRef.of("Foundry"), StationRef.NONE, StationRef.of("Harbour")), List.of());
        var linedBoard = StationBoards.snapshot(target, "Central 1", 100, "ok", List.of(lined), names);
        var linedRow = linedBoard.getAsJsonArray("entries").get(0).getAsJsonObject();
        var foundry = linedBoard.getAsJsonObject("stationNames").getAsJsonObject("Foundry");
        helper.assertTrue(foundry.get("en").getAsString().equals("Foundry Works") && foundry.get("kanji").isJsonNull()
                        && !linedBoard.getAsJsonObject("stationNames").has("Harbour"),
                "Later stops must carry the spellings entered for them, and only those");
        helper.assertTrue(linedRow.getAsJsonObject("line").get("name").getAsString().equals("京浜東北線")
                        && linedRow.getAsJsonObject("line").get("color").getAsString().equals("#00b2e5ff"),
                "Must expose the departure's Navigator line name and CSS color");
        helper.assertTrue(linedRow.get("carriages").getAsInt() == 10 && linedRow.getAsJsonArray("via").size() == 2
                        && linedRow.getAsJsonArray("via").get(0).getAsString().equals("Foundry"),
                "Must expose the carriage count and the known later stops in order");
        var unknown = StationBoards.snapshot(target, "Central 1", 100, "ok", List.of(
                entry(station, TrainCategoryRef.NONE, "Train", "Harbour", ServiceState.IN_SERVICE, StopTimes.UNKNOWN)), names);
        var unknownRow = unknown.getAsJsonArray("entries").get(0).getAsJsonObject();
        helper.assertTrue(unknownRow.get("scheduledTime").isJsonNull() && unknownRow.get("service").isJsonNull(), "Unknown scheduled times and categories must remain unknown");
        var missing = StationBoards.load(new StationTarget("tag", UUID.randomUUID().toString(), "1"), names);
        helper.assertTrue(missing.get("status").getAsString().equals("missing") && missing.getAsJsonArray("entries").isEmpty(), "A deleted or unknown tag must not bind to another station");
        var large = new ArrayList<BoardEntry>();
        for (int i = 0; i < 20; i++) large.add(entry(station, category, "\0".repeat(256), "\0".repeat(256), ServiceState.IN_SERVICE, StopTimes.UNKNOWN));
        var bounded = StationBoards.snapshot(target, "Central 1", 100, "ok", large, names);
        helper.assertTrue(bounded.getAsJsonArray("entries").size() < 20
                        && bounded.toString().getBytes(StandardCharsets.UTF_8).length <= StationPayloads.MAX_JSON,
                "Oversized replies must retain the first departures within their UTF-8 byte budget");
        var spelledOut = new ArrayList<BoardEntry>();
        for (int train = 0; train < 8; train++) {
            var via = new ArrayList<StationRef>();
            for (int stop = 0; stop < 8; stop++) {
                via.add(StationRef.of("Stop " + train + "-" + stop));
                names.set("Stop " + train + "-" + stop, new StationNames.Spellings("駅".repeat(64), "え".repeat(64), "S".repeat(64)));
            }
            spelledOut.add(new BoardEntry(UUID.randomUUID(), UUID.randomUUID(), "Train", 10, LineRef.NONE, category, LineRef.NONE, category,
                    station, station, StationRef.NONE, "Harbour", StationRef.NONE, StopTimes.UNKNOWN, new StopTimes(9000, 10000 + train, 10000 + train),
                    ServiceState.IN_SERVICE, StopVisitState.UPCOMING, 1, 0, false, false, false, via, List.of()));
        }
        var trimmed = StationBoards.snapshot(target, "Central 1", 100, "ok", spelledOut, names);
        int rows = trimmed.getAsJsonArray("entries").size();
        helper.assertTrue(rows > 0 && rows < 8 && trimmed.toString().getBytes(StandardCharsets.UTF_8).length <= StationPayloads.MAX_JSON
                        && trimmed.getAsJsonObject("stationNames").size() == 1 + rows * 8,
                "Spellings count toward the byte budget, and a dropped departure takes its stations' spellings with it");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void sameNamedPlatformsAreAlwaysIsolated(GameTestHelper helper) {
        UUID tag = UUID.randomUUID();
        var first = new StationRef("Central", "Central", tag, new StationTag.StationInfo("1"));
        var second = new StationRef("Central", "Central", tag, new StationTag.StationInfo("2A"));
        var entries = List.of(entry(second, TrainCategoryRef.NONE, "Second route", "Forest", ServiceState.IN_SERVICE, StopTimes.UNKNOWN),
            entry(first, TrainCategoryRef.NONE, "First route", "Harbour", ServiceState.IN_SERVICE, StopTimes.UNKNOWN));
        var target = new StationTarget("name", "Central", "2A");
        var shown = StationBoards.snapshot(target, "Central", 100, "ok", entries, new StationNames()).getAsJsonArray("entries");
        helper.assertTrue(shown.size() == 1 && shown.get(0).getAsJsonObject().get("name").getAsString().equals("Second route"),
            "Only an exact platform match is retained at a shared station name");
        var byTag = new StationTarget("tag", tag.toString(), "1");
        helper.assertTrue(StationBoards.snapshot(byTag, "Central", 100, "ok", entries, new StationNames()).getAsJsonArray("entries").size() == 1,
            "A station tag is also filtered by the required platform");
        var byName = StationBoards.snapshot(new StationTarget("name", "Central"), "Central", 100, "ok", entries, new StationNames());
        helper.assertTrue(byName.getAsJsonArray("entries").size() == 2, "An exact station name needs no platform to publish departures");
        var untagged = List.of(entry(StationRef.of("Halt"), TrainCategoryRef.NONE, "Halt route", "Harbour", ServiceState.IN_SERVICE, StopTimes.UNKNOWN));
        helper.assertTrue(StationBoards.snapshot(new StationTarget("name", "Halt", "1"), "Halt", 100, "ok", untagged, new StationNames())
                .getAsJsonArray("entries").size() == 1,
            "A named station whose platform Navigator does not know still shows its own departures");
        helper.assertTrue(!new StationTarget("tag", tag.toString(), "1").matchesPlatform(null),
            "A station tag still needs the tagged platform");
        var several = new StationTarget("tag", tag.toString(), "1, 2・3");
        helper.assertTrue(several.matchesPlatform("2") && several.matchesPlatform("3 ") && !several.matchesPlatform("4")
                && several.equals(StationTarget.parse(several.key())),
            "A board set to several platforms shows the departures of each of them");
        helper.assertTrue(target.equals(StationTarget.parse(target.key())) && !target.key().equals(target.withPlatform("2").key()),
            "Client and server cache keys distinguish platform selections");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void callTellsTerminusAndNextDepartureDestination(GameTestHelper helper) {
        var a = StationRef.of("A");
        var category = TrainCategoryRef.NONE;
        var train = UUID.randomUUID();
        var arrival = call(train, a, category, "A", true, false, 1);
        var turnBack = call(train, a, category, "B", false, true, 2);
        var result = StationBoards.call(List.of(arrival, turnBack), train, "A", 9500);
        helper.assertTrue(result != null && result.terminus() && result.departingDestination().equals("B"), "Terminus must announce the next section destination: " + result);
        var through = StationBoards.call(List.of(call(train, a, category, "C", false, false, 1)), train, "A", 9500);
        helper.assertTrue(through != null && !through.terminus() && through.departingDestination().equals("C"), "A through stop keeps its own destination");
        helper.succeed();
    }

    private static BoardEntry call(UUID train, StationRef station, TrainCategoryRef category, String destination, boolean terminus, boolean originating, int index) {
        return new BoardEntry(train, UUID.randomUUID(), "Train", 2,
                LineRef.NONE, category, LineRef.NONE, category, station, station, StationRef.NONE,
                destination, StationRef.NONE, StopTimes.UNKNOWN, new StopTimes(9000, 10000, 10000), ServiceState.IN_SERVICE,
                StopVisitState.UPCOMING, index, 0, terminus, originating, false, List.of(), List.of());
    }

    private static BoardEntry entry(StationRef station, TrainCategoryRef category, String name, String destination,
                                    ServiceState state, StopTimes scheduled) {
        return new BoardEntry(UUID.randomUUID(), UUID.randomUUID(), name, 2,
                LineRef.NONE, category, LineRef.NONE, category, station, station, StationRef.NONE,
                destination, StationRef.NONE, scheduled, new StopTimes(9000, 10000, 10000), state,
                StopVisitState.UPCOMING, 1, 0, false, false, false, List.of(), List.of());
    }
}
