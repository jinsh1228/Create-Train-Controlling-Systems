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
import net.createtraincontrol.client.sound.RailSounds;
import net.createtraincontrol.registry.CTTrains;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;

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
        return .8f + .3f * Math.min(1, speedFactor.getValue() / 1.4f);
    }

    @Inject(method = "finalizeSharedVolume", at = @At("HEAD"))
    private void ctcs$near(float volume, CallbackInfo ci) {
        // Create caps the shared volume at a tenth of its distance factor; scale it back to 0..1 for nearness.
        ctcs$near = Math.min(1, volume * 10);
    }

    @ModifyArg(method = "finalizeSharedVolume", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/trains/entity/CarriageSounds$LoopingSound;setVolume(F)V", ordinal = 0))
    private float ctcs$rollingVolume(float volume) {
        // Rolling sits 5-8 dB under a joint strike nearby, as in trackside recordings.
        return ctcs$level() * (1 - seatCrossfade.getValue() * .8f) * .56f;
    }

    @ModifyArg(method = "finalizeSharedVolume", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/trains/entity/CarriageSounds$LoopingSound;setVolume(F)V", ordinal = 1))
    private float ctcs$insideVolume(float volume) {
        return ctcs$level() * seatCrossfade.getValue() * .85f;
    }

    @ModifyArg(method = "finalizeSharedVolume", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/trains/entity/CarriageSounds$LoopingSound;setVolume(F)V", ordinal = 2))
    private float ctcs$roarVolume(float volume) {
        // Wheel roar and wind join in above about 25 km/h and swell with speed until about 90 km/h.
        float rise = Mth.clamp((speedFactor.getValue() - .35f) / .9f, 0, 1);
        return ctcs$level() * (1 - seatCrossfade.getValue()) * rise * rise * .42f;
    }

    /** Rolling noise rises about 30 dB per tenfold speed (amplitude ~ v^1.5), so a crawling train is nearly silent. */
    @Unique
    private float ctcs$level() {
        return ctcs$near * (float) Math.pow(Math.min(1, speedFactor.getValue() / 1.2f), 1.5);
    }
}
