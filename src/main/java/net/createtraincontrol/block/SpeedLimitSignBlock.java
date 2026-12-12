package net.createtraincontrol.block;

import net.createtraincontrol.registry.CTBlocks;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.foundation.block.IBE;
import net.createtraincontrol.block.entity.SpeedLimitSignBlockEntity;
import net.createfrontier.registry.FSBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A trackside sign that starts or lifts a speed limit at the point of track it is aimed at. */
public class SpeedLimitSignBlock extends Block implements IBE<SpeedLimitSignBlockEntity>, IWrenchable {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** Set while the sign lifts the limit: the plate then shows the end-of-limit pattern instead of a figure. */
    public static final BooleanProperty END = BooleanProperty.create("end");
    private static final VoxelShape POST = box(7, 0, 7, 9, 4, 9);

    public SpeedLimitSignBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(END, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, END);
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
        return Shapes.or(POST, switch (state.getValue(FACING)) {
            case SOUTH -> box(2, 4, 8, 14, 16, 10);
            case EAST -> box(8, 4, 2, 10, 16, 14);
            case WEST -> box(6, 4, 2, 8, 16, 14);
            default -> box(2, 4, 6, 14, 16, 8);
        });
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        IBE.onRemove(state, level, pos, newState);
    }

    @Override
    public Class<SpeedLimitSignBlockEntity> getBlockEntityClass() {
        return SpeedLimitSignBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends SpeedLimitSignBlockEntity> getBlockEntityType() {
        return CTBlocks.SPEED_LIMIT_SIGN_ENTITY.get();
    }
}
