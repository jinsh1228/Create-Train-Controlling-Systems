package net.createtraincontrol.block;

import net.createtraincontrol.registry.CTBlocks;

import com.simibubi.create.content.decoration.copycat.CopycatBlock;
import com.simibubi.create.content.decoration.copycat.CopycatBlockEntity;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.UnderfloorKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.fluids.FluidUtil;

public class UnderfloorBlock extends CopycatBlock {
    public final UnderfloorKind kind;
    private static final VoxelShape FLOOR = box(0, 14, 0, 16, 16, 16);
    private static final VoxelShape SHAPE = Shapes.or(box(1, 1, 1, 15, 14, 15), FLOOR);
    private static final VoxelShape TANK_SHAPE = Shapes.or(box(1, 3, 3, 15, 14, 13), FLOOR);
    private static final VoxelShape TANK_SHAPE_X = Shapes.or(box(3, 3, 1, 13, 14, 15), FLOOR);
    /** Authored facing north: the front faces the player who placed it. */
    public static final net.minecraft.world.level.block.state.properties.DirectionProperty FACING =
        net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

    public UnderfloorBlock(Properties properties, UnderfloorKind kind) {
        super(properties);
        this.kind = kind;
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
        var state = super.getStateForPlacement(context);
        return (state == null ? defaultBlockState() : state).setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, net.minecraft.world.level.block.Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, net.minecraft.world.level.block.Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.getBlockEntity(pos) instanceof UnderfloorBlockEntity equipment && !equipment.soundProfile().isEmpty()) {
            var data = stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.EMPTY);
            equipment.soundProfile(data.copyTag().getString("SoundProfile"));
        }
        if (kind == UnderfloorKind.BATTERY && level.getBlockEntity(pos) instanceof UnderfloorBlockEntity battery) {
            var data = stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.EMPTY);
            battery.restoreBattery(data.copyTag().getDouble("BatteryCharge"));
        }
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, net.minecraft.world.phys.HitResult target,
        net.minecraft.world.level.LevelReader level, BlockPos pos, Player player) {
        var stack = super.getCloneItemStack(state, target, level, pos, player);
        if (stack.is(asItem()) && level.getBlockEntity(pos) instanceof UnderfloorBlockEntity equipment && !equipment.soundProfile().isEmpty()) {
            var tag = new net.minecraft.nbt.CompoundTag();
            tag.putString("SoundProfile", equipment.soundProfile());
            stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
        }
        return stack;
    }

    @Override
    public BlockEntityType<? extends CopycatBlockEntity> getBlockEntityType() {
        return CTBlocks.UNDERFLOOR_ENTITY.get();
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return kind != UnderfloorKind.TANK ? SHAPE : state.getValue(FACING).getAxis() == Direction.Axis.X ? TANK_SHAPE_X : TANK_SHAPE;
    }

    @Override
    public boolean canConnectTexturesToward(BlockAndTintGetter level, BlockPos from, BlockPos to, BlockState state) {
        return from.getY() == to.getY();
    }

    @Override
    public boolean canFaceBeOccluded(BlockState state, Direction face) {
        return face == Direction.UP;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
        Player player, InteractionHand hand, BlockHitResult hit) {
        if (kind == UnderfloorKind.TANK && hit.getDirection() != Direction.UP
            && level.getBlockEntity(pos) instanceof UnderfloorBlockEntity tank
            && FluidUtil.interactWithFluidHandler(player, hand, tank.tank())) {
            return ItemInteractionResult.SUCCESS;
        }
        if (hit.getDirection() == Direction.UP) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }
}
