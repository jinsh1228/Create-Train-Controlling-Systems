package net.createtraincontrol.mixin;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import net.createtraincontrol.train.dispatch.LineDispatch;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ScheduleRuntime.class, remap = false)
public class TrainDispatchScheduleMixin {
    @Shadow public Train train;

    @Inject(method = "tick", at = @At(value = "INVOKE", target =
        "Lcom/simibubi/create/content/trains/schedule/ScheduleRuntime;startCurrentInstruction(Lnet/minecraft/world/level/Level;)Lcom/simibubi/create/content/trains/graph/DiscoveredPath;"),
        cancellable = true)
    private void frontier$holdBeforeBooking(Level level, CallbackInfo callback) {
        if (LineDispatch.hold(train, level)) {
            callback.cancel();
        }
    }
}
