package net.createtraincontrol.train.dispatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

final class LineDispatchTest {
    @Test
    void onlyExternalDelayShortensDwellAndTenSecondsIsTheFloor() {
        assertEquals(20, LineDispatch.recoveredDwell(20, LineDispatch.UNKNOWN, 0));
        assertEquals(20, LineDispatch.recoveredDwell(20, 100, 100));
        assertEquals(15, LineDispatch.recoveredDwell(20, 160, 60));
        assertEquals(10, LineDispatch.recoveredDwell(20, 400, 0));
        assertEquals(8, LineDispatch.recoveredDwell(8, 400, 0));
        assertEquals(1, DispatchPlatforms.order(1, false));
        assertEquals(1, DispatchPlatforms.order(2, true));
        assertEquals(3, DispatchPlatforms.order(3, false));
        assertEquals(0, DispatchPlatforms.order(3, true), "A spare platform chosen as the refuge comes first");
    }

    @Test
    void departureIncludesTheLaterOfTheTimetableAndTheManagedDwell() {
        assertEquals(1_400, LineDispatch.estimatedDeparture(1_000, 1_000, 20));
        assertEquals(1_500, LineDispatch.estimatedDeparture(1_500, 1_000, 20));
        assertEquals(1_400, LineDispatch.estimatedDeparture(-1, 1_000, 20));
        assertEquals(-1, LineDispatch.estimatedDeparture(-1, 1_000, 0));
    }
    @Test
    void stationHoldKeepsTheTargetSpacingBehindTheTrainAhead() {
        assertEquals(600, LineDispatch.adjustment(2400, 1800, 3000));
        assertEquals(600, LineDispatch.adjustment(2400, 1800, 200), "A close follower does not shorten the target spacing");
        assertEquals(2400, LineDispatch.adjustment(2400, 0, Long.MAX_VALUE), "A hold never exceeds one interval");
        assertEquals(0, LineDispatch.adjustment(2400, -20, 5000));
    }

    @Test
    void beyondTheTargetTheHoldSplitsTheDifferenceWithTheTrainBehind() {
        assertEquals(500, LineDispatch.adjustment(2400, 3000, 4000));
        assertEquals(600, LineDispatch.adjustment(2400, 3000, 9000), "At most 30 s");
        assertEquals(0, LineDispatch.adjustment(2400, 3000, 2000));
        assertEquals(0, LineDispatch.adjustment(2400, 3000, Long.MAX_VALUE));
    }

    @Test
    void runningSpeedStretchesTheTripToOneIntervalBehind() {
        assertEquals(1, LineDispatch.pacing(1200, 1300, 600));
        assertEquals(1, LineDispatch.pacing(1200, LineDispatch.UNKNOWN, 600));
        assertEquals(600.0 / 800, LineDispatch.pacing(1200, 1000, 600), 1e-9);
        assertEquals(LineDispatch.MIN_PACE, LineDispatch.pacing(1200, 0, 600), 1e-9, "Never slower than the minimum share");
    }

    @Test
    void dwellOverrideSurvivesNavigatorReplacingItsPlatformPrediction() {
        var line = new DispatchData.Line(UUID.randomUUID(), UUID.randomUUID(), "minecraft:overworld", BlockPos.ZERO);
        line.defaultDwell = 20;
        line.dwell.put("old-platform", 35);
        var first = new LineDispatch.Call(2, "scheduled-stop", "old-platform", "old-schedule", "B1", "B", 0, 0, 0, 0);
        assertTrue(line.migrateDwell(first));

        var updated = new LineDispatch.Call(2, "scheduled-stop", "new-platform", "new-schedule", "B2", "B", 0, 0, 0, 0);
        assertEquals(35, line.dwellFor(updated));
        line.clearDwell(updated);
        assertEquals(20, line.dwellFor(updated));
    }
}
