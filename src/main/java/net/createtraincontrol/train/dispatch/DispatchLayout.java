package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.displayboard.BoardBox;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Geometry of the dispatch screen on an LCD board, in blocks from the top-left corner of the
 * board face. The renderer draws these boxes and the server hit-tests clicks against the same
 * boxes, so both sides agree on what was pressed.
 *
 * <p>A computer drives two kinds of display, chosen in the settings of each Display Link. The line
 * monitor is a control-room line map under a header line: an out-and-back stopping pattern is
 * folded into two tracks, outbound above and inbound below; any other pattern is one track. The
 * control panel is a row of panels under the header: alerts, departure intervals and stations when
 * the board is wide enough, then the whole-line controls and the details of the train or station
 * chosen on the monitor.
 */
public final class DispatchLayout {
    /** The display a board shows, chosen in its Display Link's settings; the ordinal is the saved option. */
    public enum View {
        MONITOR(6, 2), OPERATION(5, 2);

        public final int minWidth, minHeight;

        View(int minWidth, int minHeight) {
            this.minWidth = minWidth;
            this.minHeight = minHeight;
        }

        public static View of(int option) {
            return option == OPERATION.ordinal() ? OPERATION : MONITOR;
        }
    }

    /** Board size that sets the text scale to 1; larger boards grow the text more slowly than the board. */
    private static final float BASE_WIDTH = 6, BASE_HEIGHT = 3;

    public enum Action {
        LINE_PREVIOUS, LINE_NEXT, INTERVAL_DOWN, INTERVAL_UP, CONTROL, LINE_STOP,
        PATTERN_PREVIOUS, PATTERN_NEXT, PAGE_PREVIOUS, PAGE_NEXT,
        LINE_DWELL_DOWN, LINE_DWELL_UP, TRAIN, STATION, HOLD, DEPART, DWELL_DOWN, DWELL_UP, DWELL_RESET, CLEAR, MAP, DESTINATION_NEXT, DESTINATION_QUEUE, SERVICE_SETUP
    }

    public enum Selection { NONE, TRAIN, STATION }

    /** @param index index into {@link DispatchPanel#trains()} or {@link DispatchPanel#stops()} */
    public record Hit(Action action, int index) {}

    /**
     * One station column of the map. A folded line has a node on each track; the two termini share one call.
     *
     * @param outbound call index on the upper (or only) track
     * @param inbound call index on the lower track, the same as outbound on a single track and at the termini
     */
    public record StationSlot(int column, float x, float upper, float lower, int outbound, int inbound, BoardBox name) {}

    /** @param direction +1 when the train runs to the right, -1 to the left */
    public record TrainSlot(int index, float x, float y, int direction, BoardBox tag) {}

    /** One map row: the tracks run from x0 to x1; an end continues to the next row or page unless it is a terminus. */
    public record TrackRow(float upper, float lower, float x0, float x1, boolean startTerminus, boolean endTerminus) {}

    /**
     * @param train index into {@link DispatchPanel#trains()}, or -1 for a whole-line alert
     * @param level 2 red, 1 orange, 0 grey
     */
    public record Alert(int train, int level, String key, String detail, BoardBox box) {}

    /** @param stop call index of the row */
    public record StationRow(int stop, BoardBox box) {}

    public final DispatchPanel panel;
    public final View view;
    public final float width, height, unit;
    public final boolean fits;
    public final Selection selection;
    /** First outbound call of a folded line, or -1 for a single track. */
    public final int turn;
    public final int columns;

    public BoardBox header, status, title, trainCount, clock;
    public BoardBox map, toolbar, patternPrevious, patternLabel, patternNext, stripCaption, pagePrevious, pageNext;
    public int pages = 1, page, perPage = 1, perRow = 1, firstColumn, shownColumns, stripHidden;
    public final List<StationSlot> stations = new ArrayList<>();
    public final List<TrainSlot> trains = new ArrayList<>();
    public final List<TrainSlot> stripTrains = new ArrayList<>();
    public final List<TrackRow> rows = new ArrayList<>();

    public BoardBox footer, alertPanel, chartPanel, stationPanel, operationPanel, detailPanel;
    public final List<Alert> alerts = new ArrayList<>();
    public int hiddenAlerts;
    public BoardBox chart, stationHeader;
    public final List<StationRow> stationRows = new ArrayList<>();
    public BoardBox linePrevious, lineNext, intervalDown, intervalLabel, intervalUp, dwellDown, dwellLabel, dwellUp, control, lineStop;
    public BoardBox serviceSetup;
    public BoardBox detailInfo, primary, depart, clear, reset, valueDown, valueLabel, valueUp, destinationNext, destinationQueue;

    public DispatchLayout(DispatchPanel panel, int boardWidth, int boardHeight, View view) {
        this.panel = panel;
        this.view = view;
        width = boardWidth;
        height = boardHeight;
        fits = boardWidth >= view.minWidth && boardHeight >= view.minHeight;
        // Text grows with the board, but more slowly than the board, so a larger board shows more.
        unit = (float) Math.sqrt(Math.max(.25f, Math.min(width / BASE_WIDTH, height / BASE_HEIGHT)));
        selection = panel.selectedTrain() != null ? Selection.TRAIN : panel.selectedStop() >= 0 ? Selection.STATION : Selection.NONE;
        turn = turn(panel.stops());
        int stops = panel.stops().size();
        columns = turn >= 0 ? stops / 2 + 1 : stops;
        if (!fits) {
            return;
        }
        float s = unit, margin = .07f * s, gap = .07f * s;
        header = new BoardBox(margin, margin, width - 2 * margin, .36f * s);
        var body = new BoardBox(margin, header.bottom() + gap, width - 2 * margin, height - margin - header.bottom() - gap);
        header(s);
        if (view == View.MONITOR) {
            map = body;
            map(s);
        } else {
            footer = body;
            footer(s);
        }
    }

    /** The call index where an out-and-back pattern starts its outbound run, or -1. */
    static int turn(List<DispatchPanel.Stop> stops) {
        int n = stops.size();
        if (n < 2 || n % 2 != 0) {
            return -1;
        }
        int half = n / 2;
        for (int start = 0; start < n; start++) {
            boolean mirrored = !stops.get(start).station().equals(stops.get((start + half) % n).station());
            for (int j = 1; j < half && mirrored; j++) {
                mirrored = stops.get((start + j) % n).station().equals(stops.get(Math.floorMod(start - j, n)).station());
            }
            if (mirrored) {
                return start;
            }
        }
        return -1;
    }

    /** Map column and track (0 upper, 1 lower) of a call or train position. */
    public float[] column(float position) {
        int n = panel.stops().size();
        if (n == 0) {
            return new float[] {0, 0};
        }
        if (turn < 0) {
            return new float[] {position < 0 ? position + n : position, 0};
        }
        float q = ((position - turn) % n + n) % n;
        int half = n / 2;
        return q <= half ? new float[] {q, 0} : new float[] {n - q, 1};
    }

    private void header(float s) {
        float pad = .05f * s, inner = header.h() - 2 * pad;
        clock = new BoardBox(header.right() - 1.0f * s, header.y(), .95f * s, header.h());
        status = new BoardBox(clock.x() - .12f * s - 1.3f * s, header.y() + pad, 1.3f * s, inner);
        trainCount = new BoardBox(status.x() - .1f * s - .75f * s, header.y(), .75f * s, header.h());
        // The line is chosen with the arrows on either side of its name.
        linePrevious = new BoardBox(header.x() + pad, header.y() + pad, .34f * s, inner);
        float end = trainCount.x() - .1f * s;
        if (view == View.OPERATION && !panel.line().isEmpty()) {
            serviceSetup = new BoardBox(end - .92f * s, header.y() + pad, .92f * s, inner);
            end = serviceSetup.x() - .06f * s;
        }
        title = new BoardBox(linePrevious.right() + .08f * s, header.y(), Math.max(0, end - linePrevious.right() - .5f * s), header.h());
        lineNext = new BoardBox(title.right() + .04f * s, header.y() + pad, .34f * s, inner);
    }

    /** True when the header has room for the system name before the line name. */
    public boolean longTitle() {
        return title.w() >= 4.4f * unit;
    }

    /** True when a train label carries a state chip beside its name. */
    public static boolean chip(DispatchPanel.Train train) {
        return !"running".equals(train.state()) && !"station".equals(train.state());
    }

    private void map(float s) {
        int count = panel.stops().size();
        diagram = panel.diagram().drawable();
        if (diagram) {
            var marked = new boolean[panel.trains().size()];
            panel.diagram().marks().forEach(mark -> {
                if (mark.train() >= 0 && mark.train() < marked.length) {
                    marked[mark.train()] = true;
                }
            });
            boolean tools = panel.patterns() > 1;
            for (boolean on : marked) {
                tools |= !on;
            }
            if (!placeDiagram(s, tools) && !tools) {
                placeDiagram(s, true);
            }
        } else {
            boolean tools = panel.patterns() > 1 || panel.trains().stream().anyMatch(train -> !train.onMap());
            if (!place(s, count, tools) && !tools) {
                place(s, count, true);
            }
        }
        if (toolbar == null) {
            return;
        }
        float x = toolbar.x();
        if (panel.patterns() > 1) {
            patternPrevious = new BoardBox(x, toolbar.y(), .32f * s, toolbar.h());
            patternLabel = new BoardBox(patternPrevious.right(), toolbar.y(), 1.5f * s, toolbar.h());
            patternNext = new BoardBox(patternLabel.right(), toolbar.y(), .32f * s, toolbar.h());
            x = patternNext.right() + .15f * s;
        }
        var placed = new boolean[panel.trains().size()];
        trains.forEach(slot -> placed[slot.index()] = true);
        var off = new ArrayList<Integer>();
        for (int i = 0; i < panel.trains().size(); i++) {
            if (!placed[i]) {
                off.add(i);
            }
        }
        if (off.isEmpty()) {
            return;
        }
        stripCaption = new BoardBox(x, toolbar.y(), 1.05f * s, toolbar.h());
        x = stripCaption.right() + .05f * s;
        float chip = Math.max(.85f * s, Math.min(1.2f * s, map.w() / 9));
        for (int index : off) {
            if (x + chip > toolbar.right()) {
                stripHidden++;
                continue;
            }
            var box = new BoardBox(x, toolbar.y() + .02f * s, chip, toolbar.h() - .04f * s);
            stripTrains.add(new TrainSlot(index, box.centerX(), box.centerY(), 0, box));
            x += chip + .05f * s;
        }
    }

    /**
     * One row of the track diagram: the station columns {@code first} to {@code last} with their spacing, and the height
     * of each lane, {@link Float#NaN} where the route has no such track.
     */
    public record DiagramRow(int first, int last, float x0, float step, float[] lanes, float top, float bottom) {
        public float x(float column) {
            return x0 + (column - first + .5f) * step;
        }

        public float y(float lane) {
            int lower = (int) lane;
            float fraction = lane - lower;
            return fraction == 0 ? lanes[lower] : lanes[lower] + fraction * (lanes[lower + 1] - lanes[lower]);
        }

        public boolean shows(float column) {
            return column >= first - .5f && column <= last + .5f;
        }

        public float left() {
            return x0;
        }

        public float right() {
            return x0 + (last - first + 1) * step;
        }
    }

    /** A platform box on the diagram, named after its station; {@code stop} is the call it selects, or -1. */
    public record PlatformSlot(BoardBox box, String name, int stop, boolean selected) {}
    private record DiagramStation(String name, int column) {}
    private record Island(float from, float to, float upperLane, float lowerLane) {}

    /** True when the monitor shows a physical route's track diagram rather than its stopping pattern. */
    public boolean diagram;
    public final List<DiagramRow> diagramRows = new ArrayList<>();
    public final List<PlatformSlot> platforms = new ArrayList<>();
    public final List<BoardBox> platformBars = new ArrayList<>();
    public final List<BoardBox> unknownPlatformBars = new ArrayList<>();
    /** Lane gap scale of the diagram rows: track spacing, label zones and boxes all follow it. */
    public float laneScale = 1;

    /** Vertical gap below a lane to the next used lane, in units of the board scale. */
    private static float laneGap(int upper, int lower) {
        if (upper == DispatchDiagram.OUT_LOOP || lower == DispatchDiagram.IN_LOOP) {
            return .3f;
        }
        return upper == DispatchDiagram.OUT_MAIN && lower == DispatchDiagram.IN_MAIN ? .46f : .26f;
    }

    /** Height above the top track and below the bottom track for train labels and signals. */
    private static final float DIAGRAM_LABEL = .56f;
    /** Narrowest column spacing of the diagram, so that platform names and train labels stay readable. */
    private static final float DIAGRAM_COLUMN = .95f;

    /** @return true when every column fits on one page */
    private boolean placeDiagram(float s, boolean withToolbar) {
        diagramRows.clear();
        platforms.clear();
        platformBars.clear();
        unknownPlatformBars.clear();
        trains.clear();
        toolbar = withToolbar ? new BoardBox(map.x() + .06f * s, map.y() + .04f * s, map.w() - .12f * s, .26f * s) : null;
        BoardBox area = withToolbar ? new BoardBox(map.x(), toolbar.bottom() + .02f * s, map.w(), map.bottom() - toolbar.bottom() - .02f * s) : map;
        var diagram = panel.diagram();
        boolean[] used = new boolean[diagram.lanes()];
        diagram.segments().forEach(segment -> used[segment.lane()] = true);
        diagram.links().forEach(link -> {
            for (float lane : new float[] {link.lane0(), link.lane1()}) {
                used[(int) lane] = true;
                used[(int) Math.ceil(lane)] = true;
            }
        });
        diagram.platforms().forEach(platform -> {
            used[(int) platform.lane()] = true;
            used[(int) Math.ceil(platform.lane())] = true;
        });
        if (diagram.physicalLayout()) {
            for (int lane = used.length - 1; lane >= 0; lane--) {
                if (used[lane]) {
                    java.util.Arrays.fill(used, 0, lane + 1, true);
                    break;
                }
            }
        }
        float[] offsets = new float[diagram.lanes()];
        float span = 0;
        int previous = -1;
        for (int lane = 0; lane < diagram.lanes(); lane++) {
            offsets[lane] = Float.NaN;
            if (!used[lane]) {
                continue;
            }
            if (previous >= 0) {
                span += diagram.physicalLayout() ? .20f : laneGap(previous, lane);
            }
            offsets[lane] = span;
            previous = lane;
        }
        int columns = Math.max(diagram.columns(), (int) Math.ceil(diagram.span() + .5f));
        boolean separateNames = diagram.physicalLayout()
            || diagram.platforms().stream().anyMatch(platform -> platform.sides() != DispatchDiagram.PLATFORM_UNKNOWN);
        float need = (span + 2 * DIAGRAM_LABEL + (separateNames ? .31f : 0)) * s;
        int rowsMax = Math.max(1, (int) (area.h() / need));
        BoardBox inner = new BoardBox(area.x() + .1f * s, area.y(), area.w() - .2f * s, area.h());
        int across = Math.max(2, (int) (inner.w() / (DIAGRAM_COLUMN * s)));
        pagePrevious = null;
        pageNext = null;
        if (columns > rowsMax * across) {
            float arrow = .34f * s;
            pagePrevious = new BoardBox(area.x() + .04f * s, area.y() + .1f * s, arrow, area.h() - .32f * s);
            pageNext = new BoardBox(area.right() - arrow - .04f * s, area.y() + .1f * s, arrow, area.h() - .32f * s);
            inner = new BoardBox(pagePrevious.right() + .06f * s, area.y(), pageNext.x() - pagePrevious.right() - .12f * s, area.h());
            across = Math.max(2, (int) (inner.w() / (DIAGRAM_COLUMN * s)));
        }
        perPage = rowsMax * across;
        pages = Math.max(1, (columns + perPage - 1) / perPage);
        int wanted = panel.page();
        if (wanted == DispatchPanel.FOLLOW_SELECTED) {
            wanted = 0;
            var chosen = panel.selectedTrain();
            for (var mark : diagram.marks()) {
                if (chosen != null && mark.train() >= 0 && mark.train() < panel.trains().size() && panel.trains().get(mark.train()) == chosen) {
                    wanted = (int) (Math.max(0, Math.round(mark.x())) / perPage);
                }
            }
        }
        page = Math.clamp(wanted, 0, pages - 1);
        firstColumn = page * perPage;
        shownColumns = Math.max(0, Math.min(perPage, columns - firstColumn));
        if (shownColumns == 0) {
            return pages == 1;
        }
        int rowCount = (shownColumns + across - 1) / across;
        perRow = rowCount == 1 ? shownColumns : across;
        float step = inner.w() / perRow;
        float block = Math.min(inner.h() / rowCount, need * 1.35f);
        laneScale = block / need;
        float k = laneScale;
        float top = inner.y() + (inner.h() - block * rowCount) / 2;
        for (int r = 0; r < rowCount; r++) {
            int from = firstColumn + r * perRow, to = Math.min(firstColumn + shownColumns, from + perRow) - 1;
            float base = top + r * block + DIAGRAM_LABEL * s * k;
            float[] lanes = new float[diagram.lanes()];
            for (int lane = 0; lane < lanes.length; lane++) {
                lanes[lane] = Float.isNaN(offsets[lane]) ? Float.NaN : base + offsets[lane] * s * k;
            }
            diagramRows.add(new DiagramRow(from, to, inner.x(), step, lanes, top + r * block, top + (r + 1) * block));
        }
        if (separateNames) {
            placeStationNames(s, k);
        } else {
            placePlatforms(s, k);
        }
        placePlatformBands(s, k);
        placeMarks(s, k, area);
        return pages == 1;
    }

    private void placeStationNames(float s, float k) {
        var diagram = panel.diagram();
        for (var row : diagramRows) {
            for (int column = row.first(); column <= row.last() && column < diagram.stations().size(); column++) {
                String name = diagram.stations().get(column);
                int stop = -1;
                for (int i = 0; i < panel.stops().size(); i++) {
                    var call = panel.stops().get(i);
                    if (call.station().equals(name) || call.name().equals(name)) {
                        stop = i;
                        break;
                    }
                }
                float width = row.step() * .88f;
                var box = new BoardBox(row.x(column) - width / 2, bottomLane(row) + .59f * s * k, width, .24f * s * k);
                boolean reversal = diagram.platforms().stream().anyMatch(platform -> platform.name().equals(name) && platform.reversal());
                platforms.add(new PlatformSlot(box, reversal ? "↔ " + name : name, stop, stop >= 0 && panel.stops().get(stop).selected()));
            }
        }
    }

    private void placePlatformBands(float s, float k) {
        var diagram = panel.diagram();
        var stops = diagram.platforms().stream().filter(platform -> platform.sides() > 0)
            .sorted(Comparator.comparingDouble(DispatchDiagram.Platform::lane)).toList();
        var islands = new ArrayList<Island>();
        var joinedAbove = new boolean[stops.size()];
        var joinedBelow = new boolean[stops.size()];
        for (int i = 0; i < stops.size(); i++) {
            var upper = stops.get(i);
            if ((upper.sides() & DispatchDiagram.PLATFORM_BELOW) == 0) {
                continue;
            }
            int best = -1;
            float start = 0, end = 0, overlap = 0;
            for (int j = i + 1; j < stops.size(); j++) {
                var lower = stops.get(j);
                if (joinedAbove[j] || (lower.sides() & DispatchDiagram.PLATFORM_ABOVE) == 0
                        || !upper.name().equals(lower.name()) || lower.lane() <= upper.lane()) {
                    continue;
                }
                float from = Math.max(upper.x0(), lower.x0());
                float to = Math.min(upper.x1(), lower.x1());
                float common = to - from;
                float minimum = Math.min(upper.x1() - upper.x0(), lower.x1() - lower.x0()) / 2;
                if (common > overlap && common >= minimum && !trackBetween(diagram, from, to, upper.lane(), lower.lane())) {
                    best = j;
                    start = from;
                    end = to;
                    overlap = common;
                }
            }
            if (best >= 0) {
                joinedBelow[i] = true;
                joinedAbove[best] = true;
                islands.add(new Island(start, end, upper.lane(), stops.get(best).lane()));
            }
        }
        float margin = .042f * s * k;
        float height = .055f * s * k;
        var unknown = diagram.physicalLayout() ? diagram.platforms().stream()
            .filter(platform -> platform.sides() == DispatchDiagram.PLATFORM_UNKNOWN).toList() : List.<DispatchDiagram.Platform>of();
        for (var row : diagramRows) {
            for (var platform : unknown) {
                float rail = row.y(platform.lane());
                float half = .034f * s * k;
                addPlatformBand(unknownPlatformBars, row, platform.x0(), platform.x1(), rail - half, rail + half);
            }
            for (int i = 0; i < stops.size(); i++) {
                var platform = stops.get(i);
                float rail = row.y(platform.lane());
                if (!joinedAbove[i] && (platform.sides() & DispatchDiagram.PLATFORM_ABOVE) != 0) {
                    addPlatformBand(platformBars, row, platform.x0(), platform.x1(), rail - margin - height, rail - margin);
                }
                if (!joinedBelow[i] && (platform.sides() & DispatchDiagram.PLATFORM_BELOW) != 0) {
                    addPlatformBand(platformBars, row, platform.x0(), platform.x1(), rail + margin, rail + margin + height);
                }
            }
            for (var island : islands) {
                float upper = row.y(island.upperLane()), lower = row.y(island.lowerLane());
                float inset = Math.min(margin, (lower - upper) / 3);
                addPlatformBand(platformBars, row, island.from(), island.to(), upper + inset, lower - inset);
            }
        }
    }

    private static void addPlatformBand(List<BoardBox> bars, DiagramRow row, float from, float to, float top, float bottom) {
        float left = row.x(Math.max(from, row.first() - .5f));
        float right = row.x(Math.min(to, row.last() + .5f));
        if (right > left && bottom > top) {
            bars.add(new BoardBox(left, top, right - left, bottom - top));
        }
    }

    private static boolean trackBetween(DispatchDiagram diagram, float from, float to, float upper, float lower) {
        for (var rail : diagram.segments()) {
            if (rail.x0() < to && rail.x1() > from && rail.lane() > upper && rail.lane() < lower) {
                return true;
            }
        }
        for (var rail : diagram.links()) {
            float notch = .0001f;
            float left = Math.min(rail.x0(), rail.x1());
            float right = Math.max(rail.x0(), rail.x1());
            if (left >= to || right <= from) {
                continue;
            }
            float lo = rail.x0() <= rail.x1() ? rail.lane0() : rail.lane1();
            float hi = rail.x0() <= rail.x1() ? rail.lane1() : rail.lane0();
            float first = left == right ? lo : net.minecraft.util.Mth.lerp(Math.max(0, (from - left) / (right - left)), lo, hi);
            float last = left == right ? hi : net.minecraft.util.Mth.lerp(Math.min(1, (to - left) / (right - left)), lo, hi);
            if (Math.max(first, last) > upper + notch && Math.min(first, last) < lower - notch) {
                return true;
            }
        }
        return false;
    }

    private void placePlatforms(float s, float k) {
        var diagram = panel.diagram();
        float h = .19f * s * k;
        var grouped = new java.util.LinkedHashMap<DiagramStation, List<DispatchDiagram.Platform>>();
        for (var platform : diagram.platforms()) {
            var station = new DiagramStation(platform.name(), Math.round((platform.x0() + platform.x1()) / 2));
            grouped.computeIfAbsent(station, unused -> new ArrayList<>()).add(platform);
        }
        var drawn = new ArrayList<DispatchDiagram.Platform>();
        // Opposite platforms of the same station share one box clear of the tracks and turnouts.
        for (var group : grouped.entrySet()) {
            var at = group.getValue();
            var bays = at.stream().filter(DispatchDiagram.Platform::reversal).toList();
            if (bays.size() < at.size()) {
                drawn.addAll(bays);
                at = at.stream().filter(platform -> !platform.reversal()).toList();
                // A middle reversing track uses the shared name box beside its own track.
                if (bays.stream().anyMatch(platform -> platform.lane() == DispatchDiagram.SINGLE)) {
                    continue;
                }
            }
            if (at.stream().anyMatch(platform -> platform.lane() < DispatchDiagram.SINGLE)
                    && at.stream().anyMatch(platform -> platform.lane() > DispatchDiagram.SINGLE)) {
                float center = (float) at.stream().mapToDouble(platform -> (platform.x0() + platform.x1()) / 2).average().orElseThrow();
                boolean meeting = diagram.links().stream().anyMatch(link -> Math.abs(link.x0() - center) <= .5f
                    && (link.lane0() == DispatchDiagram.SINGLE || link.lane1() == DispatchDiagram.SINGLE));
                float halfWidth = meeting ? .23f : .31f;
                drawn.add(new DispatchDiagram.Platform(center - halfWidth, center + halfWidth, -1, group.getKey().name(),
                    at.stream().anyMatch(DispatchDiagram.Platform::reversal)));
            } else {
                drawn.addAll(at);
            }
        }
        for (var row : diagramRows) {
            for (var platform : drawn) {
                float center = (platform.x0() + platform.x1()) / 2;
                if (!row.shows(center)) {
                    continue;
                }
                float span = (platform.x1() - platform.x0()) * row.step();
                float width = platform.lane() == DispatchDiagram.OUT_LOOP || platform.lane() == DispatchDiagram.IN_LOOP
                    ? Math.clamp(span * 1.5f, .3f * row.step(), .6f * row.step())
                    : platform.lane() < 0 ? span : Math.clamp(span, .62f * row.step(), .9f * row.step());
                float x = row.x(center) - width / 2;
                BoardBox box;
                if (platform.lane() < 0) {
                    float upper = row.lanes()[DispatchDiagram.OUT_MAIN], lower = row.lanes()[DispatchDiagram.IN_MAIN];
                    if (Float.isNaN(upper)) {
                        upper = row.lanes()[DispatchDiagram.OUT_LOOP];
                    }
                    if (Float.isNaN(lower)) {
                        lower = row.lanes()[DispatchDiagram.IN_LOOP];
                    }
                    float pad = Math.min(.06f * s * k, (lower - upper) * .15f);
                    box = new BoardBox(x, upper + pad, width, lower - upper - 2 * pad);
                } else {
                    float y = row.y(platform.lane());
                    if (Float.isNaN(y)) {
                        continue;
                    }
                    boolean below = platform.lane() == DispatchDiagram.IN_LOOP
                        || platform.lane() != DispatchDiagram.OUT_LOOP && platform.lane() <= DispatchDiagram.SINGLE;
                    // On single track the inbound signal lamps stand below the track: the platform goes beyond them.
                    boolean inner = platform.lane() == DispatchDiagram.OUT_MAIN || platform.lane() == DispatchDiagram.IN_MAIN;
                    float gap = (inner || platform.reversal() && platform.lane() == DispatchDiagram.SINGLE ? .05f : .12f) * s * k;
                    if (platform.reversal() && platform.lane() == DispatchDiagram.SINGLE && !Float.isNaN(row.lanes()[DispatchDiagram.IN_MAIN])) {
                        float available = row.lanes()[DispatchDiagram.IN_MAIN] - y - 2 * gap;
                        box = new BoardBox(x, y + gap, width, Math.min(h, available));
                    } else {
                        box = below ? new BoardBox(x, y + gap, width, h) : new BoardBox(x, y - gap - h, width, h);
                    }
                }
                int stop = -1;
                boolean selected = false;
                for (int i = 0; i < panel.stops().size(); i++) {
                    var call = panel.stops().get(i);
                    if (call.station().equals(platform.name()) || call.name().equals(platform.name())) {
                        if (stop < 0) {
                            stop = i;
                        }
                        selected |= call.selected();
                    }
                }
                platforms.add(new PlatformSlot(box, platform.reversal() ? "↔ " + platform.name() : platform.name(), stop, selected));
            }
        }
    }

    private void placeMarks(float s, float k, BoardBox area) {
        float tagHeight = .2f * s * k;
        var ordered = new ArrayList<TrainSlot>();
        for (var mark : panel.diagram().marks()) {
            if (mark.train() < 0 || mark.train() >= panel.trains().size()) {
                continue;
            }
            for (var row : diagramRows) {
                float y = row.y(mark.lane());
                if (!row.shows(mark.x()) || Float.isNaN(y)) {
                    continue;
                }
                ordered.add(new TrainSlot(mark.train(), row.x(mark.x()), y, mark.outbound() ? 1 : -1, null));
                break;
            }
        }
        // Left to right in each row and direction; a label that would cover the one before it moves one tier further out.
        ordered.sort(Comparator.comparingInt((TrainSlot slot) -> rowOf(slot.y())).thenComparingInt(TrainSlot::direction)
            .thenComparingDouble(TrainSlot::x));
        float[] tierRight = {-1e9f, -1e9f};
        int lastRow = -1, lastDirection = 0;
        for (var slot : ordered) {
            int r = rowOf(slot.y());
            if (r != lastRow || slot.direction() != lastDirection) {
                tierRight[0] = -1e9f;
                tierRight[1] = -1e9f;
                lastRow = r;
                lastDirection = slot.direction();
            }
            var row = diagramRows.get(r);
            float width = labelWidth(panel.trains().get(slot.index()), s, k);
            float left = Math.max(area.x(), Math.min(slot.x() - .08f * s, area.right() - width));
            int tier = left >= tierRight[0] + .04f * s ? 0 : left >= tierRight[1] + .04f * s ? 1 : -1;
            if (tier < 0) {
                tier = tierRight[0] <= tierRight[1] ? 0 : 1;
                left = Math.min(area.right() - width, tierRight[tier] + .04f * s);
            }
            // Outbound labels stand above the row's top track, inbound ones below its bottom track.
            float edge = slot.direction() > 0 ? topLane(row) : bottomLane(row);
            float offset = .1f * s * k + tier * tagHeight * 1.08f;
            float y = slot.direction() > 0 ? edge - offset - tagHeight : edge + offset;
            trains.add(new TrainSlot(slot.index(), slot.x(), slot.y(), slot.direction(), new BoardBox(left, y, width, tagHeight)));
            tierRight[tier] = left + width;
        }
    }

    private int rowOf(float y) {
        for (int i = 0; i < diagramRows.size(); i++) {
            if (diagramRows.get(i).top() <= y && y <= diagramRows.get(i).bottom()) {
                return i;
            }
        }
        return 0;
    }

    /** Room for "name service destination" at the label's height, estimated from its length so both sides agree. */
    private static float labelWidth(DispatchPanel.Train train, float s, float k) {
        int units = 0;
        String text = train.name() + " " + train.run().service() + " " + (train.destination().isEmpty() ? "??" : train.destination());
        for (int i = 0; i < text.length(); i++) {
            units += text.charAt(i) < 0x2e80 ? 1 : 2;
        }
        return Math.clamp(units * .055f * s * k + .06f * s, .5f * s, 1.8f * s);
    }

    public static float topLane(DiagramRow row) {
        for (float y : row.lanes()) {
            if (!Float.isNaN(y)) {
                return y;
            }
        }
        return row.top();
    }

    public static float bottomLane(DiagramRow row) {
        for (int i = row.lanes().length - 1; i >= 0; i--) {
            if (!Float.isNaN(row.lanes()[i])) {
                return row.lanes()[i];
            }
        }
        return row.bottom();
    }

    /** @return true when every station fits on one page */
    private boolean place(float s, int count, boolean withToolbar) {
        stations.clear();
        trains.clear();
        rows.clear();
        toolbar = withToolbar ? new BoardBox(map.x() + .06f * s, map.y() + .04f * s, map.w() - .12f * s, .26f * s) : null;
        BoardBox area = withToolbar ? new BoardBox(map.x(), toolbar.bottom() + .02f * s, map.w(), map.bottom() - toolbar.bottom() - .02f * s) : map;
        boolean folded = turn >= 0;
        // Label above, two tracks, names and the inbound label below: .38 + .04 + .17 + .1 + .34 + .35 of the unit, with room to spare.
        float need = (folded ? 1.42f : .92f) * s;
        int rowsMax = Math.max(1, (int) (area.h() / need));
        float spacing = .78f * s;
        int across = Math.max(2, (int) ((area.w() - .2f * s) / spacing));
        BoardBox inner = new BoardBox(area.x() + .1f * s, area.y(), area.w() - .2f * s, area.h());
        pagePrevious = null;
        pageNext = null;
        if (columns > rowsMax * across) {
            float arrow = .34f * s;
            // The page number goes under the right arrow, inside the map.
            pagePrevious = new BoardBox(area.x() + .04f * s, area.y() + .1f * s, arrow, area.h() - .32f * s);
            pageNext = new BoardBox(area.right() - arrow - .04f * s, area.y() + .1f * s, arrow, area.h() - .32f * s);
            inner = new BoardBox(pagePrevious.right() + .06f * s, area.y(), pageNext.x() - pagePrevious.right() - .12f * s, area.h());
            across = Math.max(2, (int) (inner.w() / spacing));
        }
        perPage = rowsMax * across;
        pages = Math.max(1, (columns + perPage - 1) / perPage);
        int wanted = panel.page();
        if (wanted == DispatchPanel.FOLLOW_SELECTED) {
            // A train chosen on the control panel: show the page it is on.
            var chosen = panel.selectedTrain();
            wanted = chosen != null && chosen.onMap() ? (int) (Math.max(0, column(chosen.position())[0]) / perPage) : 0;
        }
        page = Math.clamp(wanted, 0, pages - 1);
        firstColumn = page * perPage;
        shownColumns = Math.max(0, Math.min(perPage, columns - firstColumn));
        if (shownColumns == 0) {
            return pages == 1;
        }
        int rowCount = (shownColumns + across - 1) / across;
        perRow = rowCount == 1 ? shownColumns : across;
        float step = inner.w() / perRow;
        float block = Math.min(inner.h() / rowCount, need * 1.25f);
        float top = inner.y() + (inner.h() - block * rowCount) / 2;
        float k = block / need;
        float labelZone = .38f * s * k, trackGap = (folded ? .17f : 0) * s * k, nameZone = .34f * s * k;
        int n = panel.stops().size();
        for (int r = 0; r < rowCount; r++) {
            float upper = top + r * block + labelZone + .04f * s * k, lower = upper + trackGap;
            int from = r * perRow, to = Math.min(shownColumns, from + perRow) - 1;
            float x0 = inner.x() + .5f * step, x1 = inner.x() + (to - from + .5f) * step;
            boolean start = firstColumn + from == 0, end = firstColumn + to == columns - 1;
            rows.add(new TrackRow(upper, lower, start ? x0 : x0 - step / 2, end && folded ? x1 : x1 + step / 2, start, end));
            for (int i = from; i <= to; i++) {
                int column = firstColumn + i;
                float x = inner.x() + (i - from + .5f) * step;
                int outbound = folded ? (turn + column) % n : column;
                int inbound = folded ? Math.floorMod(turn - column, n) : column;
                stations.add(new StationSlot(column, x, upper, lower, outbound, inbound,
                    new BoardBox(x - step / 2 + .03f * s, lower + .08f * s * k, step - .06f * s, nameZone)));
            }
        }
        // Trains run on their track; labels sit above the upper track and below the names under the lower track.
        float tagWidth = Math.min(1.12f * s, Math.max(.7f * s, step * 1.05f)), tagHeight = labelZone * .92f;
        var ordered = new ArrayList<TrainSlot>();
        for (int i = 0; i < panel.trains().size(); i++) {
            var train = panel.trains().get(i);
            if (!train.onMap() || count == 0) {
                continue;
            }
            float[] at = column(train.position());
            float local = at[0] - firstColumn;
            if (local < -.5f || local > shownColumns - .5f) {
                continue;
            }
            int index = Math.clamp((int) Math.floor(local), 0, shownColumns - 1);
            var from = stations.get(index);
            float t = local - index;
            float y = at[1] == 0 ? from.upper() : from.lower();
            float x;
            if (index + 1 < shownColumns && stations.get(index + 1).upper() == from.upper()) {
                x = from.x() + (stations.get(index + 1).x() - from.x()) * t;
            } else {
                x = Math.min(from.x() + step * t, inner.right());
            }
            if (local < 0) {
                x = Math.max(from.x() + step * local, inner.x());
            }
            ordered.add(new TrainSlot(i, x, y, at[1] == 0 ? 1 : -1, null));
        }
        ordered.sort(Comparator.comparingDouble(TrainSlot::y).thenComparingDouble(TrainSlot::x));
        float lastRight = -1e9f, lastY = Float.NaN;
        for (var slot : ordered) {
            if (slot.y() != lastY) {
                lastRight = -1e9f;
                lastY = slot.y();
            }
            float w = tagWidth + (chip(panel.trains().get(slot.index())) ? .46f * s : 0);
            float left = Math.max(slot.x() - tagWidth / 2, lastRight + .04f * s);
            left = Math.max(area.x(), Math.min(left, area.right() - w));
            float y = slot.direction() > 0 ? slot.y() - .1f * s * k - tagHeight : slot.y() + .1f * s * k + nameZone;
            trains.add(new TrainSlot(slot.index(), slot.x(), slot.y(), slot.direction(), new BoardBox(left, y, w, tagHeight)));
            lastRight = left + w;
        }
        return pages == 1;
    }

    /** Distance between neighbouring stations on one map row. */
    public float step() {
        float step = Float.MAX_VALUE;
        for (int i = 1; i < stations.size(); i++) {
            var a = stations.get(i - 1);
            var b = stations.get(i);
            if (a.upper() == b.upper()) {
                step = Math.min(step, b.x() - a.x());
            }
        }
        return step == Float.MAX_VALUE ? .78f * unit : step;
    }

    /** Width of the platform frame drawn on the track at each station; a click anywhere on it picks the station. */
    public float platformWidth() {
        return Math.min(step() * .34f, .5f * unit);
    }

    /** Page that shows the given train position with this board's page size. */
    public int pageOf(float position) {
        return Math.max(0, (int) (Math.max(0, column(position)[0]) / perPage));
    }

    private void footer(float s) {
        float gap = .08f * s;
        float operationMin = 2.3f * s, detailMin = 2.6f * s, optionalMin = 1.6f * s;
        float rest = footer.w() - operationMin - detailMin - gap;
        int optional = Math.clamp((int) ((rest + 1e-4f) / (optionalMin + gap)), 0, 3);
        // Alerts first, then the interval chart and the stations, laid out left to right like a control desk.
        float[] weights = optional == 3 ? new float[] {1.1f, 1.25f, 1.15f, 1, 1.15f}
            : optional == 2 ? new float[] {1.1f, 1.15f, 1, 1.15f} : optional == 1 ? new float[] {1.1f, 1, 1.15f} : new float[] {1, 1.15f};
        float sum = 0;
        for (float weight : weights) {
            sum += weight;
        }
        float free = footer.w() - gap * (weights.length - 1), x = footer.x();
        var boxes = new BoardBox[weights.length];
        // The controls and the details keep at least their minimum width; the other panels share the rest.
        float controls = weights[weights.length - 2] + weights[weights.length - 1];
        float operation = Math.max(operationMin, free * weights[weights.length - 2] / sum);
        float detail = Math.max(detailMin, free * weights[weights.length - 1] / sum);
        if (optional == 0) {
            operation = free * weights[0] / controls;
            detail = free - operation;
        }
        float shared = free - operation - detail;
        for (int i = 0; i < weights.length; i++) {
            float w = i == weights.length - 2 ? operation : i == weights.length - 1 ? detail : shared * weights[i] / (sum - controls);
            boxes[i] = new BoardBox(x, footer.y(), w, footer.h());
            x += w + gap;
        }
        int i = 0;
        if (optional >= 1) {
            alertPanel = boxes[i++];
        }
        if (optional == 3) {
            chartPanel = boxes[i++];
        }
        if (optional >= 2) {
            stationPanel = boxes[i++];
        }
        operationPanel = boxes[i++];
        detailPanel = boxes[i];
        float title = .26f * s;
        if (alertPanel != null) {
            alerts(s, content(alertPanel, title, s));
        }
        if (chartPanel != null) {
            chart = content(chartPanel, title, s);
        }
        if (stationPanel != null) {
            stationRows(s, content(stationPanel, title, s));
        }
        operation(s, content(operationPanel, title, s));
        detail(s, content(detailPanel, title, s));
    }

    /** Title bar height of the lower panels. */
    public float panelTitle() {
        return .26f * unit;
    }

    private static BoardBox content(BoardBox panel, float title, float s) {
        return new BoardBox(panel.x() + .07f * s, panel.y() + title + .05f * s, panel.w() - .14f * s, panel.h() - title - .1f * s);
    }

    private static BoardBox row(BoardBox area, int index, int count, float s) {
        float h = area.h() / count;
        return new BoardBox(area.x(), area.y() + index * h + .02f * s, area.w(), h - .04f * s);
    }

    private void operation(float s, BoardBox area) {
        BoardBox row = row(area, 0, 3, s);
        float arrow = Math.min(row.h() * 1.5f, .5f * s);
        intervalDown = new BoardBox(row.x(), row.y(), arrow, row.h());
        intervalUp = new BoardBox(row.right() - arrow, row.y(), arrow, row.h());
        intervalLabel = new BoardBox(intervalDown.right() + .05f * s, row.y(), row.w() - 2 * arrow - .1f * s, row.h());
        row = row(area, 1, 3, s);
        dwellDown = new BoardBox(row.x(), row.y(), arrow, row.h());
        dwellUp = new BoardBox(row.right() - arrow, row.y(), arrow, row.h());
        dwellLabel = new BoardBox(dwellDown.right() + .05f * s, row.y(), row.w() - 2 * arrow - .1f * s, row.h());
        row = row(area, 2, 3, s);
        float half = (row.w() - .07f * s) / 2;
        control = new BoardBox(row.x(), row.y(), half, row.h());
        lineStop = new BoardBox(row.right() - half, row.y(), half, row.h());
    }

    private void detail(float s, BoardBox area) {
        float actions = Math.max(1.3f * s, area.w() * .44f);
        detailInfo = new BoardBox(area.x(), area.y(), area.w() - actions - .08f * s, area.h());
        BoardBox side = new BoardBox(area.right() - actions, area.y(), actions, area.h());
        BoardBox top = row(side, 0, 3, s), middle = row(side, 1, 3, s), bottom = row(side, 2, 3, s);
        if (selection == Selection.STATION) {
            valueLabel = top;
            float half = (middle.w() - .07f * s) / 2;
            valueDown = new BoardBox(middle.x(), middle.y(), half, middle.h());
            valueUp = new BoardBox(middle.right() - half, middle.y(), half, middle.h());
            half = (bottom.w() - .07f * s) / 2;
            reset = new BoardBox(bottom.x(), bottom.y(), half, bottom.h());
            clear = new BoardBox(bottom.right() - half, bottom.y(), half, bottom.h());
        } else {
            var train = panel.selectedTrain();
            if (train != null && train.run().choices() > 0) {
                // "Hold train" and "Depart now" share the top row beside the destination choice.
                float half = (top.w() - .07f * s) / 2;
                primary = new BoardBox(top.x(), top.y(), half, top.h());
                depart = new BoardBox(top.right() - half, top.y(), half, top.h());
                float arrow = train.run().choices() > 1 ? Math.min(middle.h(), middle.w() * .3f) : 0;
                if (arrow > 0) {
                    destinationNext = new BoardBox(middle.right() - arrow, middle.y(), arrow, middle.h());
                }
                destinationQueue = new BoardBox(middle.x(), middle.y(), middle.w() - arrow, middle.h());
            } else {
                primary = top;
                depart = middle;
            }
            clear = bottom;
        }
    }

    private void alerts(float s, BoardBox area) {
        var found = new ArrayList<Alert>();
        if ("offline".equals(panel.status())) {
            found.add(new Alert(-1, 2, "offline", "", null));
        } else if (panel.stopped()) {
            found.add(new Alert(-1, 1, "line_stopped", "", null));
        } else if (panel.enabled() && intervalTooLong(panel)) {
            found.add(new Alert(-1, 1, "interval_long", "", null));
        }
        for (int i = 0; i < panel.trains().size(); i++) {
            var train = panel.trains().get(i);
            if (train.protection().ats() == DispatchPanel.Protection.ATS_BRAKING) {
                found.add(new Alert(i, 2, "ats_braking", train.stop(), null));
                continue;
            }
            switch (train.state()) {
                case "stalled", "unknown" -> found.add(new Alert(i, 2, train.state(), train.stop(), null));
                case "signal", "held", "stopping" -> found.add(new Alert(i, 1, train.state(), train.stop(), null));
                default -> {
                    if (train.delay() >= 30) {
                        found.add(new Alert(i, 1, "delay", train.stop(), null));
                    } else if (train.protection().ats() == DispatchPanel.Protection.TRACTION_AIR
                            || train.protection().ats() == DispatchPanel.Protection.TRACTION_OFF
                            || train.protection().ats() == DispatchPanel.Protection.ATS_OFF) {
                        found.add(new Alert(i, 2, train.protection().ats() == DispatchPanel.Protection.TRACTION_AIR ? "traction_air"
                            : train.protection().ats() == DispatchPanel.Protection.TRACTION_OFF ? "traction_off" : "ats_off", train.stop(), null));
                    } else if (train.protection().ats() == DispatchPanel.Protection.ATS_CUT_OUT) {
                        found.add(new Alert(i, 1, "ats_cut_out", train.stop(), null));
                    } else if ("outside".equals(train.state())) {
                        found.add(new Alert(i, 0, "outside", train.stop(), null));
                    }
                }
            }
        }
        found.sort(Comparator.comparingInt(alert -> -alert.level()));
        float rowHeight = Math.max(.19f * s, Math.min(.24f * s, area.h() / 4));
        int fit = Math.max(1, (int) (area.h() / rowHeight));
        if (found.size() > fit) {
            fit--;
        }
        for (int i = 0; i < found.size(); i++) {
            if (i >= fit) {
                hiddenAlerts++;
                continue;
            }
            var alert = found.get(i);
            alerts.add(new Alert(alert.train(), alert.level(), alert.key(), alert.detail(),
                new BoardBox(area.x(), area.y() + i * rowHeight, area.w(), rowHeight - .02f * s)));
        }
    }

    /**
     * True when the measured arrival intervals stay well above the target: the trains already run as close as their
     * number, stop times and speed allow, so the target cannot be reached by holding or slowing them.
     */
    public static boolean intervalTooLong(DispatchPanel panel) {
        var measured = panel.stops().stream().filter(stop -> stop.gap() > 0).mapToLong(DispatchPanel.Stop::gap).toArray();
        if (measured.length == 0 || measured.length * 2 < panel.stops().size()) {
            return false;
        }
        double mean = java.util.Arrays.stream(measured).average().orElse(0);
        return mean > panel.interval() * 1.15;
    }

    private void stationRows(float s, BoardBox area) {
        float rowHeight = Math.max(.19f * s, Math.min(.24f * s, area.h() / 4));
        stationHeader = new BoardBox(area.x(), area.y(), area.w(), rowHeight - .02f * s);
        int fit = Math.max(1, (int) ((area.h() - rowHeight) / rowHeight));
        // Every call of the stopping pattern in stopping order, scrolled to the selected stop when there is one.
        var order = new ArrayList<Integer>();
        for (int i = 0; i < panel.stops().size(); i++) {
            order.add(i);
        }
        order.sort(Comparator.comparingInt(call -> turn < 0 ? call : Math.floorMod(call - turn, panel.stops().size())));
        int selected = panel.selectedStop();
        int start = selected >= 0 && order.contains(selected) ? Math.max(0, Math.min(order.indexOf(selected), order.size() - fit)) : 0;
        for (int i = 0; i < fit && start + i < order.size(); i++) {
            stationRows.add(new StationRow(order.get(start + i),
                new BoardBox(area.x(), area.y() + (i + 1) * rowHeight, area.w(), rowHeight - .02f * s)));
        }
    }

    public Hit hit(float x, float y) {
        if (!fits) {
            return null;
        }
        if (linePrevious.contains(x, y)) {
            return new Hit(Action.LINE_PREVIOUS, -1);
        }
        if (lineNext.contains(x, y)) {
            return new Hit(Action.LINE_NEXT, -1);
        }
        return view == View.MONITOR ? hitMonitor(x, y) : hitOperation(x, y);
    }

    private Hit hitOperation(float x, float y) {
        if (serviceSetup != null && serviceSetup.contains(x, y)) {
            return new Hit(Action.SERVICE_SETUP, -1);
        }
        if (destinationNext != null && destinationNext.contains(x, y)) {
            return new Hit(Action.DESTINATION_NEXT, -1);
        }
        if (destinationQueue != null && destinationQueue.contains(x, y)) {
            return new Hit(Action.DESTINATION_QUEUE, -1);
        }
        if (selection == Selection.TRAIN && primary.contains(x, y)) {
            return new Hit(Action.HOLD, -1);
        }
        if (selection == Selection.TRAIN && depart != null && depart.contains(x, y)) {
            return new Hit(Action.DEPART, -1);
        }
        if (selection == Selection.STATION) {
            if (valueDown.contains(x, y)) {
                return new Hit(Action.DWELL_DOWN, -1);
            }
            if (valueUp.contains(x, y)) {
                return new Hit(Action.DWELL_UP, -1);
            }
            if (reset.contains(x, y)) {
                return new Hit(Action.DWELL_RESET, -1);
            }
        }
        if (selection != Selection.NONE && clear.contains(x, y)) {
            return new Hit(Action.CLEAR, -1);
        }
        BoardBox[] boxes = {intervalDown, intervalUp, dwellDown, dwellUp, control, lineStop};
        Action[] actions = {Action.INTERVAL_DOWN, Action.INTERVAL_UP, Action.LINE_DWELL_DOWN,
            Action.LINE_DWELL_UP, Action.CONTROL, Action.LINE_STOP};
        for (int i = 0; i < boxes.length; i++) {
            if (boxes[i] != null && boxes[i].contains(x, y)) {
                return new Hit(actions[i], -1);
            }
        }
        for (var alert : alerts) {
            if (alert.train() >= 0 && alert.box().contains(x, y)) {
                return new Hit(Action.TRAIN, alert.train());
            }
        }
        for (var row : stationRows) {
            if (row.box().contains(x, y)) {
                return new Hit(Action.STATION, row.stop());
            }
        }
        return null;
    }

    public java.util.UUID blockAt(float x, float y) {
        if (!fits || view != View.MONITOR || !diagram || !map.contains(x, y)) {
            return null;
        }
        float nearest = .07f * unit;
        java.util.UUID picked = null;
        for (var row : diagramRows) {
            for (var segment : panel.diagram().segments()) {
                if (segment.block() == null || x < row.x(Math.max(segment.x0(), row.first() - .5f))
                        || x > row.x(Math.min(segment.x1(), row.last() + .5f))) {
                    continue;
                }
                float distance = Math.abs(y - row.y(segment.lane()));
                if (distance < nearest) {
                    nearest = distance;
                    picked = segment.block();
                }
            }
            for (var link : panel.diagram().links()) {
                float min = Math.max(Math.min(link.x0(), link.x1()), row.first() - .5f);
                float max = Math.min(Math.max(link.x0(), link.x1()), row.last() + .5f);
                if (link.block() == null || max < min) {
                    continue;
                }
                float distance;
                if (link.x0() == link.x1()) {
                    float a = row.y(link.lane0()), b = row.y(link.lane1());
                    distance = (float) Math.hypot(x - row.x(min), y - Math.clamp(y, Math.min(a, b), Math.max(a, b)));
                } else {
                    if (x < row.x(min) || x > row.x(max)) {
                        continue;
                    }
                    float progress = (x - row.x(link.x0())) / (row.x(link.x1()) - row.x(link.x0()));
                    distance = Math.abs(y - net.minecraft.util.Mth.lerp(progress, row.y(link.lane0()), row.y(link.lane1())));
                }
                if (distance < nearest) {
                    nearest = distance;
                    picked = link.block();
                }
            }
        }
        return picked;
    }

    private Hit hitMonitor(float x, float y) {
        BoardBox[] boxes = {patternPrevious, patternNext, pagePrevious, pageNext};
        Action[] actions = {Action.PATTERN_PREVIOUS, Action.PATTERN_NEXT, Action.PAGE_PREVIOUS, Action.PAGE_NEXT};
        for (int i = 0; i < boxes.length; i++) {
            if (boxes[i] != null && boxes[i].contains(x, y)) {
                return new Hit(actions[i], -1);
            }
        }
        for (var slot : stripTrains) {
            if (slot.tag().contains(x, y)) {
                return new Hit(Action.TRAIN, slot.index());
            }
        }
        if (!map.contains(x, y)) {
            return null;
        }
        float reach = .14f * unit;
        if (diagram) {
            for (int i = trains.size() - 1; i >= 0; i--) {
                var slot = trains.get(i);
                if (slot.tag().contains(x, y) || Math.abs(x - slot.x()) <= reach && Math.abs(y - slot.y()) <= reach * .7f) {
                    return new Hit(Action.TRAIN, slot.index());
                }
            }
            for (var platform : platforms) {
                if (platform.stop() >= 0 && platform.box().contains(x, y)) {
                    return new Hit(Action.STATION, platform.stop());
                }
            }
            return new Hit(Action.MAP, -1);
        }
        for (int i = trains.size() - 1; i >= 0; i--) {
            var slot = trains.get(i);
            if (slot.tag().contains(x, y) || Math.abs(x - slot.x()) <= reach * 1.6f && Math.abs(y - slot.y()) <= reach) {
                return new Hit(Action.TRAIN, slot.index());
            }
        }
        float platform = Math.max(reach, platformWidth() / 2);
        for (var station : stations) {
            if (Math.abs(x - station.x()) <= platform) {
                if (Math.abs(y - station.upper()) <= reach * .7f) {
                    return new Hit(Action.STATION, station.outbound());
                }
                if (Math.abs(y - station.lower()) <= reach * .7f) {
                    return new Hit(Action.STATION, station.inbound());
                }
            }
            if (station.name().contains(x, y)) {
                return new Hit(Action.STATION, station.outbound());
            }
        }
        return new Hit(Action.MAP, -1);
    }
}
