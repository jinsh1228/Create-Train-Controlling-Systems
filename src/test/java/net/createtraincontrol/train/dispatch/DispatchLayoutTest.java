package net.createtraincontrol.train.dispatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

final class DispatchLayoutTest {
    @Test
    void aClosureCanBePickedOnlyFromItsPhysicalTrackAfterSync() {
        var panel = DispatchPanel.load(DispatchPanel.diagramExample(false, false, true).save());
        var track = panel.diagram().segments().stream().filter(segment -> segment.state() == DispatchDiagram.CLOSED).findFirst().orElseThrow();
        var monitor = new DispatchLayout(panel, 14, 4, MONITOR);
        float middle = (track.x0() + track.x1()) / 2;
        var row = monitor.diagramRows.stream().filter(lane -> lane.shows(middle)).findFirst().orElseThrow();
        assertNotNull(track.block());
        assertEquals(track.block(), monitor.blockAt(row.x(middle), row.y(track.lane())));
        assertNull(monitor.blockAt(row.x(middle), row.y(DispatchDiagram.IN_MAIN)));
        assertNull(new DispatchLayout(panel, 14, 4, OPERATION).blockAt(row.x(middle), row.y(track.lane())));
    }

    @Test
    void anIslandUsesOneRectangleEvenWhenTheStoppingPointsAreOffset() {
        for (boolean physical : new boolean[] {false, true}) {
            var upper = new DispatchDiagram.Platform(.84f, 1.12f, 1, "S1", false, DispatchDiagram.PLATFORM_BOTH);
            var lower = new DispatchDiagram.Platform(.89f, 1.17f, 3, "S1", false, DispatchDiagram.PLATFORM_ABOVE);
            var monitor = platformDiagram(physical, upper, lower, List.of());
            var row = monitor.diagramRows.getFirst();
            assertEquals(2, monitor.platformBars.size(), "The island consumes its two edges and keeps the opposite platform side");
            var island = monitor.platformBars.stream().filter(box -> box.centerY() > row.y(1)).findFirst().orElseThrow();
            assertEquals(row.x(lower.x0()), island.x(), .0001f);
            assertEquals(row.x(upper.x1()), island.right(), .0001f);
            assertTrue(island.y() > row.y(1) && island.bottom() < row.y(3));
            assertTrue(monitor.platformBars.stream().anyMatch(box -> box.bottom() < row.y(1)));
        }
    }

    @Test
    void facingPlatformsStaySeparateWhenATurnoutCrossesThemOrTheirEndsBarelyOverlap() {
        var upper = new DispatchDiagram.Platform(.85f, 1.15f, 1, "S1", false, DispatchDiagram.PLATFORM_BELOW);
        var facing = new DispatchDiagram.Platform(.85f, 1.15f, 3, "S1", false, DispatchDiagram.PLATFORM_ABOVE);
        var staggered = new DispatchDiagram.Platform(1.12f, 1.42f, 3, "S1", false, DispatchDiagram.PLATFORM_ABOVE);
        var crossing = new DispatchDiagram.Link(.85f, 1, 1.15f, 3, DispatchDiagram.FREE);
        assertEquals(1, platformDiagram(true, upper, facing, List.of()).platformBars.size());
        assertEquals(2, platformDiagram(true, upper, facing, List.of(crossing)).platformBars.size());
        assertEquals(2, platformDiagram(true, upper, staggered, List.of()).platformBars.size());
    }

    private static DispatchLayout platformDiagram(boolean physical, DispatchDiagram.Platform upper, DispatchDiagram.Platform lower,
                                                   List<DispatchDiagram.Link> links) {
        var diagram = new DispatchDiagram(3, List.of("S0", "S1", "S2"), List.of(
            new DispatchDiagram.Segment(0, 2, 1, DispatchDiagram.FREE), new DispatchDiagram.Segment(0, 2, 3, DispatchDiagram.FREE)),
            links, List.of(upper, lower), List.of(), List.of(), physical);
        var panel = new DispatchPanel("Line", 0, "running", "", true, 120, true, false, false, 0, 1, 0, 0,
            List.of(), List.of(), diagram);
        return new DispatchLayout(panel, 6, 2, MONITOR);
    }

    @Test
    void protectionReadingsSurviveTheBoardSnapshot() {
        var panel = DispatchPanel.example(true, false);
        var before = panel.selectedTrain().protection();
        assertEquals(45, before.nextLimit());
        assertEquals(before, DispatchPanel.load(panel.save()).selectedTrain().protection());
        assertEquals(DispatchPanel.Protection.NONE,
            DispatchPanel.load(panel.save()).trains().get(1).protection());
    }

    /** A loop of distinct stations, or an out-and-back line A B C ... B when {@code folded}. */
    private static DispatchPanel panel(int stations, boolean folded, int selectTrain, int selectStop, float... positions) {
        var names = new ArrayList<String>();
        for (int i = 0; i < stations; i++) {
            names.add("S" + i);
        }
        if (folded) {
            for (int i = stations - 2; i >= 1; i--) {
                names.add("S" + i);
            }
        }
        var stops = new ArrayList<DispatchPanel.Stop>();
        for (int i = 0; i < names.size(); i++) {
            stops.add(new DispatchPanel.Stop(names.get(i), names.get(i), 100 + i, -1, i == selectStop));
        }
        var trains = new ArrayList<DispatchPanel.Train>();
        for (int i = 0; i < positions.length; i++) {
            trains.add(new DispatchPanel.Train("T" + i, positions[i], i == 1 ? "signal" : "running", "", 40, "", false, 30, 0,
                false, true, i == selectTrain));
        }
        return new DispatchPanel("Line", 0x62c5af, "running", "", true, 120, true, false, false, 0, 1, 0, 0,
            List.copyOf(stops), List.copyOf(trains));
    }

    private static final DispatchLayout.View MONITOR = DispatchLayout.View.MONITOR, OPERATION = DispatchLayout.View.OPERATION;

    @Test
    void boardsBelowTheMinimumOfTheirViewShowOnlyTheSizeNotice() {
        var data = panel(4, false, -1, -1, 1);
        assertFalse(new DispatchLayout(data, 5, 2, MONITOR).fits);
        assertFalse(new DispatchLayout(data, 6, 1, MONITOR).fits);
        assertTrue(new DispatchLayout(data, 6, 2, MONITOR).fits);
        assertFalse(new DispatchLayout(data, 4, 2, OPERATION).fits);
        assertTrue(new DispatchLayout(data, 5, 2, OPERATION).fits);
        assertNull(new DispatchLayout(data, 4, 2, OPERATION).hit(1, 1), "A small board accepts no input");
        assertEquals(OPERATION, DispatchLayout.View.of(1));
        assertEquals(MONITOR, DispatchLayout.View.of(0), "A link without the setting shows the monitor");
    }

    @Test
    void theMonitorShowsOnlyTheMapAndTheControlPanelOnlyThePanels() {
        var data = panel(5, false, -1, -1, 1.5f);
        var monitor = new DispatchLayout(data, 6, 2, MONITOR);
        assertNotNull(monitor.map);
        assertNull(monitor.footer);
        assertEquals(DispatchLayout.Action.LINE_PREVIOUS,
            monitor.hit(monitor.linePrevious.centerX(), monitor.linePrevious.centerY()).action());
        assertEquals(DispatchLayout.Action.LINE_NEXT,
            monitor.hit(monitor.lineNext.centerX(), monitor.lineNext.centerY()).action());
        assertFalse(monitor.trains.isEmpty());
        var operation = new DispatchLayout(data, 5, 2, OPERATION);
        assertNull(operation.map);
        assertTrue(operation.stations.isEmpty() && operation.trains.isEmpty());
        assertNotNull(operation.linePrevious);
        assertNull(operation.alertPanel, "The smallest control panel keeps only the controls and the details");
        assertTrue(operation.operationPanel.right() <= operation.detailPanel.x());
        assertTrue(operation.operationPanel.bottom() <= operation.height && operation.detailPanel.right() <= operation.width);
        assertEquals(DispatchLayout.Action.LINE_NEXT,
            operation.hit(operation.lineNext.centerX(), operation.lineNext.centerY()).action());
        var tag = monitor.trains.getFirst().tag();
        assertNull(operation.hit(tag.centerX(), tag.centerY()), "The control panel has no map to click");
    }

    @Test
    void outAndBackLinesFoldOntoTwoTracks() {
        var data = panel(4, true, -1, -1, 1.5f, 4.5f);
        var layout = new DispatchLayout(data, 6, 3, MONITOR);
        assertEquals(0, layout.turn);
        assertEquals(4, layout.stations.size(), "Each station appears once");
        var middle = layout.stations.get(1);
        assertEquals(1, middle.outbound());
        assertEquals(5, middle.inbound());
        assertTrue(middle.lower() > middle.upper());
        var outbound = layout.trains.stream().filter(slot -> slot.index() == 0).findFirst().orElseThrow();
        var inbound = layout.trains.stream().filter(slot -> slot.index() == 1).findFirst().orElseThrow();
        assertEquals(1, outbound.direction());
        assertEquals(-1, inbound.direction());
        assertEquals(middle.upper(), outbound.y());
        assertEquals(middle.lower(), inbound.y());
        assertEquals(-1, new DispatchLayout(panel(5, false, -1, -1), 6, 3, MONITOR).turn, "A loop stays on one track");
    }

    @Test
    void wideControlPanelsAddAlertsIntervalsAndStations() {
        var wide = new DispatchLayout(panel(5, false, -1, -1, 1.5f), 16, 4, OPERATION);
        assertNotNull(wide.alertPanel);
        assertNotNull(wide.chartPanel);
        assertNotNull(wide.stationPanel);
        assertTrue(wide.alertPanel.right() <= wide.chartPanel.x() && wide.stationPanel.right() <= wide.operationPanel.x());
        assertFalse(wide.stationRows.isEmpty(), "Station rows come from the stopping pattern, not from a map page");
        for (int i = 0; i < wide.stationRows.size(); i++) {
            assertEquals(i, wide.stationRows.get(i).stop());
        }
    }

    @Test
    void rightClickingATrainHitsThatTrainAndOnlyThenShowsItsControls() {
        var monitor = new DispatchLayout(panel(5, false, -1, -1, 0, 3), 6, 2, MONITOR);
        var tag = monitor.trains.stream().filter(slot -> slot.index() == 1).findFirst().orElseThrow().tag();
        assertEquals(new DispatchLayout.Hit(DispatchLayout.Action.TRAIN, 1), monitor.hit(tag.centerX(), tag.centerY()));
        var layout = new DispatchLayout(panel(5, false, -1, -1, 0, 3), 6, 3, OPERATION);
        var primary = layout.primary;
        assertNull(layout.hit(primary.centerX(), primary.centerY()), "Without a selected train the train button is not active");
        var chosen = new DispatchLayout(panel(5, false, 0, -1, 0, 3), 6, 3, OPERATION);
        assertEquals(DispatchLayout.Action.HOLD, chosen.hit(primary.centerX(), primary.centerY()).action());
        assertEquals(DispatchLayout.Action.CLEAR, chosen.hit(chosen.clear.centerX(), chosen.clear.centerY()).action());
    }

    @Test
    void stationsAlertsAndLineButtonsHitTheirActions() {
        var data = panel(5, false, -1, 2, 1, 2.5f);
        var monitor = new DispatchLayout(data, 16, 6, MONITOR);
        var station = monitor.stations.get(3);
        assertEquals(new DispatchLayout.Hit(DispatchLayout.Action.STATION, 3), monitor.hit(station.name().centerX(), station.name().centerY()));
        var layout = new DispatchLayout(data, 16, 6, OPERATION);
        assertEquals(DispatchLayout.Action.DWELL_UP, layout.hit(layout.valueUp.centerX(), layout.valueUp.centerY()).action());
        assertEquals(DispatchLayout.Action.CONTROL, layout.hit(layout.control.centerX(), layout.control.centerY()).action());
        assertEquals(DispatchLayout.Action.LINE_STOP, layout.hit(layout.lineStop.centerX(), layout.lineStop.centerY()).action());
        assertEquals(DispatchLayout.Action.INTERVAL_UP, layout.hit(layout.intervalUp.centerX(), layout.intervalUp.centerY()).action());
        assertEquals(DispatchLayout.Action.LINE_DWELL_DOWN, layout.hit(layout.dwellDown.centerX(), layout.dwellDown.centerY()).action());
        assertEquals(DispatchLayout.Action.DWELL_RESET, layout.hit(layout.reset.centerX(), layout.reset.centerY()).action());
        assertEquals(DispatchLayout.Action.LINE_NEXT, layout.hit(layout.lineNext.centerX(), layout.lineNext.centerY()).action());
        var alert = layout.alerts.getFirst();
        assertEquals(new DispatchLayout.Hit(DispatchLayout.Action.TRAIN, 1), layout.hit(alert.box().centerX(), alert.box().centerY()),
            "The signal alert selects its train");
        var row = layout.stationRows.getFirst();
        assertEquals(DispatchLayout.Action.STATION, layout.hit(row.box().centerX(), row.box().centerY()).action());
    }

    @Test
    void theWholePlatformFramePicksItsStop() {
        var layout = new DispatchLayout(panel(4, true, -1, -1), 16, 6, MONITOR);
        var middle = layout.stations.get(1);
        float edge = layout.platformWidth() / 2 * .95f;
        assertTrue(edge > .14f * layout.unit, "The frame is wider than the old station dot");
        assertEquals(new DispatchLayout.Hit(DispatchLayout.Action.STATION, middle.outbound()), layout.hit(middle.x() - edge, middle.upper()));
        assertEquals(new DispatchLayout.Hit(DispatchLayout.Action.STATION, middle.inbound()), layout.hit(middle.x() + edge, middle.lower()));
    }

    @Test
    void theNumberOfCarsSurvivesTheBoardSnapshot() {
        var panel = DispatchPanel.example(false, false);
        assertEquals(3, panel.trains().getFirst().cars());
        assertEquals(panel, DispatchPanel.load(panel.save()));
        assertEquals(0, DispatchPanel.load(panel(4, false, -1, -1, 1).save()).trains().getFirst().cars(), "Unknown stays 0");
    }

    @Test
    void longIntervalsRaiseAnAlertOnlyWhenTheTargetIsOutOfReach() {
        var near = panel(4, false, -1, -1);
        assertFalse(DispatchLayout.intervalTooLong(near), "Measured 100-103 s against a 120 s target");
        var stops = near.stops().stream().map(stop -> new DispatchPanel.Stop(stop.name(), stop.station(), 150, -1, false)).toList();
        var far = new DispatchPanel("Line", 0, "running", "", true, 120, true, false, false, 0, 1, 0, 0, stops, List.of());
        assertTrue(DispatchLayout.intervalTooLong(far));
    }

    @Test
    void longLinesPageAndListTrainsOnOtherPages() {
        var data = panel(40, false, -1, -1, 1, 30);
        var layout = new DispatchLayout(data, 6, 2, MONITOR);
        assertTrue(layout.pages > 1);
        assertEquals(layout.shownColumns, layout.stations.size());
        assertEquals(1, layout.trains.size());
        assertEquals(1, layout.stripTrains.size(), "The far train stays selectable");
        assertEquals(layout.pages - 1, layout.pageOf(39));
        var large = new DispatchLayout(data, 12, 6, MONITOR);
        assertTrue(large.perPage > layout.perPage, "Larger boards show more of the line");
    }

    @Test
    void aTrainChosenOnTheControlPanelTurnsTheMonitorToItsPage() {
        var base = panel(40, false, 1, -1, 1, 30);
        var follow = new DispatchPanel(base.line(), base.color(), base.status(), base.time(), base.lineChoice(), base.interval(),
            base.enabled(), base.stopped(), base.confirm(), base.pattern(), base.patterns(), DispatchPanel.FOLLOW_SELECTED, base.dwell(),
            base.stops(), base.trains());
        var monitor = new DispatchLayout(follow, 6, 2, MONITOR);
        assertEquals(monitor.pageOf(30), monitor.page);
        assertTrue(monitor.page > 0);
        assertTrue(monitor.trains.stream().anyMatch(slot -> slot.index() == 1), "The chosen train is on the shown page");
    }
}
