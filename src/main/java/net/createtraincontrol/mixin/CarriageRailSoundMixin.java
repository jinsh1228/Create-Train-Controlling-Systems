package net.createtraincontrol.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.simibubi.create.AllSoundEvents;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.CarriageSounds;

import net.createmod.catnip.animation.LerpedFloat;
import net.createtraincontrol.client.sound.CarriageNoise;
import net.createtraincontrol.client.sound.Doppler;
import net.createtraincontrol.client.sound.RailSounds;
import net.createtraincontrol.registry.CTTrains;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Heavy rolling sound for every Create train: Create's minecart-like loop climbs to almost three times its pitch at
 * speed, which sounds like a toy. The loops are swapped for low rolling noise with a narrow pitch range and a
 * speed-led volume, and wheel points sound the rail joints and turnouts they pass ({@link RailSounds}). Curves and
 * brakes add their own loops ({@link CarriageNoise}).
 */
@Mixin(value = CarriageSounds.class, remap = false)
public class CarriageRailSoundMixin {
    @Shadow CarriageContraptionEntity entity;
    @Shadow LerpedFloat speedFactor;
    @Shadow LerpedFloat seatCrossfade;
    @Unique private final RailSounds.Wheels ctcs$wheels = new RailSounds.Wheels();
    @Unique private final CarriageNoise ctcs$noise = new CarriageNoise();
    @Unique private float ctcs$near;
    @Unique private Vec3 ctcs$at;
    @Unique private float ctcs$doppler = 1;
    @Unique private float ctcs$falloff = 1;
    @Unique private static java.lang.reflect.Field ctcs$wheelField;
    @Unique private static java.lang.reflect.Method ctcs$setPitch;

    @Inject(method = "tick", at = @At("HEAD"))
    private void ctcs$joints(Carriage.DimensionalCarriageEntity dce, CallbackInfo ci) {
        RailSounds.tick(entity, dce.leadingAnchor(), dce.trailingAnchor(), ctcs$wheels);
        ctcs$noise.tick(entity);
    }

    @ModifyArg(method = {"tick", "submitSharedSoundVolume"}, at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/trains/entity/CarriageSounds;playIfMissing(Lnet/minecraft/client/Minecraft;Lcom/simibubi/create/content/trains/entity/CarriageSounds$LoopingSound;Lnet/minecraft/sounds/SoundEvent;)Lcom/simibubi/create/content/trains/entity/CarriageSounds$LoopingSound;"),
        index = 2)
    private SoundEvent ctcs$railLoops(SoundEvent sound) {
        if (sound == AllSoundEvents.TRAIN.getMainEvent()) {
            return CTTrains.RAIL_ROLLING.get();
        }
        if (sound == AllSoundEvents.TRAIN2.getMainEvent()) {
            return CTTrains.RAIL_ROAR.get();
        }
        return sound == AllSoundEvents.TRAIN3.getMainEvent() ? CTTrains.RAIL_ROLLING_INSIDE.get() : sound;
    }

    /** Create's pitch reaches 2.9 at speed; heavy cars rise only a little. 1 block per tick is 72 km/h. */
    @ModifyArg(method = "tick", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/trains/entity/CarriageSounds$LoopingSound;setPitch(F)V", ordinal = 0))
    private float ctcs$rollingPitch(float pitch) {
        return (.8f + .3f * Math.min(1, speedFactor.getValue() / 1.4f)) * ctcs$doppler;
    }

    /** Where Create places the shared loops this tick: the point of the train nearest the listener. */
    @ModifyArg(method = "submitSharedSoundVolume", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/trains/entity/CarriageSounds$LoopingSound;setLocation(Lnet/minecraft/world/phys/Vec3;)V",
        ordinal = 0))
    private Vec3 ctcs$sharedAt(Vec3 at) {
        ctcs$at = at;
        return at;
    }

    @Inject(method = "finalizeSharedVolume", at = @At("HEAD"))
    private void ctcs$near(float volume, CallbackInfo ci) {
        // Create caps the shared volume at a tenth of its distance factor; scale it back to 0..1 for nearness.
        ctcs$near = Math.min(1, volume * 10);
        Minecraft mc = Minecraft.getInstance();
        if (ctcs$at == null || mc.cameraEntity == null) {
            return;
        }
        // Heard from outside, a passing train rises in pitch as it comes and drops as it goes.
        ctcs$doppler = Doppler.heard(ctcs$at, entity.position().subtract(entity.getPrevPositionVec()));
        // Create's loops fade linearly to 64 blocks, which keeps a train 30 blocks off nearly as loud as one beside
        // you. A train is a line source, about -3 dB per doubled distance beyond 8 blocks, on top of that.
        ctcs$falloff = (float) Math.sqrt(Math.min(1, 8 / Math.max(1e-3, ctcs$at.distanceTo(mc.cameraEntity.getEyePosition()))));
        ctcs$wheelPitch(ctcs$doppler);
    }

    /** Create never sets the wheel loop's pitch, and its sound class is package-private, so set it reflectively. */
    @Unique
    private void ctcs$wheelPitch(float pitch) {
        try {
            if (ctcs$wheelField == null) {
                ctcs$wheelField = CarriageSounds.class.getDeclaredField("sharedWheelSound");
                ctcs$wheelField.setAccessible(true);
            }
            Object sound = ctcs$wheelField.get(this);
            if (sound == null) {
                return;
            }
            if (ctcs$setPitch == null) {
                ctcs$setPitch = sound.getClass().getDeclaredMethod("setPitch", float.class);
                ctcs$setPitch.setAccessible(true);
            }
            ctcs$setPitch.invoke(sound, pitch);
        } catch (ReflectiveOperationException | RuntimeException e) {
            // Leave the pitch alone if Create renames it; the rest of the sound still works.
            ctcs$wheelField = null;
        }
    }

    @ModifyArg(method = "finalizeSharedVolume", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/trains/entity/CarriageSounds$LoopingSound;setVolume(F)V", ordinal = 0))
    private float ctcs$rollingVolume(float volume) {
        // Rolling sits 5-8 dB under a joint strike nearby, as in trackside recordings.
        return ctcs$level() * (1 - seatCrossfade.getValue()) * ctcs$falloff * .56f
            * ctcs$stock();
    }

    @ModifyArg(method = "finalizeSharedVolume", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/trains/entity/CarriageSounds$LoopingSound;setVolume(F)V", ordinal = 1))
    private float ctcs$insideVolume(float volume) {
        // Inside, the floor and the car body carry the joints; the steady rush under them stays low.
        return ctcs$level() * seatCrossfade.getValue() * .5f;
    }

    @ModifyArg(method = "finalizeSharedVolume", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/trains/entity/CarriageSounds$LoopingSound;setVolume(F)V", ordinal = 2))
    private float ctcs$roarVolume(float volume) {
        // Wheel roar and wind join in above about 25 km/h and swell with speed until about 90 km/h.
        float rise = Mth.clamp((speedFactor.getValue() - .35f) / .9f, 0, 1);
        return ctcs$level() * (1 - seatCrossfade.getValue()) * ctcs$falloff * rise * rise * .42f
            * ctcs$stock();
    }

    /** Rolling noise rises about 30 dB per tenfold speed (amplitude ~ v^1.5), so a crawling train is nearly silent. */
    @Unique
    private float ctcs$level() {
        return ctcs$near * (float) Math.pow(Math.min(1, speedFactor.getValue() / 1.2f), 1.5);
    }

    /** Beside a CFS train its bogie layers sound instead of these shared loops (ExteriorRunningSound). */
    private float ctcs$stock() {
        Carriage carriage = entity.getCarriage();
        return carriage == null ? 1 : net.createtraincontrol.client.sound.ExteriorRunningSound.stockGain(carriage.train.id);
    }
}
