package net.createtraincontrol.computer;

import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The optical fiber: it links the server racks it touches into one computer. */
public final class OpticalFiberBlock extends Block {
    private static final VoxelShape CORE = Block.box(5, 5, 5, 11, 11, 11);
    private static final Map<Direction, VoxelShape> ARMS = Map.of(
        Direction.DOWN, Block.box(6, 0, 6, 10, 5, 10), Direction.UP, Block.box(6, 11, 6, 10, 16, 10),
        Direction.NORTH, Block.box(6, 6, 0, 10, 10, 5), Direction.SOUTH, Block.box(6, 6, 11, 10, 10, 16),
        Direction.WEST, Block.box(0, 6, 6, 5, 10, 10), Direction.EAST, Block.box(11, 6, 6, 16, 10, 10));
    private final VoxelShape[] shapes = new VoxelShape[64];

    public OpticalFiberBlock(BlockBehaviour.Properties properties) {
        super(properties);
        var state = stateDefinition.any();
        for (var direction : Direction.values()) {
            state = state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(direction), false);
        }
        registerDefaultState(state);
        for (int mask = 0; mask < shapes.length; mask++) {
            var shape = CORE;
            for (var arm : ARMS.entrySet()) {
                if ((mask & 1 << arm.getKey().ordinal()) != 0) {
                    shape = Shapes.or(shape, arm.getValue());
                }
            }
            shapes[mask] = shape;
        }
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        PipeBlock.PROPERTY_BY_DIRECTION.values().forEach(builder::add);
    }

    private static boolean connects(BlockState neighbor) {
        return neighbor.getBlock() instanceof OpticalFiberBlock || RackStructure.isRack(neighbor);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        var state = defaultBlockState();
        for (var direction : Direction.values()) {
            var neighbor = context.getLevel().getBlockState(context.getClickedPos().relative(direction));
            state = state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(direction), connects(neighbor));
        }
        return state;
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level, BlockPos pos,
                                     BlockPos neighborPos) {
        return state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(direction), connects(neighbor));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        int mask = 0;
        for (var direction : Direction.values()) {
            if (state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(direction))) {
                mask |= 1 << direction.ordinal();
            }
        }
        return shapes[mask];
    }
}
