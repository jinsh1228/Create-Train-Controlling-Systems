package net.createtraincontrol.mixin;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.Navigation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.Level;
import net.createtraincontrol.train.TrainTraction;
import net.createtraincontrol.train.dispatch.LineDispatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Narrow limits; Create still owns routes, signals and track movement. */
@Mixin(value = Train.class, remap = false)
public class TrainTractionMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void frontier$mascon(net.minecraft.world.level.Level level, CallbackInfo callback) {
        Train train = (Train)(Object)this;
        net.createtraincontrol.train.TrainBraking.survey(train);
        net.createtraincontrol.train.TrainProtection.survey(train, LineDispatch.samplesProtection(train, level));
        net.createtraincontrol.train.TrainMascon.control(train);
        LineDispatch.observe(train, level);
        net.createtraincontrol.train.StalledTrainDocking.tick(train, level);
    }
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/trains/entity/Navigation;tick(Lnet/minecraft/world/level/Level;)V"))
    private void frontier$accountNavigationCreep(Navigation navigation, Level level, Operation<Void> original) {
        Train train = (Train)(Object)this;
        double previousSpeed = train.speed;
        long previousControl = TrainTraction.controlSequence(train);
        original.call(navigation, level);
        TrainTraction.guardNavigationMotion(train, previousSpeed, previousControl);
    }

    @Inject(method = "frontSignalListener", at = @At("RETURN"), cancellable = true)
    private void frontier$leadingEndPassesSigns(CallbackInfoReturnable<com.simibubi.create.content.trains.entity.TravellingPoint.IEdgePointListener> callback) {
        callback.setReturnValue(net.createtraincontrol.announce.TrainSignals.noting((Train)(Object)this,
            net.createtraincontrol.train.TrainProtection.passing((Train)(Object)this, callback.getReturnValue(), true)));
    }

    @Inject(method = "backSignalListener", at = @At("RETURN"), cancellable = true)
    private void frontier$trailingEndPassesSigns(CallbackInfoReturnable<com.simibubi.create.content.trains.entity.TravellingPoint.IEdgePointListener> callback) {
        callback.setReturnValue(net.createtraincontrol.train.TrainProtection.passing((Train)(Object)this, callback.getReturnValue(), false));
    }

    @Inject(method = "maxSpeed", at = @At("RETURN"), cancellable = true)
    private void frontier$limitSpeed(CallbackInfoReturnable<Float> callback) {
        callback.setReturnValue(TrainTraction.speed((Train)(Object)this, callback.getReturnValue()));
    }

    /** Use the live straight-line limit for curves as well; retain all traction and signal limits. */
    @Inject(method = "maxTurnSpeed", at = @At("RETURN"), cancellable = true)
    private void frontier$noCurveSpeedCap(CallbackInfoReturnable<Float> callback) {
        if (TrainTraction.managed((Train)(Object)this)) {
            callback.setReturnValue(((Train)(Object)this).maxSpeed());
        }
    }

    @Inject(method = "acceleration", at = @At("RETURN"), cancellable = true)
    private void frontier$commonBraking(CallbackInfoReturnable<Float> callback) {
        callback.setReturnValue(TrainTraction.brakingAcceleration((Train)(Object)this, callback.getReturnValue()));
    }

    @WrapMethod(method = "approachTargetSpeed")
    private void frontier$availableAcceleration(float original, Operation<Void> operation) {
        Train train = (Train)(Object)this;
        if (net.createtraincontrol.train.TrainMascon.control(train, false)) {
            return;
        }
        double before = train.speed;
        double protectedTarget = net.createtraincontrol.train.TrainProtection.target(train, train.targetSpeed);
        train.targetSpeed = LineDispatch.pace(train, train.targetSpeed, protectedTarget);
        double target = train.targetSpeed;
        operation.call(TrainTraction.accelerationFactor(train, original));
        TrainTraction.afterControl(train, before, target);
    }

    @Inject(method = "burnFuel", at = @At("HEAD"), cancellable = true)
    private void frontier$useRealTraction(CallbackInfo callback) {
        if (TrainTraction.managed((Train)(Object)this)) {
            TrainTraction.suppressSolidFuel((Train)(Object)this);
            callback.cancel();
        }
    }
}
