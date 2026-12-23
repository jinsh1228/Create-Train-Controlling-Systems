package net.createtraincontrol.mixin;

import com.george_vi.electroenergetics.simulation.infrastructure.WireSimulationState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = WireSimulationState.class, remap = false)
public interface WireSimulationStateAccessor {
    @Accessor("reloadLazy")
    boolean createtraincontrol$hasPendingWireChanges();
}
