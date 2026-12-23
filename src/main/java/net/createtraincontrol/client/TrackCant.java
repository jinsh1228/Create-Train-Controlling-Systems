package net.createtraincontrol.client;

import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.BezierConnection.Segment;
import net.minecraft.world.phys.Vec3;

import java.util.Iterator;

/** Roll the render frame only. Create also uses its unbanked normal for the train's position. */
public final class TrackCant {
    private static final double MAX_ROLL = Math.toRadians(6);

    private TrackCant() {}

    public static Iterator<Segment> forRendering(BezierConnection curve) {
        Iterator<Segment> source = curve.iterator();
        return new Iterator<>() {
            public boolean hasNext() {
                return source.hasNext();
            }

            public Segment next() {
                Segment segment = source.next();
                int i = segment.index;
                if (i > 0 && i < curve.getSegmentCount()) {
                    double t = curve.getSegmentT(i);
                    double dt = Math.min(0.02, Math.min(t, 1 - t));
                    if (dt > 0) {
                        Vec3 center = curve.getPosition(t);
                        double roll = angle(center.subtract(curve.getPosition(t - dt)),
                            curve.getPosition(t + dt).subtract(center), t);
                        bank(segment, roll);
                    }
                }
                return segment;
            }
        };
    }

    // Signed inverse circumradius in plan view. The lateral vector is up cross tangent.
    static double angle(Vec3 a, Vec3 b, double t) {
        double denominator = a.horizontalDistance() * b.horizontalDistance() * a.add(b).horizontalDistance();
        if (denominator < 1e-12 || t <= 0 || t >= 1) {
            return 0;
        }
        double curvature = 2 * (a.x * b.z - a.z * b.x) / denominator;
        double ramp = Math.min(1, Math.min(t, 1 - t) * 4);
        return Math.clamp(2 * curvature, -MAX_ROLL, MAX_ROLL) * ramp * ramp * (3 - 2 * ramp);
    }

    static void bank(Segment segment, double roll) {
        if (Math.abs(roll) < 1e-8) {
            return;
        }
        Vec3 lateral = segment.normal;
        Vec3 up = segment.derivative.normalize().cross(lateral);
        double c = Math.cos(roll);
        double s = Math.sin(roll);
        segment.normal = lateral.scale(c).add(up.scale(s));
        segment.faceNormal = up.scale(c).subtract(lateral.scale(s));
    }
}
