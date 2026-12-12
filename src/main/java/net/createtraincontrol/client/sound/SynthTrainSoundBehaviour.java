package net.createtraincontrol.client.sound;

import com.george_vi.electroenergetics.content.railway_electrification.sound_effects.sound_types.ElectricTrainSoundBehaviour;
import com.george_vi.electroenergetics.content.railway_electrification.sound_effects.sound_types.IGBTElectricTrainSoundBehaviour;
import com.george_vi.electroenergetics.content.railway_electrification.sound_effects.sound_types.ModernElectricTrainSoundBehaviour;

/** Only CFS's registered sound types use this behaviour. CEE still owns wind and contact effects. */
public final class SynthTrainSoundBehaviour extends ElectricTrainSoundBehaviour {
    private final ElectricTrainSoundBehaviour legacy;

    public SynthTrainSoundBehaviour(boolean igbt) {
        legacy = igbt ? new IGBTElectricTrainSoundBehaviour() : new ModernElectricTrainSoundBehaviour();
    }

    public static java.util.function.Supplier<ElectricTrainSoundBehaviour> gto() {
        return () -> new SynthTrainSoundBehaviour(false);
    }

    public static java.util.function.Supplier<ElectricTrainSoundBehaviour> igbt() {
        return () -> new SynthTrainSoundBehaviour(true);
    }

    @Override
    public void tick() {
        if (VvvfAudio.enabled()) {
            super.tick();
        } else {
            legacy.trainSpeed = trainSpeed;
            legacy.acceleration = acceleration;
            legacy.pos = pos;
            legacy.tick();
        }
    }
}
