package net.createtraincontrol.lcd.train;

import de.mrjulsen.crn.api.core.StopVisitState;
import de.mrjulsen.crn.api.core.ref.LineRef;
import de.mrjulsen.crn.api.core.ref.StationRef;
import de.mrjulsen.crn.api.core.ref.TrainCategoryRef;
import de.mrjulsen.crn.api.core.snapshot.BoardEntry;
import de.mrjulsen.crn.core.timing.StopTimes;
import de.mrjulsen.crn.core.train.ServiceState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class StationBoardsTest {
    @Test
    void ordersRealNavigatorCallsByDepartureBeforeDeduplicatingTrains() {
        UUID firstTrain = UUID.randomUUID();
        var longStay = entry(firstTrain, 50, 500);
        var nextTrain = entry(UUID.randomUUID(), 100, 200);
        var earlierDeparture = entry(firstTrain, 150, 300);
        assertEquals(List.of(nextTrain, earlierDeparture),
                StationBoards.departures(List.of(longStay, nextTrain, earlierDeparture)));
    }

    @Test
    void omitsUnknownTimesAndLimitsTheBoardToTwentyTrains() {
        var entries = new ArrayList<BoardEntry>();
        entries.add(entry(UUID.randomUUID(), -1, -1));
        for (int i = 25; i > 0; i--) entries.add(entry(UUID.randomUUID(), 0, i * 100));
        var board = StationBoards.departures(entries);
        assertEquals(java.util.stream.LongStream.rangeClosed(1, 20).map(i -> i * 100).boxed().toList(),
                board.stream().map(entry -> entry.realtime().departure()).toList());
    }

    @Test
    void approachingTrainMustBeOnThisVisitOfTheStation() {
        var stops = route("A", "Board", "B", "Board");
        var away = approach(stops, 1, true, 2, false);
        assertNull(away);
        assertNull(approach(stops, 1, true, 3, false));
        var departingOrigin = approach(stops, 1, true, 0, true);
        assertEquals("[\"A\"]", departingOrigin.getAsJsonArray("stations").toString());
        assertEquals(1.0, departingOrigin.get("position").getAsDouble());
        assertEquals(.5, approach(stops, 3, true, 3, false).get("position").getAsDouble());
        assertNull(approach(stops, 3, true, 2, false));
    }

    @Test
    void doesNotCopyStopsFromBeyondAnExplicitTurnbackAndSkipsTechnicalCalls() {
        var stops = route("Previous trip", "Origin", "Signal cabin", "Board", "Other direction");
        var result = StationBoards.routeApproach(stops, 3, true, 2, true,
            i -> false, i -> i == 1, i -> i != 2, false, new java.util.HashMap<>());
        assertEquals("[\"Origin\"]", result.getAsJsonArray("stations").toString());
        assertEquals(.5, result.get("position").getAsDouble());
        assertNull(StationBoards.routeApproach(stops, 3, true, 1, false,
            i -> false, i -> i == 1, i -> i != 2, false, new java.util.HashMap<>()));
        assertNull(StationBoards.routeApproach(stops, 3, false, 0, true,
            i -> i == 1, i -> false, i -> true, false, new java.util.HashMap<>()));
    }

    @Test
    void genuineLoopsCrossTheScheduleStartButFiniteRoutesAndTheStripHaveLimits() {
        var loop = route("First", "Board", "Last");
        assertNull(approach(loop, 0, false, 0, false));
        var wrapped = approach(loop, 1, true, 2, true);
        assertEquals("[\"First\",\"Last\"]", wrapped.getAsJsonArray("stations").toString());
        assertEquals(2.0, wrapped.get("position").getAsDouble());
        var longRoute = route("A", "B", "C", "D", "Board", "E");
        assertNull(approach(longRoute, 4, false, 0, true));
        assertNull(approach(longRoute, 4, false, 1, false));
        assertEquals(2.5, approach(longRoute, 4, false, 2, false).get("position").getAsDouble());
        assertEquals(0.0, approach(longRoute, 4, false, 4, true).get("position").getAsDouble());
    }

    private static List<StationRef> route(String... names) {
        return java.util.Arrays.stream(names).map(name -> StationRef.of(name, null)).toList();
    }

    private static com.google.gson.JsonObject approach(List<StationRef> stops, int target, boolean loop, int live, boolean stopped) {
        return StationBoards.routeApproach(stops, target, loop, live, stopped, i -> false, i -> false, i -> true,
            true, new java.util.HashMap<>());
    }

    @Test
    void aLateTrainNotYetInKeepsItsCallInsteadOfTheNextCycle() {
        UUID late = UUID.randomUUID();
        var stale = entry(late, 50, 100);
        var rolled = entry(late, 4050, 4100);
        var other = entry(UUID.randomUUID(), 900, 1200);
        assertEquals(List.of(stale, other), StationBoards.withLate(List.of(rolled, other), List.of(stale)));
        assertEquals(List.of(rolled, other), StationBoards.withLate(List.of(rolled, other), List.of()));
        // it is shown as leaving now at the earliest, not in the past
        assertEquals(1000, StationBoards.notBefore(100, stale, 1000));
        assertEquals(1200, StationBoards.notBefore(1200, other, 1000));
        assertEquals(-1, StationBoards.notBefore(-1, stale, 1000));
    }

    private static BoardEntry entry(UUID train, long arrival, long departure) {
        return new BoardEntry(train, UUID.randomUUID(), "Test train", 2,
                LineRef.NONE, TrainCategoryRef.NONE, LineRef.NONE, TrainCategoryRef.NONE,
                StationRef.NONE, StationRef.NONE, StationRef.NONE, "Harbour", StationRef.NONE,
                StopTimes.UNKNOWN, new StopTimes(arrival, departure, departure), ServiceState.IN_SERVICE,
                StopVisitState.UPCOMING, 0, 0, false, false, false, List.of(), List.of());
    }
}
