package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.registry.CTBlocks;

import net.createfrontier.computer.ControlComputerEntity;
import net.createfrontier.registry.FSBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** The rail dispatch computer: a line holder without the desktop of the control computer. */
public final class DispatchComputerEntity extends ControlComputerEntity {
    public DispatchComputerEntity(BlockPos pos, BlockState state) {
        super(CTBlocks.DISPATCH_ENTITY.get(), pos, state);
    }

    @Override
    public boolean isCommonComputer() {
        return false;
    }
}
