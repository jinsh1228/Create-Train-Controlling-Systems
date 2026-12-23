package net.createtraincontrol.client;

import com.simibubi.create.content.trains.track.BezierConnection.Segment;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TrackCantTest {
    private static final Vec3 EAST = new Vec3(1, 0, 0);
    private static final Vec3 SOUTH = new Vec3(0, 0, 1);

    @Test
    void outerRailIsHighInBothDirections() {
        for (int turn : new int[]{-1, 1}) {
            Vec3 a = EAST.add(SOUTH.scale(-turn * 0.1));
            Vec3 b = EAST.add(SOUTH.scale(turn * 0.1));
            for (int dir : new int[]{-1, 1}) {
                double angle = dir == 1 ? TrackCant.angle(a, b, .5) : TrackCant.angle(b.reverse(), a.reverse(), .5);
                Segment s = new Segment();
                s.derivative = EAST.scale(dir);
                s.normal = SOUTH.scale(-dir);
                TrackCant.bank(s, angle);
                assertEquals(Math.toRadians(6), Math.abs(angle), 1e-8);
                assertTrue(s.normal.y * s.normal.z * turn < 0);
                assertEquals(0, s.normal.dot(s.faceNormal), 1e-8);
                assertEquals(1, s.normal.length(), 1e-8);
            }
        }
    }

    @Test
    void straightGradeAndEndsStayLevel() {
        assertEquals(0, TrackCant.angle(EAST, EAST.add(0, 1, 0), .5));
        assertEquals(0, TrackCant.angle(EAST, Vec3.ZERO, .5));
        assertEquals(0, TrackCant.angle(EAST, SOUTH, 0));
        assertEquals(0, TrackCant.angle(EAST, SOUTH, 1));
        assertEquals(TrackCant.angle(EAST, SOUTH, .5) / 2, TrackCant.angle(EAST, SOUTH, .125), 1e-8);
        assertTrue(TrackCant.angle(EAST, EAST.add(0, 0, .01), .5) < TrackCant.angle(EAST, SOUTH, .5));
    }
}
