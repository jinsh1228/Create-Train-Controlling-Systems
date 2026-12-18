package net.createtraincontrol.train.sound;

import java.util.List;
import net.createtraincontrol.registry.CTTrains;
import net.minecraft.sounds.SoundEvent;

/** Brake release sounds; each compressor carries one, chosen with the wrench as a VVVF unit's sound is. */
public final class BrakeReleaseSounds {
    /** The short exhaust used before 0.1.31. */
    public static final String EXHAUST = "release_exhaust";
    /** The E235's release, taken from Create: Real Train (its e235_brake_release). The default. */
    public static final String E235 = "release_e235";
    /** Before 0.1.60 the default was a synthesized falling whistle ("release_whistle"); it now plays the E235's. */
    public static final List<String> ALL = List.of(E235, EXHAUST);

    private BrakeReleaseSounds() { }

    public static String normalize(String id) {
        return ALL.contains(id) ? id : E235;
    }

    public static SoundEvent event(String id) {
        return switch (normalize(id)) {
            case EXHAUST -> CTTrains.BRAKE_RELEASE.get();
            default -> CTTrains.BRAKE_RELEASE_E235.get();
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
