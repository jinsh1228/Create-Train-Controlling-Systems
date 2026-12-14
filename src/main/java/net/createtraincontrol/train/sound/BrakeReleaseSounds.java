package net.createtraincontrol.train.sound;

import java.util.List;
import net.createtraincontrol.registry.CTTrains;
import net.minecraft.sounds.SoundEvent;

/** Brake release sounds; each compressor carries one, chosen with the wrench as a VVVF unit's sound is. */
public final class BrakeReleaseSounds {
    /** A falling valve whistle, after a modern commuter EMU (E131-500). The default. */
    public static final String WHISTLE = "release_whistle";
    /** The short exhaust used before 0.1.31. */
    public static final String EXHAUST = "release_exhaust";
    /** The E235's release, taken from Create: Real Train (its e235_brake_release). */
    public static final String E235 = "release_e235";
    public static final List<String> ALL = List.of(WHISTLE, EXHAUST, E235);

    private BrakeReleaseSounds() { }

    public static String normalize(String id) {
        return ALL.contains(id) ? id : WHISTLE;
    }

    public static SoundEvent event(String id) {
        return switch (normalize(id)) {
            case EXHAUST -> CTTrains.BRAKE_RELEASE.get();
            case E235 -> CTTrains.BRAKE_RELEASE_E235.get();
            default -> CTTrains.BRAKE_RELEASE_WHISTLE.get();
        };
    }

    /** Volume for a release from the given brake cylinder pressure (0..1); the E235 keeps Create: Real Train's levels. */
    public static float volume(String id, double pressure) {
        return (float) (normalize(id).equals(E235) ? .30 + .46 * pressure : .35 + .35 * pressure);
    }

    /** Pitch for a release from the given pressure; a full cylinder exhausts lower. */
    public static float pitch(String id, double pressure) {
        return (float) (normalize(id).equals(E235) ? 1.06 - .06 * pressure : 1.2 - .2 * pressure);
    }
}
