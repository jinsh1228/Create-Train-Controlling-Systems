package net.createtraincontrol.displayboard;

import java.util.Map;

import com.george_vi.electroenergetics.devices.device.SimulatedDeviceType;
import com.george_vi.electroenergetics.foundation.base.SimpleElectricalDeviceBlock;
import com.george_vi.electroenergetics.foundation.nodes.NodeConfigurator;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.foundation.block.IBE;

import net.createtraincontrol.compat.electro.ResistiveLoadDevice;
import net.createtraincontrol.computer.MicrocomputerEntity;
import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTDevices;
import net.createtraincontrol.registry.CTItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * One panel of a liquid crystal screen. Three blocks share this class: the plain LCD board has no CEE terminals and is
 * powered through the power board it touches; the power board and the micro power board carry the two terminals at the back, and the
 * micro power board has a microcomputer built in. A screen takes its power from exactly one of these, see {@link BoardStructure}.
 */
public final class DisplayBoardBlock extends SimpleElectricalDeviceBlock<ResistiveLoadDevice> implements IBE<DisplayBoardBlockEntity>, IWrenchable {
    /** PLAIN: no terminals. POWER: terminals. MICRO: terminals and a built-in microcomputer. */
    public enum Kind {
        PLAIN, POWER, MICRO;

        /** Whether this kind can carry the CEE terminals of its screen. */
        public boolean feeds() {
            return this != PLAIN;
        }
    }

    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty TERMINALS = BooleanProperty.create("terminals");
    private static final NodeConfigurator NODES = new NodeConfigurator.Builder().add(4.5f, 4, 16).add(11.5f, 4, 16).simple(Direction.NORTH);
    private final Kind kind;

    public DisplayBoardBlock(Properties properties, Kind kind) {
        super(properties);
        this.kind = kind;
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(TERMINALS, kind.feeds()));
    }

    public Kind kind() {
        return kind;
    }

    /** The block of a panel, or null for any other block. */
    public static Kind kindOf(BlockState state) {
        return state.getBlock() instanceof DisplayBoardBlock board ? board.kind : null;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, TERMINALS);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction face = context.getClickedFace();
        return defaultBlockState().setValue(FACING, face.getAxis().isHorizontal() ? face : context.getHorizontalDirection().getOpposite())
            .setValue(TERMINALS, kind.feeds());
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
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case NORTH -> Block.box(0, 0, 12, 16, 16, 16);
            case SOUTH -> Block.box(0, 0, 0, 16, 16, 4);
            case EAST -> Block.box(0, 0, 0, 4, 16, 16);
            default -> Block.box(12, 0, 0, 16, 16, 16);
        };
    }

    @Override
    public SimulatedDeviceType<ResistiveLoadDevice> getDevice() {
        return CTDevices.RESISTIVE_LOAD.get();
    }

    @Override
    public Map<Integer, Vec3> getNodePositions(Level level, BlockPos pos, BlockState state) {
        return kind.feeds() && state.getValue(TERMINALS) ? NODES.getNodes(state.getValue(FACING)) : Map.of();
    }

    @Override
    public Vec3 getNodePosition(Level level, BlockPos pos, BlockState state, int node) {
        return kind.feeds() && state.getValue(TERMINALS) ? NODES.getNodePos(state.getValue(FACING), node) : null;
    }

    @Override
    public Class<DisplayBoardBlockEntity> getBlockEntityClass() {
        return DisplayBoardBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends DisplayBoardBlockEntity> getBlockEntityType() {
        return CTBlocks.DISPLAY_BOARD_ENTITY.get();
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState previous, boolean moved) {
        super.onPlace(state, level, pos, previous, moved);
        if (!level.isClientSide) {
            level.scheduleTick(pos, this, 1);
        }
    }

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block from, BlockPos source, boolean moved) {
        super.neighborChanged(state, level, pos, from, source, moved);
        if (!level.isClientSide) {
            level.scheduleTick(pos, this, 1);
        }
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof DisplayBoardBlockEntity board && !board.checkedStructureThisTick()) {
            BoardStructure.rebuild(level, pos);
        }
        super.tick(level.getBlockState(pos), level, pos, random);
    }

    /** The terminals are on for the one power board a screen takes its power from, and off for a plain board and for any extra power board. */
    void updateTerminals(ServerLevel level, BlockPos pos, BlockState state, boolean terminals) {
        terminals &= kind.feeds();
        if (state.getValue(TERMINALS) != terminals) {
            BlockState next = state.setValue(TERMINALS, terminals);
            if (level.setBlock(pos, next, Block.UPDATE_CLIENTS)) {
                ensureNodesExist(level, pos, next);
            }
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (kind == Kind.MICRO && !state.is(next.getBlock()) && !moved && level.getBlockEntity(pos) instanceof DisplayBoardBlockEntity panel
                && panel.builtInComputer() instanceof MicrocomputerEntity micro) {
            micro.dropContents();
        }
        super.onRemove(state, level, pos, next, moved);
        IBE.onRemove(state, level, pos, next);
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        if (context.getPlayer() == null || !context.getPlayer().mayBuild()) {
            return InteractionResult.PASS;
        }
        if (context.getLevel().getBlockEntity(context.getClickedPos()) instanceof DisplayBoardBlockEntity panel) {
            var board = panel.controller();
            if (board != null && !context.getLevel().isClientSide) {
                context.getPlayer().displayClientMessage(board.modeText(), true);
            }
        }
        return InteractionResult.SUCCESS;
    }

    /** A simple GPU installs into the built-in microcomputer of a micro power board, from any side. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (kind != Kind.MICRO || !stack.is(CTItems.SIMPLE_GPU.get())) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        if (player.isSpectator() || !player.mayBuild() || !level.mayInteract(player, pos)
                || !(level.getBlockEntity(pos) instanceof DisplayBoardBlockEntity panel) || panel.builtInComputer() == null) {
            return ItemInteractionResult.FAIL;
        }
        if (!level.isClientSide) {
            if (panel.builtInComputer() instanceof MicrocomputerEntity micro && micro.installGpu()) {
                stack.consume(1, player);
                level.playSound(null, pos, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, .7f, 1.2f);
                player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.computer.micro.gpu_installed"), true);
            } else {
                player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.computer.micro.gpu_present"), true);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    /**
     * The back of a micro power board is its computer's control face: an empty hand chooses the next app, and sneaking takes the simple
     * GPU out. The front is the screen and works like any other board.
     */
    private InteractionResult useMicrocomputer(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (kind != Kind.MICRO || hit.getDirection() != state.getValue(FACING).getOpposite() || !player.getMainHandItem().isEmpty()
                || !level.mayInteract(player, pos) || !(level.getBlockEntity(pos) instanceof DisplayBoardBlockEntity panel)
                || !(panel.builtInComputer() instanceof MicrocomputerEntity micro)) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide) {
            if (player.isShiftKeyDown()) {
                var gpu = micro.removeGpu();
                if (!gpu.isEmpty()) {
                    player.getInventory().placeItemBackInInventory(gpu);
                    level.playSound(null, pos, SoundEvents.COPPER_BREAK, SoundSource.BLOCKS, .6f, 1.2f);
                }
            } else {
                player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.computer.micro.app_chosen", micro.nextApp()), true);
                level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, .3f, 1.3f);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.mayBuild() || player.isSpectator() || !(level.getBlockEntity(pos) instanceof DisplayBoardBlockEntity panel)) {
            return InteractionResult.PASS;
        }
        var micro = useMicrocomputer(state, level, pos, player, hit);
        if (micro != InteractionResult.PASS) {
            return micro;
        }
        var board = panel.controller();
        if (board != null && board.computerClick(player, pos, hit)) {
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (board != null && board.mode() == DisplayBoardBlockEntity.DESKTOP_APP
                && hit.getDirection() == board.facing()) {
            if (level.isClientSide) {
                DisplayBoardBlockEntity.desktopClickHandler.click(board, pos, hit, player.isShiftKeyDown());
            } else {
                board.desktopAppClick(player, pos, hit);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        return InteractionResult.PASS;
    }
}
