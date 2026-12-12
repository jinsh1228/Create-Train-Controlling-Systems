package net.createtraincontrol.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.AllSoundEvents;
import com.simibubi.create.content.trains.entity.CarriageSounds;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Suppress only this carriage's steam chuffs and the composite steam arrival release. */
@Mixin(value = CarriageSounds.class, remap = false)
public class CarriageSteamSoundMixin {
    @Shadow CarriageContraptionEntity entity;

    private boolean frontier$customTraction() {
        var view = entity.getCarriage() == null ? null : TrainTraction.monitorView(entity.getCarriage().train.id);
        return TrainTraction.enabled() && view != null && view.enabled();
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lcom/simibubi/create/AllSoundEvents$SoundEntry;playAt(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/phys/Vec3;FFZ)V"))
    private void frontier$noSteam(AllSoundEvents.SoundEntry sound, Level level, Vec3 pos, float volume, float pitch,
            boolean delay, Operation<Void> original) {
        if (sound != AllSoundEvents.STEAM || !frontier$customTraction()) {
            original.call(sound, level, pos, volume, pitch, delay);
        }
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;playLocalSound(DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZ)V"))
    private void frontier$noSteamRelease(Level level, double x, double y, double z, SoundEvent sound, SoundSource source,
            float volume, float pitch, boolean delay, Operation<Void> original) {
        if (!frontier$customTraction()) {
            original.call(level, x, y, z, sound, source, volume, pitch, delay);
        }
    }
}
