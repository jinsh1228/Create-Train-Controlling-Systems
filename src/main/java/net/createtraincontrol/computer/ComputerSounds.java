package net.createtraincontrol.computer;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

import net.createtraincontrol.CreateTrainControl;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The sounds of a running server rack, one per {@link RackSoundMix.Layer} (sound files in sounds/computer, see docs/control-computer.md). */
public final class ComputerSounds {
    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, CreateTrainControl.MOD_ID);
    private static final Map<RackSoundMix.Layer, Supplier<SoundEvent>> RACK = new EnumMap<>(RackSoundMix.Layer.class);

    static {
        for (var layer : RackSoundMix.Layer.values()) {
            String name = "computer_rack_" + layer.name().toLowerCase(Locale.ROOT);
            RACK.put(layer, SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(CreateTrainControl.location(name))));
        }
    }

    private ComputerSounds() { }

    public static Supplier<SoundEvent> of(RackSoundMix.Layer layer) {
        return RACK.get(layer);
    }

    public static void register(IEventBus bus) {
        SOUNDS.register(bus);
    }
}
