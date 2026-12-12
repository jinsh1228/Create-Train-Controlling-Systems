package net.createtraincontrol.compat.train;

import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Loaded only when Sable is installed. Never creates a sub-level or a physics body. */
public final class SableMass {
    private SableMass() { }

    public static double units(BlockGetter level, BlockPos pos, BlockState state) {
        return PhysicsBlockPropertyHelper.getMass(level, pos, state);
    }
}
