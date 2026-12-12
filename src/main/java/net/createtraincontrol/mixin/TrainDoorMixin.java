package net.createtraincontrol.mixin;

import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.decoration.slidingDoor.SlidingDoorMovementBehaviour;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.createtraincontrol.train.TrainBrakeRelease;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Train doors open a moment after the stop, close before the departure and follow the driver's door key.
 * Elevator doors are left alone.
 */
@Mixin(value = SlidingDoorMovementBehaviour.class, remap = false)
public class TrainDoorMixin {
    @Inject(method = "shouldOpen", at = @At("HEAD"), cancellable = true)
    private void frontier$waitAtTheStation(MovementContext context, CallbackInfoReturnable<Boolean> callback) {
        if (!(context.contraption.entity instanceof CarriageContraptionEntity entity) || entity.getCarriage() == null) {
            return;
        }
        int doors = TrainBrakeRelease.doors(entity.getCarriage().train);
        if (doors < 0) {
            // Create remembers the station it opened for, and would open again for it while the train starts to roll.
            context.temporaryData = null;
            callback.setReturnValue(false);
        } else if (doors > 0) {
            // The driver's key away from a station, under the conditions Create itself opens a door.
            callback.setReturnValue(!context.disabled && context.motion.length() < 1 / 128f && !entity.isStalled());
        }
    }
}
