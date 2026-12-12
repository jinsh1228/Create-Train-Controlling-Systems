package net.createtraincontrol.mixin;

import java.util.Set;
import java.util.UUID;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.signal.SignalBoundary;
import com.simibubi.create.content.trains.signal.SignalEdgeGroup;
import net.createtraincontrol.train.dispatch.LineDispatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = SignalEdgeGroup.class, remap = false)
public class DispatchSignalGroupMixin {
    @Shadow public UUID id;
    @Shadow public Set<Train> trains;

    @Inject(method = "isThisOccupiedUnless(Lcom/simibubi/create/content/trains/entity/Train;)Z", at = @At("HEAD"), cancellable = true)
    private void frontier$blockEntry(Train train, CallbackInfoReturnable<Boolean> callback) {
        if (LineDispatch.blockClosed(id, train) && !trains.contains(train)) {
            callback.setReturnValue(true);
        }
    }

    @Inject(method = "isThisOccupiedUnless(Lcom/simibubi/create/content/trains/signal/SignalBoundary;)Z", at = @At("HEAD"), cancellable = true)
    private void frontier$showClosedSignal(SignalBoundary boundary, CallbackInfoReturnable<Boolean> callback) {
        if (LineDispatch.blockClosed(id)) {
            callback.setReturnValue(true);
        }
    }
}
