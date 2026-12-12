package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.registry.CTBlocks;

import net.createfrontier.computer.ControlComputerBlock;
import net.createfrontier.computer.ControlComputerEntity;
import net.createfrontier.registry.FSBlocks;
import net.minecraft.world.level.block.entity.BlockEntityType;

public final class DispatchComputerBlock extends ControlComputerBlock {
    public DispatchComputerBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntityType<? extends ControlComputerEntity> getBlockEntityType() {
        return CTBlocks.DISPATCH_ENTITY.get();
    }
}
