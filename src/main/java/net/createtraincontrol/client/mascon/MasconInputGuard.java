package net.createtraincontrol.client.mascon;

import java.util.List;
import com.simibubi.create.content.contraptions.actors.trainControls.ControlsHandler;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.createtraincontrol.train.MasconClientConfig;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import org.lwjgl.glfw.GLFW;

/** Context-limited input capture; mouse look and Create's junction/horn controls remain available. */
public final class MasconInputGuard {
    private static boolean captureMouse;
    private static boolean resumeSound;
    private MasconInputGuard() { }

    public static void returnToWorld() {
        captureMouse = true;
    }

    public static boolean driving() {
        var mc = Minecraft.getInstance();
        return mc.player != null && mc.level != null && mc.player.isAlive() && MasconClientConfig.ENABLED.get()
            && ControlsHandler.getContraption() instanceof CarriageContraptionEntity entity && entity.getCarriage() != null
            && TrainTraction.managed(entity.getCarriage().train);
    }

    private static void suppressBindings() {
        var options = Minecraft.getInstance().options;
        for (KeyMapping key : List.of(options.keyInventory, options.keyDrop, options.keySwapOffhand, options.keyUse,
            options.keyAttack, options.keyPickItem, options.keyChat, options.keyCommand, options.keySocialInteractions,
            options.keyAdvancements, options.keySaveHotbarActivator, options.keyLoadHotbarActivator)) {
            discard(key);
        }
        for (KeyMapping key : options.keyHotbarSlots) {
            discard(key);
        }
    }

    private static void discard(KeyMapping key) {
        key.setDown(false);
        while (key.consumeClick()) {
            // Consume ordinary gameplay clicks before Minecraft handles the same physical key.
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void key(InputEvent.Key event) {
        if (!driving()) {
            return;
        }
        suppressBindings();
        if (MasconClient.emergencyKey(event)) {
            MasconClient.emergencyNow();
        }
        if (MasconClient.exitKey(event)) {
            MasconClient.exit();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void tick(ClientTickEvent.Pre event) {
        var mc = Minecraft.getInstance();
        if (resumeSound && mc.level != null && mc.screen == null && mc.isWindowActive()) {
            // Minecraft.pauseGame pauses audio after the cancellable screen-opening event.
            mc.getSoundManager().resume();
            resumeSound = false;
        }
        if (mc.level == null) {
            resumeSound = false;
        }
        if ((captureMouse || driving()) && mc.level != null && mc.screen == null && mc.isWindowActive()) {
            if (!mc.mouseHandler.isMouseGrabbed()) {
                mc.mouseHandler.grabMouse();
            }
            captureMouse = false;
        }
        if (driving()) {
            suppressBindings();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void opening(ScreenEvent.Opening event) {
        var screen = event.getNewScreen();
        if (!driving() || screen == null || screen instanceof DeathScreen || screen instanceof DisconnectedScreen
            || screen instanceof ReceivingLevelScreen || screen instanceof ProgressScreen) {
            return;
        }
        event.setCanceled(true);
        resumeSound |= screen instanceof PauseScreen;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interaction(InputEvent.InteractionKeyMappingTriggered event) {
        if (driving()) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void mouse(InputEvent.MouseButton.Pre event) {
        if (driving() && event.getAction() != GLFW.GLFW_RELEASE) {
            MasconClient.mouseButton(event.getButton());
            suppressBindings();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void layer(RenderGuiLayerEvent.Pre event) {
        if (MasconClient.visible() && event.getLayer() == com.simibubi.create.content.trains.TrainHUD.OVERLAY) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void scroll(InputEvent.MouseScrollingEvent event) {
        if (driving()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void movement(MovementInputUpdateEvent event) {
        if (driving()) {
            var input = event.getInput();
            input.forwardImpulse = input.leftImpulse = 0;
            input.up = input.down = input.left = input.right = input.jumping = input.shiftKeyDown = false;
        }
    }
}
