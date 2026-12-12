package net.createtraincontrol.mixin;

import com.simibubi.create.content.trains.schedule.destination.ScheduleInstruction;
import net.createtraincontrol.registry.LegacyIds;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Schedules saved by CFS name this mod's instructions by their CFS ids; Create would turn them into empty "travel to" steps. */
@Mixin(value = ScheduleInstruction.class, remap = false)
public class LegacyScheduleInstructionMixin {
    @Inject(method = "fromTag", at = @At("HEAD"))
    private static void createtraincontrol$legacyId(HolderLookup.Provider registries, CompoundTag tag, CallbackInfoReturnable<ScheduleInstruction> callback) {
        if (tag.contains("Id", net.minecraft.nbt.Tag.TAG_STRING)) {
            var id = net.minecraft.resources.ResourceLocation.tryParse(tag.getString("Id"));
            if (id != null) tag.putString("Id", LegacyIds.current(id).toString());
        }
    }
}
