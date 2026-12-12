package net.createtraincontrol.block;

import net.createtraincontrol.registry.CTBlocks;

import com.simibubi.create.foundation.block.IBE;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import net.createtraincontrol.block.entity.TrainMonitorBlockEntity;
import net.createfrontier.registry.FSBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public class TrainMonitorBlock extends Block implements IBE<TrainMonitorBlockEntity>, IWrenchable {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape SHAPE = Shapes.or(box(1, 0, 4, 15, 3, 15), box(0, 4, 8, 16, 16, 16));

    public TrainMonitorBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        // The desk, display and hit area stay inside the same block in all four orientations.
        return switch (state.getValue(FACING)) {
            case SOUTH -> Shapes.or(box(1, 0, 1, 15, 3, 12), box(0, 4, 0, 16, 16, 8));
            case EAST -> Shapes.or(box(1, 0, 1, 12, 3, 15), box(0, 4, 0, 8, 16, 16));
            case WEST -> Shapes.or(box(4, 0, 1, 15, 3, 15), box(8, 4, 0, 16, 16, 16));
            default -> SHAPE;
        };
    }

    @Override
    public Class<TrainMonitorBlockEntity> getBlockEntityClass() {
        return TrainMonitorBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends TrainMonitorBlockEntity> getBlockEntityType() {
        return CTBlocks.TRAIN_MONITOR_ENTITY.get();
    }
}
