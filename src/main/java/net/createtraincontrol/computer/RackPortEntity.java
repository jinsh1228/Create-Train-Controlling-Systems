package net.createtraincontrol.computer;

import net.createtraincontrol.registry.CTBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The block entity of every cell of a rack cabinet but its rear terminal. Create's pumps and pipes only connect to a block with a
 * block entity, which the two cooling ports need.
 */
public final class RackPortEntity extends BlockEntity {
    public RackPortEntity(BlockPos pos, BlockState state) {
        super(CTBlocks.RACK_PORT_ENTITY.get(), pos, state);
    }
}
