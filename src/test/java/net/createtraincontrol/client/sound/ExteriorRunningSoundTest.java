package net.createtraincontrol.client.sound;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExteriorRunningSoundTest {
    @Test
    void layersHandOverWithSpeed() {
        assertEquals(0, ExteriorRunningSound.mix(20, false, false));
        assertTrue(ExteriorRunningSound.mix(60, false, false) > 0);
        assertEquals(0, ExteriorRunningSound.mix(60, false, true));
        assertEquals(0, ExteriorRunningSound.mix(110, true, false), 1e-9);
        assertTrue(ExteriorRunningSound.mix(110, true, true) > ExteriorRunningSound.mix(110, false, true));
    }

    @Test
    void distanceAndDoppler() {
        assertEquals(1, ExteriorRunningSound.attenuation(0), 1e-9);
        assertTrue(ExteriorRunningSound.attenuation(10) < ExteriorRunningSound.attenuation(5));
        assertEquals(0, ExteriorRunningSound.attenuation(56));
        assertTrue(ExteriorRunningSound.doppler(-30, 0) > 1);
        assertTrue(ExteriorRunningSound.doppler(30, 0) < 1);
    }
}
