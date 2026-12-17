package net.createtraincontrol.train.dispatch.client;

import net.createfrontier.displayboard.client.BoardCanvas;

import net.createfrontier.displayboard.BoardBox;

import java.util.HashSet;
import java.util.Set;

import net.createfrontier.CreateFrontier;
import net.createtraincontrol.train.dispatch.DispatchDiagram;
import net.createtraincontrol.train.dispatch.DispatchLayout;
import net.createtraincontrol.train.dispatch.DispatchPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Paints {@link DispatchLayout} as a plain track diagram: a slate face, white tracks broken into signal blocks, occupied
 * blocks in red and reserved routes in yellow, grey platform boxes with the station names, signal lamps beside the
 * track, and each train as a small marker with its name, service and destination. Coordinates are blocks from the
 * top-left corner of the board. The same painting goes to the train LCD's HTML renderer for smooth text, or straight to
 * the world as a fallback.
 */
final class DispatchPainter {
    static final ResourceLocation FONT = BoardCanvas.FONT;
    static final int BLACK = 0xff000000, WHITE = 0xffffffff, SOFT = 0xffd2d2d2, DIM = 0xffa3a3a3, FAINT = 0xff5c5c5c, RULE = 0xff7d88a8;
    static final int YELLOW = 0xffffd400, GREEN = 0xff36d65a, RED = 0xffff4a3d, ORANGE = 0xffffa31a, BLUE = 0xff3fa2ff;
    /** The face of the board: a dark slate grey. */
    static final int FACE = 0xff363b41;
    /** Rule under the header and around the panels. */
    static final int TRACK_EDGE = 0xff5d646c;
    /** Track: white when free, red when occupied, yellow where a route is reserved, grey when it cannot be read. */
    static final int OCCUPIED = 0xffff4646, ROUTE = 0xffffdc2e, UNREAD = 0xff6c727a;
    /** Turnouts between tracks, the platform boxes, and the signal lamp that shows proceed. */
    static final int PLATFORM = 0xff9aa0a8, PROCEED = 0xff2fe0ee;
    /** Train marker body. */
    static final int TRAIN_BODY = 0xffe9eef2;

    private final BoardCanvas canvas;
    private final DispatchLayout layout;
    private final DispatchPanel data;
    private final float s;
    private float labelName = Float.MAX_VALUE, labelState = Float.MAX_VALUE;
    /** Platform frame height and track number box size, kept clear of the other track on a folded line. */
    private float platformHeight;

    private DispatchPainter(BoardCanvas canvas, DispatchLayout layout) {
        this.canvas = canvas;
        this.layout = layout;
        this.data = layout.panel;
        this.s = layout.unit;
    }

    static void paint(BoardCanvas canvas, DispatchLayout layout, boolean fresh) {
        var painter = new DispatchPainter(canvas, layout);
        canvas.rect(new BoardBox(0, 0, layout.width, layout.height), FACE);
        if (!layout.fits) {
            painter.tooSmall();
            return;
        }
        painter.header();
        if (layout.view == DispatchLayout.View.MONITOR) {
            painter.map(fresh);
            return;
        }
        if (layout.alertPanel != null) {
            painter.alerts();
        }
        if (layout.chartPanel != null) {
            painter.chart();
        }
        if (layout.stationPanel != null) {
            painter.stations(fresh);
        }
        painter.operation();
        painter.detail();
    }

    private void tooSmall() {
        float w = layout.width, h = layout.height;
        text(label("system") + " ・ " + label("view." + view(layout.view)), WHITE, new BoardBox(.1f, h * .18f, w - .2f, h * .2f), BoardCanvas.Align.CENTER, .7f);
        text(label("too_small", layout.view.minWidth, layout.view.minHeight), YELLOW,
            new BoardBox(.1f, h * .44f, w - .2f, h * .15f), BoardCanvas.Align.CENTER, .7f);
        text(label("board_size", (int) w, (int) h), SOFT, new BoardBox(.1f, h * .63f, w - .2f, h * .12f), BoardCanvas.Align.CENTER, .7f);
    }

    // ---- header ----

    private void header() {
        canvas.rect(new BoardBox(layout.header.x(), layout.header.bottom() - .012f * s, layout.header.w(), .012f * s), TRACK_EDGE);
        if (layout.linePrevious != null && data.lineChoice() && !data.enabled()) {
            canvas.arrow(layout.linePrevious, false, WHITE);
            canvas.arrow(layout.lineNext, true, WHITE);
        }
        var title = layout.title;
        float mark = .07f * s;
        canvas.rect(new BoardBox(title.x(), title.centerY() - title.h() * .3f, mark, title.h() * .6f), 0xff000000 | data.color());
        String name = data.line().isEmpty() ? label(data.lineChoice() ? "choose" : "system") : data.line();
        text(name, data.line().isEmpty() ? SOFT : WHITE, new BoardBox(title.x() + mark * 2.2f, title.y(), title.w() - mark * 2.2f, title.h()),
            BoardCanvas.Align.LEFT, .66f);
        String status = label("choose".equals(data.status()) ? "unset" : data.status());
        float dot = .1f * s;
        canvas.rect(new BoardBox(layout.status.x(), layout.status.centerY() - dot / 2, dot, dot), statusColor(data.status()));
        text(status, WHITE, new BoardBox(layout.status.x() + .16f * s, layout.status.y(), layout.status.w() - .16f * s, layout.status.h()),
            BoardCanvas.Align.LEFT, .72f);
        text(label("trains", data.trains().size()), SOFT, layout.trainCount, BoardCanvas.Align.RIGHT, .56f);
        text(data.time(), WHITE, layout.clock, BoardCanvas.Align.RIGHT, .66f);
        if (layout.serviceSetup != null) {
            canvas.outline(layout.serviceSetup, PLATFORM, .012f * s);
            text(label("service_setup"), WHITE, layout.serviceSetup, BoardCanvas.Align.CENTER, .63f);
        }
    }

    // ---- line map ----

    private void map(boolean fresh) {
        if (layout.toolbar != null) {
            if (layout.patternLabel != null) {
                canvas.arrow(layout.patternPrevious, false, WHITE);
                canvas.arrow(layout.patternNext, true, WHITE);
                text(label("pattern", data.pattern() + 1, data.patterns()), WHITE, layout.patternLabel, BoardCanvas.Align.CENTER, .58f);
            }
            if (layout.stripCaption != null) {
                text(label("off_map"), SOFT, layout.stripCaption, BoardCanvas.Align.LEFT, .58f);
                if (fresh) {
                    for (var slot : layout.stripTrains) {
                        var train = data.trains().get(slot.index());
                        var box = slot.tag();
                        if (train.selected()) {
                            canvas.outline(box, YELLOW, .014f * s);
                        }
                        float square = box.h() * .42f;
                        canvas.rect(new BoardBox(box.x() + .05f * s, box.centerY() - square / 2, square, square), stateColor(train.state()));
                        text(name(train), train.selected() ? YELLOW : WHITE,
                            new BoardBox(box.x() + .1f * s + square, box.y(), box.w() - .14f * s - square, box.h()), BoardCanvas.Align.LEFT, .66f);
                    }
                    if (layout.stripHidden > 0 && !layout.stripTrains.isEmpty()) {
                        var last = layout.stripTrains.getLast().tag();
                        text("+" + layout.stripHidden, SOFT, new BoardBox(last.right() + .04f * s, last.y(), .4f * s, last.h()), BoardCanvas.Align.LEFT, .66f);
                    }
                }
            }
        }
        if (layout.diagram) {
            diagram(fresh);
            return;
        }
        if (layout.stations.isEmpty()) {
            String key = data.line().isEmpty() ? data.lineChoice() ? "choose_hint" : "no_lines"
                : data.trains().isEmpty() ? "no_trains" : "no_pattern";
            text(label(key), SOFT, new BoardBox(layout.map.x(), layout.map.centerY() - .18f * s, layout.map.w(), .36f * s), BoardCanvas.Align.CENTER, .6f);
            return;
        }
        if (layout.pagePrevious != null) {
            canvas.arrow(layout.pagePrevious, false, layout.page > 0 ? WHITE : FAINT);
            canvas.arrow(layout.pageNext, true, layout.page < layout.pages - 1 ? WHITE : FAINT);
            var next = layout.pageNext;
            text((layout.page + 1) + "/" + layout.pages, SOFT, new BoardBox(next.x(), next.bottom() + .02f * s, next.w(), .18f * s), BoardCanvas.Align.CENTER, .7f);
        }
        boolean folded = layout.turn >= 0;
        float band = .058f * s, core = .026f * s;
        var first = layout.stations.getFirst();
        float trackGap = folded ? first.lower() - first.upper() : Float.MAX_VALUE;
        platformHeight = Math.min(PLATFORM_HEIGHT * s, trackGap * .6f);
        for (var row : layout.rows) {
            track(row.x0(), row.x1(), row.upper(), band, core);
            if (folded) {
                track(row.x0(), row.x1(), row.lower(), band, core);
            }
        }
        for (var station : layout.stations) {
            if (folded && station.outbound() == station.inbound()) {
                canvas.rect(new BoardBox(station.x() - band * .3f, station.upper(), band * .6f, station.lower() - station.upper()), WHITE);
            }
        }
        if (fresh) {
            // Routes stop at the next platform frame; occupied track is drawn over both later.
            for (var slot : layout.trains) {
                var train = data.trains().get(slot.index());
                if ("running".equals(train.state()) && !train.atStation()) {
                    route(slot, band);
                }
            }
        }
        // One size for every station name and every train label, so that short names do not stand out.
        float names = Float.MAX_VALUE;
        for (var station : layout.stations) {
            names = Math.min(names, fit(data.stops().get(station.outbound()).name(), station.name(), .62f));
        }
        for (var slot : layout.trains) {
            var train = data.trains().get(slot.index());
            var lines = lines(slot);
            labelName = Math.min(labelName, captionFit(train, lines[0]));
            labelState = Math.min(labelState, fit(DispatchLayout.chip(train) ? label(train.state()) : train.kmh() + " km/h", lines[1], .8f));
        }
        for (var station : layout.stations) {
            boolean upper = data.stops().get(station.outbound()).selected(), lower = data.stops().get(station.inbound()).selected();
            boolean terminus = folded && station.outbound() == station.inbound();
            if (terminus) {
                platform(station.x(), station.upper(), station.lower(), 1, upper);
            } else {
                platform(station.x(), station.upper(), station.upper(), 1, upper);
                if (folded) {
                    platform(station.x(), station.lower(), station.lower(), 2, lower);
                }
            }
            var stop = data.stops().get(station.outbound());
            canvas.text(stop.name(), upper || lower ? YELLOW : WHITE, station.name(), BoardCanvas.Align.CENTER, names);
        }
        if (!fresh) {
            return;
        }
        for (var slot : layout.trains) {
            var train = data.trains().get(slot.index());
            occupied(slot.x(), slot.y(), train.atStation() ? platformWidth() * .62f : occupancy(), band, false);
        }
        DispatchLayout.TrainSlot chosen = null;
        for (var slot : layout.trains) {
            if (data.trains().get(slot.index()).selected()) {
                chosen = slot;
            } else {
                train(data.trains().get(slot.index()), slot);
            }
        }
        if (chosen != null) {
            train(data.trains().get(chosen.index()), chosen);
        }
    }

    /** A plain white track line. */
    private void track(float x0, float x1, float y, float band, float core) {
        canvas.rect(new BoardBox(x0, y - band * .3f, x1 - x0, band * .6f), WHITE);
    }

    private float step() {
        return layout.step();
    }

    private float platformWidth() {
        return layout.platformWidth();
    }

    /** Length of the red occupied section under a train between stations. */
    private float occupancy() {
        return Math.min(step() * .18f, .24f * s);
    }

    /**
     * A platform on the track: a framed box the track runs into, with the track number in a small box to its left. A
     * folded line's terminus spans both tracks.
     */
    private void platform(float x, float top, float bottom, int number, boolean selected) {
        float w = platformWidth(), h = platformHeight;
        var box = new BoardBox(x - w / 2, top - h / 2, w, bottom - top + h);
        canvas.rect(box, FACE);
        canvas.outline(box, selected ? YELLOW : PLATFORM, (selected ? .02f : .01f) * s);
    }

    /** Platform frame height, the track number box beside it and the gap between them, in units of the board scale. */
    private static final float PLATFORM_HEIGHT = .12f;

    /** Red track under a train; a selected train is bracketed in yellow. */
    private void occupied(float x, float y, float length, float band, boolean selected) {
        if (selected) {
            float pad = .03f * s;
            canvas.outline(new BoardBox(x - length / 2 - pad, y - band / 2 - pad, length + 2 * pad, band + 2 * pad), YELLOW, .016f * s);
        }
        canvas.rect(new BoardBox(x - length / 2, y - band / 2, length, band), OCCUPIED);
    }

    /** The route set ahead of a running train: green track up to its next station, or to the end of the map row. */
    private void route(DispatchLayout.TrainSlot slot, float band) {
        float end = Float.NaN;
        for (var row : layout.rows) {
            if (row.upper() == slot.y() || row.lower() == slot.y()) {
                end = slot.direction() > 0 ? row.x1() : row.x0();
            }
        }
        if (Float.isNaN(end)) {
            return;
        }
        // A route ends where the next platform begins; the track number box stands on the left of each platform.
        float half = platformWidth() / 2, left = half;
        for (var station : layout.stations) {
            if (station.upper() != slot.y() && station.lower() != slot.y()) {
                continue;
            }
            if (slot.direction() > 0 && station.x() > slot.x() + half && station.x() - left < end) {
                end = station.x() - left;
            } else if (slot.direction() < 0 && station.x() < slot.x() - half && station.x() + half > end) {
                end = station.x() + half;
            }
        }
        float from = slot.x() + slot.direction() * occupancy() / 2;
        float x0 = Math.min(from, end), x1 = Math.max(from, end);
        if (x1 > x0) {
            canvas.rect(new BoardBox(x0, slot.y() - band * .3f, x1 - x0, band * .6f), ROUTE);
        }
    }

    /** Share of a train label taken by its caption; the speed or state line takes the rest. */
    private static final float NAME_SHARE = .58f;

    /** The caption line next to the track and the speed or state line beyond it. */
    private static BoardBox[] lines(DispatchLayout.TrainSlot slot) {
        var tag = slot.tag();
        float h = tag.h() * NAME_SHARE;
        var first = slot.direction() > 0 ? new BoardBox(tag.x(), tag.bottom() - h, tag.w(), h) : new BoardBox(tag.x(), tag.y(), tag.w(), h);
        var second = slot.direction() > 0 ? new BoardBox(tag.x(), tag.y(), tag.w(), tag.h() - h) : new BoardBox(tag.x(), first.bottom(), tag.w(), tag.h() - h);
        return new BoardBox[] {first, second};
    }

    /** A small marker on the track and, beside it, the train's name, service and destination over its speed or state. */
    private void train(DispatchPanel.Train train, DispatchLayout.TrainSlot slot) {
        marker(train, slot.x(), slot.y());
        var lines = lines(slot);
        var second = lines[1];
        caption(train, lines[0], labelName);
        boolean notable = DispatchLayout.chip(train);
        canvas.text(notable ? label(train.state()) : train.kmh() + " km/h", notable ? stateColor(train.state()) : SOFT,
            second, BoardCanvas.Align.LEFT, labelState);
    }

    /** The train's marker on its track, outlined in yellow when it is selected and in its state colour when it needs attention. */
    private void marker(DispatchPanel.Train train, float x, float y) {
        float w = .15f * s, h = .09f * s;
        var body = new BoardBox(x - w / 2, y - h / 2, w, h);
        if (train.selected()) {
            float pad = .025f * s;
            canvas.rect(new BoardBox(body.x() - pad, body.y() - pad, body.w() + 2 * pad, body.h() + 2 * pad), YELLOW);
        } else if (DispatchLayout.chip(train)) {
            float pad = .016f * s;
            canvas.rect(new BoardBox(body.x() - pad, body.y() - pad, body.w() + 2 * pad, body.h() + 2 * pad), stateColor(train.state()));
        }
        canvas.rect(body, TRAIN_BODY);
        int band = train.run().color() != 0 ? 0xff000000 | train.run().color() : 0xff4c8a3c;
        canvas.rect(new BoardBox(body.x(), body.centerY() - h * .16f, w, h * .32f), band);
        if (train.held()) {
            canvas.rect(new BoardBox(body.x(), body.y(), h * .5f, h), RED);
        }
    }

    /** Name, service and destination in one line: the name in white, the service in its colour, then the destination. */
    private void caption(DispatchPanel.Train train, BoardBox box, float em) {
        var parts = new java.util.ArrayList<String>();
        var colors = new java.util.ArrayList<Integer>();
        int main = train.selected() ? YELLOW : WHITE;
        if (!train.name().isEmpty()) {
            parts.add(train.name());
            colors.add(main);
        }
        if (!train.run().service().isEmpty()) {
            parts.add(train.run().service());
            colors.add(train.run().color() != 0 ? brighten(0xff000000 | train.run().color()) : SOFT);
        }
        parts.add(train.destination().isEmpty() ? label("bound_unknown") : train.destination());
        colors.add(main);
        var font = Minecraft.getInstance().font;
        float x = box.x();
        for (int i = 0; i < parts.size(); i++) {
            String part = (i == 0 ? "" : " ") + parts.get(i);
            float width = font.width(Component.literal(part).withStyle(style -> style.withFont(FONT)).getVisualOrderText()) * em / EM;
            float room = box.right() - x;
            if (room <= 0) {
                break;
            }
            canvas.text(part, colors.get(i), new BoardBox(x, box.y(), Math.min(width, room), box.h()), BoardCanvas.Align.LEFT, em * Math.min(1, room / Math.max(1e-4f, width)));
            x += width;
        }
    }

    /** Service colours are chosen for printed signs; lift dark ones so they read on the slate face. */
    private static int brighten(int argb) {
        int r = argb >> 16 & 0xff, g = argb >> 8 & 0xff, b = argb & 0xff;
        int lightest = Math.max(r, Math.max(g, b));
        if (lightest >= 0xb0) {
            return argb;
        }
        float k = (float) 0xc8 / Math.max(1, lightest);
        return 0xff000000 | Math.min(255, (int) (r * k)) << 16 | Math.min(255, (int) (g * k)) << 8 | Math.min(255, (int) (b * k));
    }

    /** The font size that fits a train's whole caption into its line. */
    private float captionFit(DispatchPanel.Train train, BoardBox box) {
        String text = (train.name().isEmpty() ? "" : train.name() + " ") + (train.run().service().isEmpty() ? "" : train.run().service() + " ")
            + (train.destination().isEmpty() ? label("bound_unknown") : train.destination());
        return fit(text, box, .78f);
    }

    // ---- track diagram ----

    /** A physical route as a track diagram: one row of tracks per run of stations, read left to right. */
    private void diagram(boolean fresh) {
        if (layout.diagramRows.isEmpty()) {
            text(label("no_pattern"), SOFT, new BoardBox(layout.map.x(), layout.map.centerY() - .18f * s, layout.map.w(), .36f * s), BoardCanvas.Align.CENTER, .6f);
            return;
        }
        if (layout.pagePrevious != null) {
            canvas.arrow(layout.pagePrevious, false, layout.page > 0 ? WHITE : FAINT);
            canvas.arrow(layout.pageNext, true, layout.page < layout.pages - 1 ? WHITE : FAINT);
            var next = layout.pageNext;
            text((layout.page + 1) + "/" + layout.pages, SOFT, new BoardBox(next.x(), next.bottom() + .02f * s, next.w(), .18f * s), BoardCanvas.Align.CENTER, .7f);
        }
        var diagram = data.diagram();
        float k = layout.laneScale;
        for (var bar : layout.unknownPlatformBars) {
            canvas.rect(bar, FAINT);
        }
        for (var bar : layout.platformBars) {
            canvas.rect(bar, PLATFORM);
        }
        drawTracks(canvas, layout, fresh);
        drawContinuations();
        // One name size for the station boxes; the narrower boxes beside passing tracks shrink their names on their own.
        float names = Float.MAX_VALUE;
        for (var platform : layout.platforms) {
            if (platform.box().w() >= layout.diagramRows.getFirst().step() * .6f) {
                names = Math.min(names, fit(platform.name(), inset(platform.box()), .62f));
            }
        }
        for (var platform : layout.platforms) {
            var box = platform.box();
            canvas.outline(box, platform.selected() ? YELLOW : PLATFORM, (platform.selected() ? .018f : .009f) * s);
            canvas.text(platform.name(), platform.selected() ? YELLOW : WHITE, inset(box), BoardCanvas.Align.CENTER, Math.min(names, fit(platform.name(), inset(box), .62f)));
        }
        if (!fresh) {
            return;
        }
        float lamp = .026f * s * Math.min(1, k), reach = .075f * s * k;
        for (var row : layout.diagramRows) {
            for (var signal : diagram.signals()) {
                float y = row.y(signal.lane());
                if (!signal.visible() || !row.shows(signal.x()) || Float.isNaN(y)) {
                    continue;
                }
                int color = switch (signal.aspect()) {
                    case DispatchDiagram.PROCEED -> PROCEED;
                    case DispatchDiagram.CAUTION -> ROUTE;
                    default -> OCCUPIED;
                };
                canvas.circle(row.x(signal.x()), signal.outbound() ? y - reach : y + reach, lamp, color);
            }
        }
        for (var slot : layout.trains) {
            labelName = Math.min(labelName, captionFit(data.trains().get(slot.index()), slot.tag()));
        }
        DispatchLayout.TrainSlot chosen = null;
        for (var slot : layout.trains) {
            if (data.trains().get(slot.index()).selected()) {
                chosen = slot;
            } else {
                mark(slot);
            }
        }
        if (chosen != null) {
            mark(chosen);
        }
    }

    private record JunctionLabel(String name, int color, boolean right) { }

    private void drawContinuations() {
        for (var row : layout.diagramRows) {
            var labels = new java.util.LinkedHashMap<Integer, java.util.LinkedHashSet<JunctionLabel>>();
            float size = Math.min(.21f * s, row.step() * .18f);
            for (var continuation : data.diagram().continuations()) {
                float y = row.y(continuation.lane());
                int column = Math.clamp(Math.round(continuation.x()), 0, data.diagram().columns() - 1);
                if (column < row.first() || column > row.last() || Float.isNaN(y)) {
                    continue;
                }
                float x = row.x(continuation.x());
                boolean right = continuation.right();
                int color = continuation.color() == 0 ? WHITE : junctionColor(continuation.color());
                float tip = Math.clamp(x + (right ? 1.55f : -1.55f) * size, row.left() + size, row.right() - size);
                float head = tip + (right ? -.55f : .55f) * size;
                canvas.line(x, y, head, y, size * .23f, color);
                canvas.arrow(new BoardBox(Math.min(tip, head), y - size * .37f, size * .55f, size * .74f), right, color);
                labels.computeIfAbsent(column, unused -> new java.util.LinkedHashSet<>())
                    .add(new JunctionLabel(continuation.line(), color, right));
            }
            for (var label : labels.entrySet()) {
                int count = label.getValue().size();
                float width = row.step() * .94f / count;
                float height = .21f * s * layout.laneScale;
                float x = row.x(label.getKey()) - width * count / 2;
                for (var route : label.getValue()) {
                    String name = route.right() ? route.name() + " →" : "← " + route.name();
                    var box = new BoardBox(x, row.top() + .03f * s, width * .97f, height);
                    canvas.rect(box, 0xff282d32);
                    canvas.text(name, route.color(), inset(box), BoardCanvas.Align.CENTER, fit(name, inset(box), .78f));
                    x += width;
                }
            }
        }
    }

    private static int junctionColor(int color) {
        int r = 64 + (color >> 16 & 0xff) * 3 / 4;
        int g = 64 + (color >> 8 & 0xff) * 3 / 4;
        int b = 64 + (color & 0xff) * 3 / 4;
        return 0xff000000 | r << 16 | g << 8 | b;
    }

    private record TrackPoint(int x, int lane) {
        static TrackPoint at(float x, float lane) {
            return new TrackPoint(Math.round(x * 100_000), Math.round(lane * 100_000));
        }
    }

    static void drawTracks(BoardCanvas canvas, DispatchLayout layout, boolean fresh) {
        var diagram = layout.panel.diagram();
        float scale = layout.unit * layout.laneScale;
        float thick = .034f * scale, gap = .016f * scale;
        var boundaries = new HashSet<TrackPoint>();
        for (var signal : diagram.signals()) {
            boundaries.add(TrackPoint.at(signal.x(), signal.lane()));
        }
        for (var row : layout.diagramRows) {
            for (var link : diagram.links()) {
                track(canvas, row, link.x0(), link.lane0(), link.x1(), link.lane1(), thick, gap, boundaries,
                    fresh ? blockColor(link.state()) : WHITE);
            }
            for (var segment : diagram.segments()) {
                track(canvas, row, segment.x0(), segment.lane(), segment.x1(), segment.lane(), thick, gap, boundaries,
                    fresh ? blockColor(segment.state()) : WHITE);
            }
        }
    }

    private static void track(BoardCanvas canvas, DispatchLayout.DiagramRow row, float a, float laneA, float b, float laneB,
                              float thick, float gap, Set<TrackPoint> boundaries, int color) {
        boolean fromLeft = a <= b;
        float left = fromLeft ? a : b, right = fromLeft ? b : a;
        float leftLane = fromLeft ? laneA : laneB, rightLane = fromLeft ? laneB : laneA;
        float clippedLeft = Math.max(left, row.first() - .5f), clippedRight = Math.min(right, row.last() + .5f);
        float yLeft = row.y(leftLane), yRight = row.y(rightLane);
        if (clippedRight < clippedLeft || Float.isNaN(yLeft) || Float.isNaN(yRight)
                || clippedRight == clippedLeft && (left != right || yLeft == yRight)) {
            return;
        }
        float x0 = row.x(clippedLeft), x1 = row.x(clippedRight);
        float rise = left == right ? 0 : (yRight - yLeft) / (right - left);
        float y0 = yLeft + (clippedLeft - left) * rise;
        float y1 = yRight - (right - clippedRight) * rise;
        boolean cutLeft = left == clippedLeft && boundaries.contains(TrackPoint.at(left, leftLane));
        boolean cutRight = right == clippedRight && boundaries.contains(TrackPoint.at(right, rightLane));
        float dx = x1 - x0, dy = y1 - y0;
        float trim = Math.min(.25f, gap / (2 * (float) Math.hypot(dx, dy)));
        canvas.line(x0 + (cutLeft ? dx * trim : 0), y0 + (cutLeft ? dy * trim : 0),
            x1 - (cutRight ? dx * trim : 0), y1 - (cutRight ? dy * trim : 0), thick, color);
        // Cap the angled strokes at ordinary joins so the outside of a bend stays filled.
        if (y0 != y1) {
            if (!cutLeft && left == clippedLeft) {
                canvas.circle(x0, y0, thick / 2, color);
            }
            if (!cutRight && right == clippedRight) {
                canvas.circle(x1, y1, thick / 2, color);
            }
        }
    }

    private void mark(DispatchLayout.TrainSlot slot) {
        var train = data.trains().get(slot.index());
        // A thin leader from the marker to its label, which stands beyond the outer track.
        var tag = slot.tag();
        float end = slot.direction() > 0 ? tag.bottom() : tag.y();
        float x = Math.clamp(slot.x(), tag.x() + .02f * s, tag.right() - .02f * s);
        canvas.line(slot.x(), slot.y(), x, end, .008f * s, train.selected() ? YELLOW : FAINT);
        marker(train, slot.x(), slot.y());
        caption(train, slot.tag(), labelName);
    }

    private BoardBox inset(BoardBox box) {
        float pad = Math.min(box.h() * .1f, .03f * s);
        return new BoardBox(box.x() + pad, box.y(), Math.max(0, box.w() - 2 * pad), box.h());
    }

    private static int blockColor(int state) {
        return switch (state) {
            case DispatchDiagram.OCCUPIED -> OCCUPIED;
            case DispatchDiagram.RESERVED -> ROUTE;
            case DispatchDiagram.UNKNOWN -> UNREAD;
            case DispatchDiagram.CLOSED -> 0xffed75e5;
            default -> WHITE;
        };
    }

    // ---- lower panels ----

    private void panel(BoardBox box, String title) {
        panel(box, title, RULE);
    }

    private void panel(BoardBox box, String title, int frame) {
        canvas.outline(box, frame, .012f * s);
        text(title, SOFT, new BoardBox(box.x() + .08f * s, box.y() + .02f * s, box.w() - .16f * s, .22f * s), BoardCanvas.Align.LEFT, .68f);
    }

    private void alerts() {
        // Like the notices on the control-room wall, the panel is framed in red while a red alert stands.
        boolean urgent = layout.alerts.stream().anyMatch(alert -> alert.level() == 2);
        panel(layout.alertPanel, label("panel_alerts"), urgent ? RED : RULE);
        if (layout.alerts.isEmpty()) {
            var first = layout.alertPanel;
            text(label("alert_none"), GREEN, new BoardBox(first.x() + .1f * s, first.y() + .3f * s, first.w() - .2f * s, .2f * s), BoardCanvas.Align.LEFT, .7f);
            return;
        }
        for (var alert : layout.alerts) {
            var box = alert.box();
            int color = alert.level() == 2 ? RED : alert.level() == 1 ? YELLOW : DIM;
            float dot = box.h() * .32f;
            canvas.rect(new BoardBox(box.x() + .02f * s, box.centerY() - dot / 2, dot, dot), color);
            String text;
            if (alert.train() < 0) {
                text = label("alert_" + alert.key());
            } else {
                var train = data.trains().get(alert.train());
                text = name(train) + "  " + (alert.key().equals("delay") ? label("alert_delay", duration(train.delay())) : label(alert.key()));
                if (!alert.detail().isEmpty()) {
                    text += "  " + label(train.atStation() ? "near_at" : "near_next", alert.detail());
                }
            }
            text(text, alert.level() == 0 ? DIM : WHITE, new BoardBox(box.x() + dot + .08f * s, box.y(), box.w() - dot - .08f * s, box.h()),
                BoardCanvas.Align.LEFT, .7f);
        }
        if (layout.hiddenAlerts > 0) {
            var last = layout.alerts.getLast().box();
            text(label("alert_more", layout.hiddenAlerts), SOFT, new BoardBox(last.x(), last.bottom() + .02f * s, last.w(), last.h()), BoardCanvas.Align.RIGHT, .7f);
        }
    }

    private void chart() {
        panel(layout.chartPanel, label("panel_interval"));
        var area = layout.chart;
        float axis = .4f * s, foot = .18f * s;
        var plot = new BoardBox(area.x() + axis, area.y() + .04f * s, area.w() - axis - .04f * s, area.h() - foot - .06f * s);
        long target = data.interval();
        long top = target * 2;
        for (var stop : data.stops()) {
            top = Math.max(top, stop.gap());
        }
        top = (top + 59) / 60 * 60;
        for (int i = 0; i <= 2; i++) {
            float y = plot.bottom() - plot.h() * i / 2;
            canvas.rect(new BoardBox(plot.x(), y - .005f * s, plot.w(), .01f * s), i == 0 ? WHITE : FAINT);
            text(String.valueOf(top * i / 2), SOFT, new BoardBox(area.x(), y - .08f * s, axis - .05f * s, .16f * s), BoardCanvas.Align.RIGHT, .7f);
        }
        int n = data.stops().size();
        if (n > 0) {
            float slot = plot.w() / n, bar = Math.min(slot * .55f, .24f * s);
            for (int i = 0; i < n; i++) {
                var stop = data.stops().get(i);
                float x = plot.x() + slot * (i + .5f) - bar / 2;
                if (stop.gap() < 0) {
                    canvas.rect(new BoardBox(x, plot.bottom() - .015f * s, bar, .015f * s), FAINT);
                    continue;
                }
                float h = plot.h() * Math.min(1, (float) stop.gap() / top);
                boolean off = stop.gap() < target * .9 || stop.gap() > target * 1.1;
                canvas.rect(new BoardBox(x, plot.bottom() - h, bar, h), stop.selected() ? YELLOW : off ? ORANGE : BLUE);
            }
        }
        float y = plot.bottom() - plot.h() * target / top;
        canvas.rect(new BoardBox(plot.x(), y - .007f * s, plot.w(), .014f * s), YELLOW);
        text(label("chart_target", target), YELLOW, new BoardBox(plot.x(), y - .19f * s, plot.w(), .15f * s), BoardCanvas.Align.RIGHT, .7f);
        text(label("chart_axis"), SOFT, new BoardBox(plot.x(), plot.bottom() + .03f * s, plot.w(), foot - .02f * s), BoardCanvas.Align.LEFT, .7f);
    }

    private void stations(boolean fresh) {
        panel(layout.stationPanel, label("panel_stations"));
        var head = layout.stationHeader;
        float c1 = head.w() * .34f, c2 = head.w() * .3f;
        text(label("col_station"), SOFT, new BoardBox(head.x(), head.y(), c1, head.h()), BoardCanvas.Align.LEFT, .64f);
        text(label("col_platform"), SOFT, new BoardBox(head.x() + c1, head.y(), c2, head.h()), BoardCanvas.Align.LEFT, .64f);
        text(label("col_next"), SOFT, new BoardBox(head.x() + c1 + c2, head.y(), head.w() - c1 - c2, head.h()), BoardCanvas.Align.LEFT, .64f);
        int n = data.stops().size();
        for (var row : layout.stationRows) {
            var box = row.box();
            var stop = data.stops().get(row.stop());
            canvas.rect(new BoardBox(box.x(), box.bottom() - .008f * s, box.w(), .008f * s), FAINT);
            String name = stop.name();
            if (layout.turn >= 0) {
                float[] at = layout.column(row.stop());
                if (at[0] > 0 && at[0] < n / 2f) {
                    name += at[1] == 0 ? " →" : " ←";
                }
            }
            text(name, stop.selected() ? YELLOW : WHITE, new BoardBox(box.x() + .04f * s, box.y(), c1 - .06f * s, box.h()), BoardCanvas.Align.LEFT, .72f);
            if (!fresh) {
                continue;
            }
            String present = "—", coming = "—";
            int best = Integer.MAX_VALUE;
            for (var train : data.trains()) {
                if (!train.onMap() || n == 0) {
                    continue;
                }
                int at = Math.floorMod(Math.round(train.position()), n);
                int next = Math.floorMod((int) Math.ceil(train.position() - 1e-3f), n);
                if (train.atStation() && at == row.stop()) {
                    present = name(train);
                } else if (!train.atStation() && next == row.stop() && train.eta() >= 0 && train.eta() < best) {
                    best = train.eta();
                    coming = name(train) + "  " + duration(train.eta());
                }
            }
            text(present, "—".equals(present) ? FAINT : WHITE, new BoardBox(box.x() + c1, box.y(), c2 - .05f * s, box.h()), BoardCanvas.Align.LEFT, .72f);
            text(coming, "—".equals(coming) ? FAINT : SOFT, new BoardBox(box.x() + c1 + c2, box.y(), box.w() - c1 - c2 - .05f * s, box.h()),
                BoardCanvas.Align.LEFT, .72f);
        }
    }

    private void operation() {
        panel(layout.operationPanel, label("panel_operation"));
        value(layout.intervalLabel, label("interval", data.interval()));
        button(layout.intervalDown, "−", true, 0);
        button(layout.intervalUp, "+", true, 0);
        value(layout.dwellLabel, label("line_dwell", data.dwell()));
        button(layout.dwellDown, "−", true, 0);
        button(layout.dwellUp, "+", true, 0);
        button(layout.control, label(data.enabled() ? "disable" : "enable"), !data.line().isEmpty() && !data.stopped(), 0);
        String stop = data.stopped() ? "resume" : data.confirm() ? "confirm" : "stop";
        button(layout.lineStop, label(stop), data.enabled(), data.stopped() ? 0 : 2);
    }

    private void detail() {
        var info = layout.detailInfo;
        float row = info.h() / 4;
        switch (layout.selection) {
            case TRAIN -> {
                var train = data.selectedTrain();
                panel(layout.detailPanel, label("panel_train"));
                var run = train.run();
                text(joined(run.service(), name(train)), YELLOW, new BoardBox(info.x(), info.y(), info.w(), row * 1.2f), BoardCanvas.Align.LEFT, .82f);
                String where = train.stop().isEmpty() ? "" : label(train.atStation() ? "now_at" : "now_before", train.stop());
                var protection = train.protection();
                String technical = protectionText(protection);
                if (!technical.isEmpty() && !train.coordinates().isEmpty()) {
                    where = joined(where, train.coordinates());
                }
                if (!run.section().isEmpty()) {
                    where = run.target() > 0 ? joined(run.section(), label("section_count", run.actual(), run.target(), run.period())) : run.section();
                    if (run.unresolved()) {
                        where = joined(where, label("section_unresolved"));
                    }
                }
                boolean singleWait = !run.singleTrack().isEmpty() && !"single_track".equals(run.singleTrack());
                if ("single_track".equals(run.singleTrack())) {
                    where = joined(where, label(run.singleTrack()));
                }
                text(where, run.unresolved() || run.target() > 0 && run.actual() < run.target() ? YELLOW : WHITE,
                    new BoardBox(info.x(), info.y() + row * 1.25f, info.w(), row * .9f), BoardCanvas.Align.LEFT, .74f);
                String speed = train.kmh() + " km/h";
                if (protection.limit() >= 0) {
                    speed = joined(speed, label("speed_limit", protection.limit()));
                }
                if (protection.nextLimit() == DispatchPanel.Protection.LIFTED) {
                    speed = joined(speed, label("next_limit_end"));
                } else if (protection.nextLimit() >= 0) {
                    speed = joined(speed, label("next_limit", protection.nextLimit()));
                }
                boolean showSingleWait = singleWait && !protection.signalWait() && !train.held();
                String state = showSingleWait ? run.singleTrack() : train.state();
                int statusColor = showSingleWait ? YELLOW : stateColor(train.state());
                String status = joined(speed, label(state));
                // A standing train shows when it leaves on the last row, or after its state when that row carries ATS details.
                String departure = !train.atStation() || train.held() ? ""
                    : train.eta() >= 0 ? label("depart_in", duration(train.eta())) : label("depart_unknown");
                boolean departureRow = !departure.isEmpty() && technical.isEmpty() && run.pending().isEmpty();
                if (!departureRow) {
                    status = joined(status, departure);
                }
                text(status, statusColor == DIM ? SOFT : statusColor,
                    new BoardBox(info.x(), info.y() + row * 2.15f, info.w(), row * .9f), BoardCanvas.Align.LEFT, .74f);
                text(departureRow ? departure : technical.isEmpty() && !run.pending().isEmpty() ? label("destination_pending", run.pending())
                    : technical.isEmpty() ? train.coordinates() : technical,
                    departureRow ? WHITE : protection.ats() == DispatchPanel.Protection.ATS_BRAKING || protection.signal() == 3 ? RED
                        : technical.isEmpty() ? DIM : SOFT,
                    new BoardBox(info.x(), info.y() + row * 3.05f, info.w(), row * .9f), BoardCanvas.Align.LEFT, .74f);
                boolean usable = data.enabled() && train.controllable();
                button(layout.primary, label(train.held() ? "train_resume" : "train_hold"), usable, train.held() ? 0 : 1);
                button(layout.depart, label("depart_now"), usable && train.atStation() && !train.held(), 1);
                if (layout.destinationQueue != null) {
                    button(layout.destinationQueue, label("destination_queue", run.choice()), usable, 0);
                }
                if (layout.destinationNext != null) {
                    button(layout.destinationNext, "›", usable, 0);
                }
                button(layout.clear, label("deselect"), true, 0);
            }
            case STATION -> {
                int index = data.selectedStop();
                var stop = data.stops().get(index);
                panel(layout.detailPanel, label("panel_station"));
                text(stop.name(), YELLOW, new BoardBox(info.x(), info.y(), info.w(), row * 1.2f), BoardCanvas.Align.LEFT, .82f);
                String direction = "";
                if (layout.turn >= 0) {
                    float[] at = layout.column(index);
                    int n = data.stops().size();
                    if (at[0] > 0 && at[0] < n / 2f) {
                        direction = label("direction", data.stops().get(at[1] == 0 ? (layout.turn + n / 2) % n : layout.turn).name());
                    }
                }
                text(direction, SOFT, new BoardBox(info.x(), info.y() + row * 1.25f, info.w(), row * .9f), BoardCanvas.Align.LEFT, .74f);
                text(stop.gap() < 0 ? label("gap_unknown") : label("gap", stop.gap()), WHITE,
                    new BoardBox(info.x(), info.y() + row * 2.15f, info.w(), row * .9f), BoardCanvas.Align.LEFT, .74f);
                text(stop.dwell() >= 0 ? label("dwell_own") : label("dwell_line", data.dwell()), SOFT,
                    new BoardBox(info.x(), info.y() + row * 3.05f, info.w(), row * .9f), BoardCanvas.Align.LEFT, .74f);
                value(layout.valueLabel, label("dwell", stop.dwellOr(data.dwell())));
                button(layout.valueDown, "−5", true, 0);
                button(layout.valueUp, "+5", true, 0);
                button(layout.reset, label("dwell_reset"), stop.dwell() >= 0, 0);
                button(layout.clear, label("deselect"), true, 0);
            }
            case NONE -> {
                panel(layout.detailPanel, label("panel_train"));
                float w = info.w() + layout.primary.w();
                text(label("selected_none"), SOFT, new BoardBox(info.x(), info.y(), w, row), BoardCanvas.Align.LEFT, .74f);
                text(label("hint_train"), WHITE, new BoardBox(info.x(), info.y() + row * 1.2f, w, row), BoardCanvas.Align.LEFT, .74f);
                text(label("hint_station"), WHITE, new BoardBox(info.x(), info.y() + row * 2.2f, w, row), BoardCanvas.Align.LEFT, .74f);
            }
        }
    }

    private static String joined(String first, String next) {
        return first.isEmpty() ? next : next.isEmpty() ? first : first + " ・ " + next;
    }

    private static String protectionText(DispatchPanel.Protection protection) {
        String ats = switch (protection.ats()) {
            case DispatchPanel.Protection.ATS_ABSENT -> label("ats_absent");
            case DispatchPanel.Protection.ATS_OFF -> label("ats_off");
            case DispatchPanel.Protection.ATS_READY -> label("ats_ready");
            case DispatchPanel.Protection.ATS_BRAKING -> label("ats_braking");
            case DispatchPanel.Protection.ATS_CUT_OUT -> label("ats_cut_out");
            case DispatchPanel.Protection.TRACTION_AIR -> label("traction_air");
            case DispatchPanel.Protection.TRACTION_OFF -> label("traction_off");
            default -> "";
        };
        String signal = protection.signal() == 0 ? "" : label("signal_aspect." + protection.signal());
        if (!signal.isEmpty() && protection.signalDistance() >= 0) {
            signal = label("signal_distance", signal, protection.signalDistance());
        }
        return joined(ats, signal);
    }

    // ---- primitives ----

    private void value(BoardBox box, String value) {
        canvas.outline(box, FAINT, .01f * s);
        text(value, WHITE, pad(box), BoardCanvas.Align.CENTER, .66f);
    }

    /** @param kind 0 outlined, 1 the train action (yellow), 2 stopping the line (red) */
    private void button(BoardBox box, String value, boolean enabled, int kind) {
        if (!enabled) {
            canvas.outline(box, FAINT, .01f * s);
        } else if (kind == 1) {
            canvas.rect(box, YELLOW);
        } else if (kind == 2) {
            canvas.rect(box, data.confirm() ? 0xffff2a1a : 0xffd8291c);
        } else {
            canvas.outline(box, WHITE, .014f * s);
        }
        int color = !enabled ? FAINT : kind == 1 ? BLACK : WHITE;
        text(value, color, pad(box), BoardCanvas.Align.CENTER, .64f);
    }

    private BoardBox pad(BoardBox box) {
        float amount = Math.min(box.h() * .12f, .05f * s);
        return new BoardBox(box.x() + amount, box.y(), Math.max(0, box.w() - 2 * amount), box.h());
    }

    /** Text fitted into the box: its height is a share of the box, and wide text shrinks to fit. */
    private void text(String value, int argb, BoardBox box, BoardCanvas.Align align, float share) {
        if (value.isEmpty() || box.w() <= 0 || box.h() <= 0) {
            return;
        }
        canvas.text(value, argb, box, align, fit(value, box, share));
    }

    /** The font size, in blocks, that fits the text into the box at the given share of its height. */
    private static float fit(String value, BoardBox box, float share) {
        var font = Minecraft.getInstance().font;
        int width = Math.max(1, font.width(Component.literal(value).withStyle(style -> style.withFont(FONT)).getVisualOrderText()));
        return Math.min(box.h() * share / 9, box.w() / width) * EM;
    }

    /** Font units per em of the board font: the TTF is drawn 11 units tall in Minecraft's 9-unit lines. */
    static final float EM = BoardCanvas.EM;

    private static String name(DispatchPanel.Train train) {
        return train.destination().isEmpty() ? label("bound_unknown") : label("bound_for", train.destination());
    }

    /** Language key part of a view: {@code monitor} or {@code operation}. */
    static String view(DispatchLayout.View view) {
        return view == DispatchLayout.View.MONITOR ? "monitor" : "operation";
    }

    private static String label(String key, Object... arguments) {
        return DispatchPanel.label(key, arguments).getString();
    }

    private static String duration(int seconds) {
        return seconds >= 60 ? label("minutes_seconds", seconds / 60, seconds % 60) : label("seconds", seconds);
    }

    private static int statusColor(String status) {
        return switch (status) {
            case "running" -> GREEN;
            case "stopping" -> ORANGE;
            case "held", "offline" -> RED;
            default -> DIM;
        };
    }

    /** Fill of a train square by its state. */
    static int stateColor(String state) {
        return switch (state) {
            case "running" -> BLUE;
            case "station" -> GREEN;
            case "waiting", "priority_wait", "priority_release", "held", "stopping" -> ORANGE;
            case "signal", "stalled" -> RED;
            default -> DIM;
        };
    }
}
