package net.createtraincontrol.client.sound;

import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.TravellingPoint;

import net.createtraincontrol.registry.CTTrains;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;

/**
 * A carriage's running noises besides joints and rolling: flange squeal and rubbing on curves, and brake shoe friction
 * with its squeal just before stopping. Each is a loop whose level follows the carriage every tick; nothing is synced,
 * curvature comes from the track edges under the bogies and braking from the carriage's own deceleration.
 */
public final class CarriageNoise {
    private static final double RANGE = 64;
    /** Curves at or below this radius squeal fully; above {@link #STRAIGHT} they are quiet. */
    private static final double TIGHT = 20;
    private static final double STRAIGHT = 80;
    private Loop flange;
    private Loop squeal;
    private double speed = -1;
    private double decel;

    public void tick(CarriageContraptionEntity entity) {
        Minecraft mc = Minecraft.getInstance();
        Carriage carriage = entity.getCarriage();
        if (carriage == null || mc.cameraEntity == null
                || entity.position().distanceToSqr(mc.cameraEntity.getEyePosition()) > RANGE * RANGE) {
            speed = -1;
            flange = fade(flange);
            squeal = fade(squeal);
            return;
        }
        double mps = entity.position().distanceTo(entity.getPrevPositionVec()) * 20;
        if (speed < 0) {
            speed = mps;
        }
        // Smoothed over a few ticks: client positions step unevenly, and a raw difference reads as hard braking.
        double last = speed;
        speed += (mps - speed) * .3;
        decel += ((last - speed) * 20 - decel) * .2;

        boolean inside = mc.cameraEntity.getVehicle() instanceof CarriageContraptionEntity ridden
            && ridden.getCarriage() != null && ridden.getCarriage().train == carriage.train;
        float muffle = inside ? .55f : 1;
        float curve = clamp((STRAIGHT - radius(carriage)) / (STRAIGHT - TIGHT));
        // Squeal pitch is set by the wheel's own modes, not by speed, so it stays put; it fades in up to 50 km/h.
        flange = level(flange, entity, CTTrains.RAIL_FLANGE.get(), curve * clamp(speed / 14) * muffle, 1);
        // Service braking is about 1 m/s2. The deceleration sets the level, but only while the server reports the brakes on:
        // coasting on a grade or a curve can slow a train as much without any shoe touching the wheel.
        float braking = speed > .2 && brakesApplied(carriage) ? clamp((float) (decel - .3)) : 0;
        // Shoes squeal as the wheel slows under about 20 km/h, until it stops.
        squeal = level(squeal, entity, CTTrains.RAIL_BRAKE_SQUEAL.get(),
            braking * clamp((6 - speed) / 3) * clamp(speed / .8) * .6f * muffle
                * ExteriorRunningSound.stockGain(carriage.train.id), 1);
    }

    /**
     * Whether the brakes act, from the train reading the server sends every half second: a brake demand, or air in the
     * brake cylinders. Trains outside the traction system send none and are judged by their deceleration alone.
     */
    static boolean brakesApplied(Carriage carriage) {
        var view = TrainTraction.monitorView(carriage.train.id);
        return view == null || !view.enabled() || view.braking() || view.brakeCylinderKpa() > BRAKE_CYLINDER_KPA;
    }

    /** Brake cylinder pressure, in kPa, above which the shoes press on the wheels; residual readings stay under it. */
    static final double BRAKE_CYLINDER_KPA = 20;

    /** Tightest curve radius under the carriage's wheels; infinite on straight track. */
    private static double radius(Carriage carriage) {
        double radius = Double.POSITIVE_INFINITY;
        for (boolean first : new boolean[] {true, false}) {
            CarriageBogey bogey = carriage.bogeys.get(first);
            if (bogey == null) {
                continue;
            }
            for (TravellingPoint point : new TravellingPoint[] {bogey.leading(), bogey.trailing()}) {
                if (point.edge != null && point.edge.isTurn()) {
                    double r = point.edge.getTurn().getRadius();
                    if (r > 0 && Double.isFinite(r)) {
                        radius = Math.min(radius, r);
                    }
                }
            }
        }
        return radius;
    }

    private static float clamp(double value) {
        return (float) Mth.clamp(value, 0, 1);
    }

    private static Loop fade(Loop loop) {
        if (loop != null) {
            loop.target = 0;
        }
        return loop;
    }

    private static Loop level(Loop loop, CarriageContraptionEntity entity, SoundEvent sound, float volume, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        if (loop != null && (loop.isStopped() || !mc.getSoundManager().isActive(loop))) {
            loop = null;
        }
        if (loop == null) {
            if (volume < .01f) {
                return null;
            }
            loop = new Loop(sound, entity);
            mc.getSoundManager().play(loop);
        }
        loop.target = volume;
        loop.targetPitch = pitch;
        return loop;
    }

    private static final class Loop extends AbstractTickableSoundInstance {
        private final CarriageContraptionEntity entity;
        private float target;
        private float targetPitch = 1;
        private int quiet;

        private Loop(SoundEvent sound, CarriageContraptionEntity entity) {
            super(sound, SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
            this.entity = entity;
            looping = true;
            delay = 0;
            volume = 0;
            follow();
        }

        private void follow() {
            x = entity.getX();
            y = entity.getY();
            z = entity.getZ();
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            if (!entity.isAlive()) {
                stop();
                return;
            }
            follow();
            volume += (target - volume) * .15f;
            float doppler = Doppler.heard(entity.position(), entity.position().subtract(entity.getPrevPositionVec()));
            pitch += (targetPitch * doppler - pitch) * .5f;
            // Stop after two silent seconds; CarriageNoise starts a new loop when the sound comes back.
            quiet = target < .01f && volume < .01f ? quiet + 1 : 0;
            if (quiet > 40) {
                stop();
            }
        }
    }
}
