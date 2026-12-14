package net.createtraincontrol.client.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import net.minecraft.world.phys.Vec3;

class DopplerTest {
    // 90 km/h is 25 m/s, 1.25 blocks per tick.
    private static final Vec3 RUN = new Vec3(1.25, 0, 0);

    @Test
    void approachingRisesAndLeavingFalls() {
        assertEquals(343 / (343 - 25.0), Doppler.shift(Vec3.ZERO, RUN, new Vec3(50, 0, 0), Vec3.ZERO), 1e-4);
        assertEquals(343 / (343 + 25.0), Doppler.shift(Vec3.ZERO, RUN, new Vec3(-50, 0, 0), Vec3.ZERO), 1e-4);
    }

    @Test
    void sideOnAndRidingAlongHaveNoShift() {
        assertEquals(1, Doppler.shift(Vec3.ZERO, RUN, new Vec3(0, 0, 20), Vec3.ZERO), 1e-6);
        assertEquals(1, Doppler.shift(Vec3.ZERO, RUN, new Vec3(5, 1, 0), RUN), 1e-6);
    }
}
