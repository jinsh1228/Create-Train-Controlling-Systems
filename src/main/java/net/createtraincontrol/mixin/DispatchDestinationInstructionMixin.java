package net.createtraincontrol.mixin;

import com.simibubi.create.content.trains.graph.DiscoveredPath;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import net.createtraincontrol.train.dispatch.DispatchPlans;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = DestinationInstruction.class, remap = false)
public class DispatchDestinationInstructionMixin {
    @Inject(method = "start", at = @At("HEAD"), cancellable = true)
    private void frontier$exactDispatchPlatform(ScheduleRuntime runtime, Level level, CallbackInfoReturnable<DiscoveredPath> callback) {
        if (level instanceof ServerLevel) {
            var station = DispatchPlans.stopAt(runtime.train, runtime.currentEntry);
            if (station != null) {
                callback.setReturnValue(DispatchPlans.navigate(runtime, station));
            }
        }
    }
}
