package net.createtraincontrol.mixin;

import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.EdgePointStorage;
import net.createtraincontrol.registry.LegacyIds;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Create reads track points by each registered type's own id, so points saved under a CFS id are moved to this mod's id first. */
@Mixin(value = EdgePointStorage.class, remap = false)
public class LegacyEdgePointMixin {
    @Inject(method = "read", at = @At("HEAD"))
    private void createtraincontrol$legacyTypes(CompoundTag nbt, HolderLookup.Provider registries, DimensionPalette dimensions, CallbackInfo callback) {
        for (String key : java.util.List.copyOf(nbt.getAllKeys())) {
            var id = net.minecraft.resources.ResourceLocation.tryParse(key);
            if (id == null) continue;
            String current = LegacyIds.current(id).toString();
            if (current.equals(key)) continue;
            var points = nbt.getList(current, Tag.TAG_COMPOUND);
            points.addAll(nbt.getList(key, Tag.TAG_COMPOUND));
            nbt.put(current, points);
            nbt.remove(key);
        }
    }
}
