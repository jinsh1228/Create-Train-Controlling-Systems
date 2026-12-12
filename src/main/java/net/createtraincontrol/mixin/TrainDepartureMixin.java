package net.createtraincontrol.mixin;

import com.simibubi.create.content.trains.entity.Navigation;
import net.createtraincontrol.train.TrainBrakeRelease;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Navigation.class, remap = false)
public class TrainDepartureMixin {
    @Shadow public com.simibubi.create.content.trains.entity.Train train;

    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/trains/entity/Train;leaveStation()V"), cancellable = true)
    private void frontier$releaseBeforeDeparture(Level level, CallbackInfo callback) {
        if (TrainBrakeRelease.beforeDeparture(train)) {
            callback.cancel();
        }
    }
}
