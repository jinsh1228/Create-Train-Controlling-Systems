package net.createtraincontrol.client.sound;

import java.util.ArrayList;
import java.util.List;

import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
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
 * Rail joint and turnout sounds. Every wheel point of a bogie strikes each joint on its own, so a car gives the
 * double beat of its two-axle bogies and the next car's bogie follows close behind. A crossing found in a tick is
 * played one tick later at the moment it happened inside that tick, which keeps the rhythm at speed.
 */
public final class RailSounds {
    private static final double RANGE = 72;
    /** Turnout frog behind the switch point, in blocks. */
    private static final double FROG = 7;
    private static final double MIN_MOVE = 0.01;
    private static final int MAX_QUEUE = 256;
    private static final long TICK_NANOS = 50_000_000L;
    private static final List<Hit> QUEUE = new ArrayList<>();
    private static final RandomSource RANDOM = RandomSource.create();

    private RailSounds() {
    }

    private record Hit(long due, Vec3 at, SoundEvent sound, float volume, float pitch) {
    }

    /** Where each of a carriage's four wheel points was on the last tick. */
    public static final class Wheels {
        private final TrackNode[] from = new TrackNode[4];
        private final TrackNode[] to = new TrackNode[4];
        private final double[] positions = new double[4];
    }

    public static void tick(CarriageContraptionEntity entity, Wheels wheels) {
        Minecraft mc = Minecraft.getInstance();
        Carriage carriage = entity.getCarriage();
        TrackGraph graph = carriage == null ? null : carriage.train.graph;
        if (graph == null || mc.cameraEntity == null || mc.level == null
                || entity.position().distanceToSqr(mc.cameraEntity.getEyePosition()) > RANGE * RANGE) {
            java.util.Arrays.fill(wheels.from, null);
            return;
        }
        double moved = entity.position().distanceTo(entity.getPrevPositionVec());
        boolean inside = mc.cameraEntity.getVehicle() instanceof CarriageContraptionEntity ridden
            && ridden.getCarriage() != null && ridden.getCarriage().train == carriage.train;
        int index = 0;
        for (boolean first : new boolean[] {true, false}) {
            CarriageBogey bogey = carriage.bogeys.get(first);
            if (bogey == null) {
                index += 2;
                continue;
            }
            step(graph, bogey.leading(), wheels, index++, moved, inside);
            step(graph, bogey.trailing(), wheels, index++, moved, inside);
        }
    }

    private static void step(TrackGraph graph, TravellingPoint point, Wheels wheels, int index, double moved, boolean inside) {
        TrackNode lastFrom = wheels.from[index];
        TrackNode lastTo = wheels.to[index];
        double last = wheels.positions[index];
        wheels.from[index] = point.edge == null || point.edge.isInterDimensional() ? null : point.node1;
        wheels.to[index] = point.node2;
        wheels.positions[index] = point.position;
        if (wheels.from[index] == null || lastFrom == null || moved < MIN_MOVE) {
            return;
        }
        double length = point.edge.getLength();
        if (lastFrom == point.node2 && lastTo == point.node1) {
            // Create reversed the point onto the opposite edge; it did not pass a node.
            lastFrom = point.node1;
            lastTo = point.node2;
            last = length - last;
        }
        if (lastFrom == point.node1 && lastTo == point.node2) {
            for (double past : RailJoints.crossed(last, point.position, length)) {
                queue(graph, point, CTTrains.RAIL_JOINT.get(), past, moved, inside, 1);
            }
            return;
        }
        TrackNode entry = point.node1 == lastFrom || point.node1 == lastTo ? point.node1
            : point.node2 == lastFrom || point.node2 == lastTo ? point.node2 : null;
        if (entry == null) {
            // Jumped more than one edge (a teleport or a long lag); stay quiet rather than guess.
            return;
        }
        double start = entry == point.node1 ? 0 : length;
        double past = Math.abs(point.position - start);
        if (graph.getConnectionsFrom(entry).size() > 2) {
            queue(graph, point, CTTrains.RAIL_SWITCH.get(), past, moved, inside, 1.1f);
            queue(graph, point, CTTrains.RAIL_FROG.get(), past - FROG, moved, inside, 1);
        } else {
            queue(graph, point, CTTrains.RAIL_JOINT.get(), past, moved, inside, 1);
        }
        for (double over : RailJoints.crossed(start, point.position, length)) {
            queue(graph, point, CTTrains.RAIL_JOINT.get(), over, moved, inside, 1);
        }
    }

    /** {@code past} is how far the wheel already is beyond the spot; negative for a spot still ahead. */
    private static void queue(TrackGraph graph, TravellingPoint point, SoundEvent sound, double past, double moved,
            boolean inside, float gain) {
        double delayTicks = 1 - past / moved;
        if (delayTicks > 60 || QUEUE.size() >= MAX_QUEUE) {
            return;
        }
        double mps = moved * 20;
        // Recorded joints stand only a few to 15 dB over the rolling noise; louder hits read as separate drum beats.
        float volume = (float) Mth.clamp(.2 + mps / 35, .2, .75) * gain * (inside ? .8f : 1);
        float pitch = (float) (.9 + .1 * Math.min(1, mps / 25)) * (.97f + .06f * RANDOM.nextFloat());
        long due = System.nanoTime() + (long) (Math.max(0, delayTicks) * TICK_NANOS);
        QUEUE.add(new Hit(due, point.getPosition(graph), sound, Math.min(1, volume), pitch));
    }

    public static void frame(RenderFrameEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (QUEUE.isEmpty()) {
            return;
        }
        if (mc.level == null) {
            QUEUE.clear();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        long now = System.nanoTime();
        QUEUE.removeIf(hit -> {
            if (hit.due > now) {
                return false;
            }
            mc.level.playLocalSound(hit.at.x, hit.at.y, hit.at.z, hit.sound, SoundSource.NEUTRAL, hit.volume, hit.pitch, false);
            return true;
        });
    }
}
