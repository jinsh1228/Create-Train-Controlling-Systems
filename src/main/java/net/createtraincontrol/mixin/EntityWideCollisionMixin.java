package net.createtraincontrol.mixin;

import net.createtraincontrol.collision.WideCollision;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/** Entities also collide with the parts of blocks that reach beyond the one block Minecraft looks around (WideCollision). */
@Mixin(Entity.class)
abstract class EntityWideCollisionMixin {
    @Unique
    private static final ThreadLocal<Boolean> ctcs$colliding = ThreadLocal.withInitial(() -> false);

    @Inject(method = "collideBoundingBox", at = @At("HEAD"), cancellable = true)
    private static void ctcs$collideWide(Entity entity, Vec3 movement, AABB box, Level level, List<VoxelShape> hits,
                                         CallbackInfoReturnable<Vec3> result) {
        if (ctcs$colliding.get()) return;
        var wide = WideCollision.near(level, box.expandTowards(movement));
        if (wide.isEmpty()) return;
        var all = new ArrayList<VoxelShape>(hits);
        all.addAll(wide);
        ctcs$colliding.set(true);
        try {
            result.setReturnValue(Entity.collideBoundingBox(entity, movement, box, level, all));
        } finally {
            ctcs$colliding.set(false);
        }
    }
}
