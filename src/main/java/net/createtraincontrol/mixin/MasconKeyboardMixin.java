package net.createtraincontrol.mixin;

import net.createtraincontrol.client.mascon.MasconClient;
import net.createtraincontrol.client.mascon.MasconInputGuard;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Capture the active cab before global key mappings and other gameplay hotkeys receive the same key. */
@Mixin(value = KeyboardHandler.class, priority = 1500)
public class MasconKeyboardMixin {
    private static boolean capture(long window) {
        var mc = Minecraft.getInstance();
        return window == mc.getWindow().getWindow() && mc.screen == null && mc.isWindowActive() && MasconInputGuard.driving();
    }

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void frontier$cabKeys(long window, int key, int scanCode, int action, int modifiers, CallbackInfo callback) {
        if (capture(window)) {
            // Keep vanilla view/screenshot controls unless the player assigned that key to the cab.
            if ((key == org.lwjgl.glfw.GLFW.GLFW_KEY_F1 || key == org.lwjgl.glfw.GLFW.GLFW_KEY_F2) && !MasconClient.ownsKey(key, scanCode)) {
                return;
            }
            MasconClient.captureKey(key, scanCode, action);
            callback.cancel();
        }
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void frontier$cabText(long window, int codepoint, int modifiers, CallbackInfo callback) {
        if (capture(window)) {
            callback.cancel();
        }
    }
}
