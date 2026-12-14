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
    public static final List<String> ALL = List.of(WHISTLE, EXHAUST);

    private BrakeReleaseSounds() { }

    public static String normalize(String id) {
        return ALL.contains(id) ? id : WHISTLE;
    }

    public static SoundEvent event(String id) {
        return normalize(id).equals(EXHAUST) ? CTTrains.BRAKE_RELEASE.get() : CTTrains.BRAKE_RELEASE_WHISTLE.get();
    }
}
