package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.registry.CTBlocks;

import net.createtraincontrol.computer.ControlComputerBlock;
import net.createtraincontrol.computer.ControlComputerEntity;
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
