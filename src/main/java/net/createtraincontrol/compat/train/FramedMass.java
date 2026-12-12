package net.createtraincontrol.compat.train;

import net.createtraincontrol.train.TrainMass;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import xfacthd.framedblocks.api.block.IFramedBlock;
import xfacthd.framedblocks.api.block.blockentity.FramedBlockEntity;
import xfacthd.framedblocks.common.block.IFramedDoubleBlock;
import xfacthd.framedblocks.common.blockentity.doubled.FramedDoubleBlockEntity;

public final class FramedMass {
    private FramedMass() { }

    public static boolean handles(BlockState state) {
        return state.getBlock() instanceof IFramedBlock;
    }

    public static double kilograms(BlockGetter level, BlockPos pos, BlockState state, BlockEntity entity) {
        if (!(entity instanceof FramedBlockEntity be)) {
            return TrainMass.rawKilograms(level, pos, state);
        }
        if (be instanceof FramedDoubleBlockEntity two && state.getBlock() instanceof IFramedDoubleBlock block) {
            var pair = block.getBlockPair(state);
            return part(level, pos, pair.getA(), be.getCamo().getContent().getAsBlockState())
                + part(level, pos, pair.getB(), two.getCamoTwo().getContent().getAsBlockState());
        }
        return part(level, pos, state, be.getCamo().getContent().getAsBlockState());
    }

    private static double part(BlockGetter level, BlockPos pos, BlockState shape, BlockState camo) {
        return camo.isAir() ? TrainMass.rawKilograms(level, pos, shape)
            : TrainMass.density(level, pos, camo) * TrainMass.volume(shape.getShape(level, pos));
    }
}
