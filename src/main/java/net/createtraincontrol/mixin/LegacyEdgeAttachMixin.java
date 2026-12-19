package net.createtraincontrol.mixin;

import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.TrackGraph;
import net.createtraincontrol.train.SpeedLimitPoint;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Speed limit signs dropped from their edges by a CFS-era save are put back once the graph is read. */
@Mixin(value = TrackGraph.class, remap = false)
public class LegacyEdgeAttachMixin {
    @Inject(method = "read", at = @At("RETURN"))
    private static void createtraincontrol$attachSigns(CompoundTag tag, HolderLookup.Provider registries, DimensionPalette dimensions, CallbackInfoReturnable<TrackGraph> callback) {
        SpeedLimitPoint.attachAll(callback.getReturnValue());
    }
}
