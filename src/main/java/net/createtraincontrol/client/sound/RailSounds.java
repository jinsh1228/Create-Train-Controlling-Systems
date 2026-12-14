package net.createtraincontrol.client.sound;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;

import net.createtraincontrol.registry.CTTrains;
import net.createtraincontrol.train.RailJoints;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/**
 * Rail joint and turnout sounds. Joints are virtual, every 25 blocks along the train's own odometer, so their spacing
 * does not depend on where Create puts track nodes; every wheel point strikes each joint in turn, giving the two-axle
 * double beat of each bogie. Turnouts are real: a graph node with three or more connections. A crossing found in a
 * tick is played one tick later at the moment it happened inside that tick, which keeps the rhythm at speed.
 */
public final class RailSounds {
    private static final double RANGE = 72;
    /** Switch heel joint and crossing (frog) behind the switch rail tip, in blocks, as on a Japanese no. 8 turnout. */
    private static final double HEEL = 6;
    private static final double FROG = 16;
    /** Within this distance a strike is at full level; beyond it the level falls as 1/d, like sound in the open. */
    private static final double NEAR = 6;
    private static final double MIN_MOVE = 0.01;
    private static final int MAX_QUEUE = 256;
    private static final long TICK_NANOS = 50_000_000L;
    private static final List<Hit> QUEUE = new ArrayList<>();
    private static final RandomSource RANDOM = RandomSource.create();
    /** Per train: signed distance travelled toward its front, and the game tick it was last advanced. */
    private static final Map<Train, double[]> ODOMETERS = new WeakHashMap<>();

    private RailSounds() {
    }

    private record Hit(long due, Vec3 at, SoundEvent sound, float volume, float pitch, boolean inside) {
    }

    /** A carriage's four wheel points: their last track edge, and their distance behind the train's front. */
    public static final class Wheels {
        private final TrackNode[] from = new TrackNode[4];
        private final TrackNode[] to = new TrackNode[4];
        private final double[] behind = new double[4];
        private final double[] last = new double[4];
        private final boolean[] known = new boolean[4];
    }

    public static void tick(CarriageContraptionEntity entity, Vec3 leadingAnchor, Vec3 trailingAnchor, Wheels wheels) {
        Minecraft mc = Minecraft.getInstance();
        Carriage carriage = entity.getCarriage();
        TrackGraph graph = carriage == null ? null : carriage.train.graph;
        if (graph == null || mc.cameraEntity == null || mc.level == null
                || entity.position().distanceToSqr(mc.cameraEntity.getEyePosition()) > RANGE * RANGE) {
            java.util.Arrays.fill(wheels.from, null);
            java.util.Arrays.fill(wheels.known, false);
            return;
        }
        Train train = carriage.train;
        Vec3 motion = entity.position().subtract(entity.getPrevPositionVec());
        double moved = motion.length();
        long now = mc.level.getGameTime();
        double[] odometer = ODOMETERS.computeIfAbsent(train, t -> new double[] {0, now});
        if (odometer[1] != now) {
            // The first carriage to tick advances the whole train; all carriages move together.
            odometer[1] = now;
            Vec3 ahead = leadingAnchor != null && trailingAnchor != null ? leadingAnchor.subtract(trailingAnchor) : null;
            double sign = ahead != null && ahead.lengthSqr() > 1e-6 ? Math.signum(ahead.dot(motion)) : Math.signum(train.speed);
            odometer[0] += sign * moved;
        }
        Vec3 front = front(train, graph);
        boolean inside = mc.cameraEntity.getVehicle() instanceof CarriageContraptionEntity ridden
            && ridden.getCarriage() != null && ridden.getCarriage().train == train;
        int index = 0;
        for (boolean first : new boolean[] {true, false}) {
            CarriageBogey bogey = carriage.bogeys.get(first);
            if (bogey == null) {
                index += 2;
                continue;
            }
            step(graph, bogey.leading(), wheels, index++, odometer[0], front, motion, inside);
            step(graph, bogey.trailing(), wheels, index++, odometer[0], front, motion, inside);
        }
    }

    private static Vec3 front(Train train, TrackGraph graph) {
        if (train.carriages.isEmpty()) {
            return null;
        }
        CarriageBogey lead = train.carriages.get(0).leadingBogey();
        return lead == null || lead.leading().edge == null ? null : lead.leading().getPosition(graph);
    }

    private static void step(TrackGraph graph, TravellingPoint point, Wheels wheels, int index, double odometer, Vec3 front,
            Vec3 motion, boolean inside) {
        double moved = motion.length();
        if (point.edge == null || point.edge.isInterDimensional()) {
            wheels.from[index] = null;
            wheels.known[index] = false;
            return;
        }
        Vec3 at = point.getPosition(graph);
        if (!wheels.known[index]) {
            // Fixed for as long as the wheel stays in range; on a curve the straight-line distance is close enough.
            wheels.behind[index] = front == null ? 0 : front.distanceTo(at);
            wheels.last[index] = odometer - wheels.behind[index];
            wheels.known[index] = true;
        }
        double position = odometer - wheels.behind[index];
        if (moved >= MIN_MOVE) {
            for (double past : RailJoints.crossed(wheels.last[index], position)) {
                queue(at, motion, CTTrains.RAIL_JOINT.get(), past, inside, 1);
            }
        }
        wheels.last[index] = position;

        TrackNode lastFrom = wheels.from[index];
        TrackNode lastTo = wheels.to[index];
        wheels.from[index] = point.node1;
        wheels.to[index] = point.node2;
        if (lastFrom == null || moved < MIN_MOVE
                || lastFrom == point.node1 && lastTo == point.node2 || lastFrom == point.node2 && lastTo == point.node1) {
            // Same edge, or Create reversed the point onto the opposite edge without passing a node.
            return;
        }
        TrackNode entry = point.node1 == lastFrom || point.node1 == lastTo ? point.node1
            : point.node2 == lastFrom || point.node2 == lastTo ? point.node2 : null;
        if (entry == null || graph.getConnectionsFrom(entry).size() <= 2) {
            return;
        }
        double past = Math.abs(point.position - (entry == point.node1 ? 0 : point.edge.getLength()));
        Vec3 heading = motion.normalize();
        queue(at, motion, CTTrains.RAIL_SWITCH.get(), past, inside, 1.1f);
        queue(at.add(heading.scale(HEEL - past)), motion, CTTrains.RAIL_JOINT.get(), past - HEEL, inside, 1);
        queue(at.add(heading.scale(FROG - past)), motion, CTTrains.RAIL_FROG.get(), past - FROG, inside, 1);
    }

    /** {@code past} is how far the wheel already is beyond the spot; negative for a spot still ahead. */
    private static void queue(Vec3 at, Vec3 motion, SoundEvent sound, double past, boolean inside, float gain) {
        double moved = motion.length();
        double delayTicks = 1 - past / moved;
        if (delayTicks > 120 || QUEUE.size() >= MAX_QUEUE) {
            return;
        }
        double mps = moved * 20;
        // Recorded joints stand a few to 15 dB over the rolling noise; louder hits read as separate drum beats.
        // Inside, the strike comes up through the bogie and floor: louder, and heavier (lower) than heard trackside.
        // Soft at walking pace and swelling ever faster with speed, full at about 97 km/h (27 m/s).
        float rise = (float) Math.pow(Math.min(1, mps / 27), 1.3);
        float volume = (inside ? .25f + .7f * rise : .1f + .75f * rise) * gain;
        float pitch = (float) (.9 + .1 * Math.min(1, mps / 25)) * (.97f + .06f * RANDOM.nextFloat()) * (inside ? .82f : 1);
        long due = System.nanoTime() + (long) (Math.max(0, delayTicks) * TICK_NANOS);
        QUEUE.add(new Hit(due, at, sound, Math.min(1, volume), pitch, inside));
    }

    public static void frame(RenderFrameEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (QUEUE.isEmpty()) {
            return;
        }
        if (mc.level == null || mc.cameraEntity == null) {
            QUEUE.clear();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        long now = System.nanoTime();
        Vec3 ear = mc.cameraEntity.getEyePosition();
        QUEUE.removeIf(hit -> {
            if (hit.due > now) {
                return false;
            }
            // Minecraft fades sounds linearly, so joints 20-30 blocks away stay nearly as loud as the one beside the
            // listener and the beat smears together. Add the open-air 1/d fall-off on top.
            // Riding, the car's own bogies are 5-9 blocks away, so the fall-off starts later and is gentler.
            double distance = Math.max(1e-3, hit.at.distanceTo(ear));
            float near = (float) (hit.inside ? Math.min(1, Math.sqrt(2 * NEAR / distance)) : Math.min(1, NEAR / distance));
            // No Doppler shift on strikes: a joint is a short knock at a fixed spot on the track.
            mc.level.playLocalSound(hit.at.x, hit.at.y, hit.at.z, hit.sound, SoundSource.NEUTRAL, hit.volume * near, hit.pitch, false);
            return true;
        });
    }
}
