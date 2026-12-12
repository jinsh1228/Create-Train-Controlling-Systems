package net.createtraincontrol.mixin;

import com.simibubi.create.content.contraptions.actors.trainControls.ControlsHandler;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.createtraincontrol.client.mascon.MasconInputGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ControlsHandler.class, remap = false)
public class MasconControlsHandlerMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/InputConstants;isKeyDown(JI)Z"))
    private static boolean frontier$remappableExit(long window, int key, Operation<Boolean> original) {
        return !MasconInputGuard.driving() && original.call(window, key);
    }
}
