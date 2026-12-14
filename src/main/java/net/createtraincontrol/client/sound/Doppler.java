package net.createtraincontrol.client.sound;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Pitch shift of a moving train heard by a moving listener, f' = f (c + v_listener) / (c - v_source) along the line
 * between them. Positions in blocks (1 block = 1 m), velocities in blocks per tick. A passenger moves with the train,
 * so the shift cancels out inside.
 */
public final class Doppler {
    /** Speed of sound, m/s. */
    static final double SOUND = 343;

    private Doppler() {
    }

    static float shift(Vec3 source, Vec3 sourceMotion, Vec3 ear, Vec3 earMotion) {
        Vec3 toEar = ear.subtract(source);
        double distance = toEar.length();
        if (distance < 1e-3) {
            return 1;
        }
        Vec3 unit = toEar.scale(1 / distance);
        double source20 = sourceMotion.dot(unit) * 20;
        double ear20 = -earMotion.dot(unit) * 20;
        // Clamped well inside Minecraft's 0.5-2 pitch range; trains here stay far below the speed of sound.
        return (float) Math.max(.7, Math.min(1.4, (SOUND + ear20) / (SOUND - source20)));
    }

    /** Shift for the camera; 1 when there is none. */
    public static float heard(Vec3 source, Vec3 sourceMotion) {
        Entity camera = Minecraft.getInstance().cameraEntity;
        if (camera == null) {
            return 1;
        }
        Vec3 earMotion = camera.position().subtract(camera.xo, camera.yo, camera.zo);
        return shift(source, sourceMotion, camera.getEyePosition(), earMotion);
    }
}
