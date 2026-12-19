package net.createtraincontrol.lcd.block;

import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTItems;

import com.simibubi.create.content.decoration.copycat.CopycatBlock;
import com.simibubi.create.content.decoration.copycat.CopycatBlockEntity;
import com.simibubi.create.content.equipment.wrench.IWrenchable;

import net.createfrontier.registry.FSBlocks;
import net.createfrontier.registry.FSItems;
import net.createmod.catnip.math.VoxelShaper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.createtraincontrol.lcd.LcdMountBounds;

import java.util.ArrayList;
import java.util.List;

public final class LcdBlock extends CopycatBlock {
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final IntegerProperty THICKNESS = IntegerProperty.create("thickness", 0, 12);
    public static final IntegerProperty TOP_THICKNESS =
            IntegerProperty.create("top_thickness", 0, 13);
    public static final int DEFAULT_THICKNESS = 4;
    private static final VoxelShaper[][] SHAPES = createShapes();

    private static VoxelShaper[][] createShapes() {
        var shapes = new VoxelShaper[13][13];
        for (int top = 0; top <= 12; top++) {
            for (int bottom = 0; bottom <= 12; bottom++) {
                float back = backZ(top, bottom);
                VoxelShape shape = Shapes.empty();
                // shortcut: approximate the sloped face in one-pixel steps until collision supports angled surfaces
                for (int y = 3; y < 13; y++) {
                    float front = Math.min(frontZ(y, top, bottom), frontZ(y + 1, top, bottom));
                    if (front < back) shape = Shapes.or(shape, Block.box(0, y, front, 16, y + 1, back));
                }
                if (shape.isEmpty()) shape = Block.box(0, 3, back - 0.125, 16, 13, back);
                shapes[top][bottom] = VoxelShaper.forDirectional(shape, Direction.NORTH);
            }
        }
        return shapes;
    }

    // ponytail: unbounded only in theory; extents snap to the designer's steps, and it is dropped once it grows large.
    private static final java.util.Map<List<Object>, VoxelShaper> WIDE_SHAPES = new java.util.concurrent.ConcurrentHashMap<>();

    /** The shape of a mount stretched to {@code bounds}, which ends where a sloped front reaches the wall, as LcdModel draws it. */
    static VoxelShaper wideShape(LcdMountBounds bounds, int top, int bottom) {
        if (WIDE_SHAPES.size() > 256) WIDE_SHAPES.clear();
        return WIDE_SHAPES.computeIfAbsent(List.of(bounds, top, bottom), key -> {
            var extent = bounds.clip(top, bottom);
            float back = backZ(top, bottom);
            double minX = 16 - extent.maxX();
            double maxX = 16 - extent.minX();
            VoxelShape shape = Shapes.empty();
            if (top == bottom) {
                if (bottom > 0) shape = Block.box(minX, extent.minY(), back - bottom, maxX, extent.maxY(), back);
            } else {
                for (float y = extent.minY(); y < extent.maxY(); y++) {
                    float next = Math.min(y + 1, extent.maxY());
                    float front = Math.min(frontZ(y, top, bottom), frontZ(next, top, bottom));
                    if (front < back) shape = Shapes.or(shape, Block.box(minX, y, front, maxX, next, back));
                }
            }
            if (shape.isEmpty()) shape = Block.box(minX, extent.minY(), back - 0.125, maxX, extent.maxY(), back);
            return VoxelShaper.forDirectional(shape.optimize(), Direction.NORTH);
        });
    }

    public static int topThickness(BlockState state) {
        int top = state.getValue(TOP_THICKNESS);
        return top == 0 ? state.getValue(THICKNESS) : top - 1;
    }

    /** The mount's back lies on the back face of its block, so it touches the wall behind; its depth grows toward the viewer. */
    public static float backZ(float top, float bottom) {
        return 16;
    }

    public static float frontZ(float y, float top, float bottom) {
        return backZ(top, bottom) - bottom + (bottom - top) * (y - 3) / 10;
    }

    public LcdBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(THICKNESS, DEFAULT_THICKNESS)
                .setValue(TOP_THICKNESS, 0));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getNearestLookingDirection().getOpposite());
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, THICKNESS, TOP_THICKNESS);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        // The mount stretches to fit its displays, so it is solid wherever it is drawn. Collision reaches one block
        // around this one at most, as Minecraft looks no further for blocks with a large collision shape.
        if (level.getBlockEntity(pos) instanceof LcdBlockEntity lcd && !lcd.mountBounds().equals(LcdMountBounds.DEFAULT)) {
            return wideShape(lcd.mountBounds(), topThickness(state), state.getValue(THICKNESS)).get(state.getValue(FACING));
        }
        return SHAPES[topThickness(state)][state.getValue(THICKNESS)].get(state.getValue(FACING));
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public BlockEntityType<? extends CopycatBlockEntity> getBlockEntityType() {
        return CTBlocks.TRAIN_LCD_ENTITY.get();
    }

    @Override
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        List<ItemStack> drops = super.getDrops(state, builder);
        if (!(builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof LcdBlockEntity lcd)
                || lcd.extraDisplayCount() == 0) return drops;
        List<ItemStack> result = new ArrayList<>(drops);
        result.add(new ItemStack(CTItems.TRAIN_LCD_SCREEN.get(), lcd.extraDisplayCount()));
        return result;
    }

    @Override
    public boolean isAcceptedRegardless(BlockState material) {
        return true;
    }

    @Override
    public boolean canConnectTexturesToward(BlockAndTintGetter level, BlockPos from, BlockPos to, BlockState state) {
        return false;
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        if (context.getPlayer() == null || !context.getPlayer().mayBuild()) return InteractionResult.PASS;
        if (!context.getLevel().isClientSide()) {
            InteractionResult result = super.onWrenched(state, context);
            if (result.consumesAction()) return result;
            context.getLevel().setBlockAndUpdate(context.getClickedPos(), getRotatedBlockState(state, context.getClickedFace()));
            IWrenchable.playRotateSound(context.getLevel(), context.getClickedPos());
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        if (context.getPlayer() == null || !context.getPlayer().mayBuild()) return InteractionResult.PASS;
        if (context.getLevel().getBlockEntity(context.getClickedPos()) instanceof LcdBlockEntity lcd && lcd.hasCustomMaterial()) {
            if (!context.getLevel().isClientSide()) return super.onWrenched(state, context);
            return InteractionResult.SUCCESS;
        }
        return super.onSneakWrenched(state, context);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                             Player player, InteractionHand hand, BlockHitResult hit) {
        if (!player.mayBuild() || player.isSpectator()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (stack.is(CTItems.TRAIN_LCD_SCREEN.get()) && level.getBlockEntity(pos) instanceof LcdBlockEntity lcd) {
            if (level.isClientSide()) return ItemInteractionResult.SUCCESS;
            return lcd.attach(player, hit.getLocation()) ? ItemInteractionResult.SUCCESS : ItemInteractionResult.FAIL;
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.getMainHandItem().isEmpty() || !player.mayBuild() || player.isSpectator()
                || !(level.getBlockEntity(pos) instanceof LcdBlockEntity lcd)) return InteractionResult.PASS;
        if (!level.isClientSide()
                && player.isShiftKeyDown()
                && !lcd.panels().isEmpty()) {
            lcd.detach(player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }
}
