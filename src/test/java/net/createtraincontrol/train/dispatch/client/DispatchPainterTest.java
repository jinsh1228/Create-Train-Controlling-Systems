package net.createtraincontrol.train.dispatch.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.createtraincontrol.train.dispatch.DispatchDiagram;
import net.createtraincontrol.train.dispatch.DispatchLayout;
import net.createtraincontrol.displayboard.BoardBox;
import net.createtraincontrol.train.dispatch.DispatchPanel;

import org.junit.jupiter.api.Test;

final class DispatchPainterTest {
    @Test
    void joinsTrackPiecesAndTurnoutsWithoutASignal() {
        var layout = layout(List.of());
        var canvas = new RecordingCanvas();
        DispatchPainter.drawTracks(canvas, layout, true);
        var row = layout.diagramRows.getFirst();
        var diagonal = canvas.lines.getFirst();
        var before = canvas.lines.get(1);
        var after = canvas.lines.get(2);
        var siding = canvas.lines.get(3);
        assertEquals(row.x(1), before.x1(), 1e-5f);
        assertEquals(before.x1(), after.x0(), 1e-5f, "Colour and graph joins share the same endpoint");
        assertEquals(diagonal.x1(), siding.x0(), 1e-5f);
        assertEquals(diagonal.y1(), siding.y0(), 1e-5f);
        assertTrue(canvas.caps.stream().anyMatch(cap -> Math.abs(cap.x() - siding.x0()) < 1e-5f
            && Math.abs(cap.y() - siding.y0()) < 1e-5f), "The turnout's angled corner is filled");
    }

    @Test
    void cutsTheStrokeAtThePhysicalBoundaryEvenWhenItsLampFacesTheOtherWay() {
        var layout = layout(List.of(new DispatchDiagram.Signal(1, DispatchDiagram.OUT_MAIN, true, DispatchDiagram.PROCEED),
            new DispatchDiagram.Signal(.8f, DispatchDiagram.SINGLE, false, DispatchDiagram.STOP, false)));
        var canvas = new RecordingCanvas();
        DispatchPainter.drawTracks(canvas, layout, true);
        var row = layout.diagramRows.getFirst();
        assertTrue(canvas.lines.get(1).x1() < row.x(1) && canvas.lines.get(2).x0() > row.x(1));
        assertTrue(canvas.lines.getFirst().x1() < row.x(.8f) && canvas.lines.get(3).x0() > row.x(.8f));
        assertTrue(canvas.caps.stream().noneMatch(cap -> Math.abs(cap.x() - row.x(.8f)) < 1e-5f),
            "The signal gap has no join cap");
        assertTrue(layout.panel.diagram().signals().stream().anyMatch(signal -> !signal.visible()),
            "The boundary survives the snapshot even when its lamp is hidden");
        assertEquals(DispatchPainter.OCCUPIED, canvas.lines.get(2).color());
    }

    private static DispatchLayout layout(List<DispatchDiagram.Signal> signals) {
        var diagram = new DispatchDiagram(3, List.of("A", "B", "C"),
            List.of(new DispatchDiagram.Segment(0, 1, DispatchDiagram.OUT_MAIN, DispatchDiagram.FREE, new UUID(0, 1)),
                new DispatchDiagram.Segment(1, 2, DispatchDiagram.OUT_MAIN, DispatchDiagram.OCCUPIED, new UUID(0, 2)),
                new DispatchDiagram.Segment(.8f, 1, DispatchDiagram.SINGLE, DispatchDiagram.FREE)),
            List.of(new DispatchDiagram.Link(.2f, DispatchDiagram.OUT_MAIN, .8f, DispatchDiagram.SINGLE, DispatchDiagram.FREE)),
            List.of(), signals, List.of());
        var panel = new DispatchPanel("Test line", 0, "running", "08:00", true, 120, true, false, false,
            0, 1, 0, 0, List.of(), List.of(), diagram);
        return new DispatchLayout(DispatchPanel.load(panel.save()), 9, 3, DispatchLayout.View.MONITOR);
    }

    private record Line(float x0, float y0, float x1, float y1, int color) { }
    private record Circle(float x, float y) { }

    private static final class RecordingCanvas implements net.createtraincontrol.displayboard.client.BoardCanvas {
        private final List<Line> lines = new ArrayList<>();
        private final List<Circle> caps = new ArrayList<>();

        @Override public void rect(BoardBox box, int argb) { }
        @Override public void outline(BoardBox box, int argb, float thickness) { }
        @Override public void circle(float x, float y, float radius, int argb) { caps.add(new Circle(x, y)); }
        @Override public void arrow(BoardBox box, boolean right, int argb) { }
        @Override public void line(float x0, float y0, float x1, float y1, float thickness, int argb) {
            lines.add(new Line(x0, y0, x1, y1, argb));
        }
        @Override public void text(String value, int argb, BoardBox box, net.createtraincontrol.displayboard.client.BoardCanvas.Align align, float em) { }
    }
}
