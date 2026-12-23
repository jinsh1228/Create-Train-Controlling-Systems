package net.createtraincontrol.item;

import java.util.List;

import net.createtraincontrol.computer.RackStructure;
import net.createtraincontrol.computer.ControlComputerBlock;
import net.createtraincontrol.computer.ControlComputerEntity;
import net.createtraincontrol.computer.MicrocomputerEntity;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.createtraincontrol.displayboard.MicroBoard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The info link tool: connects screens to a computer and inputs to a microcomputer, in place of Display Links.
 * <ol>
 * <li>Right-click a microcomputer or a server rack to choose it.</li>
 * <li>Right-click one corner of an LCD and then the opposite corner: a range that is exactly one rectangular LCD is registered.</li>
 * <li>With a microcomputer chosen, right-click a block a Display Link could read to register it as an input (four at most).</li>
 * <li>Sneak and right-click a registered screen or input to remove it; sneak and right-click the air to forget the choice.</li>
 * </ol>
 * Screens and inputs must be in the same dimension and within 32 blocks of a microcomputer or 256 of a rack.
 */
public final class InfoLinkToolItem extends Item {
    private static final String COMPUTER = "Computer", DIMENSION = "Dimension", CORNER = "Corner";

    public InfoLinkToolItem(Properties properties) {
        super(properties);
    }

    /** The computer a clicked block belongs to: a microcomputer, or the terminal of a server rack. */
    public static ControlComputerEntity computerAt(Level level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (RackStructure.isRack(state) && state.getValue(RackStructure.CABINET)) {
            var terminal = RackStructure.cell(RackStructure.anchor(pos, state), state.getValue(ControlComputerBlock.FACING), 0,
                RackStructure.REAR_TERMINAL);
            return level.hasChunkAt(terminal) && level.getBlockEntity(terminal) instanceof ControlComputerEntity computer
                && computer.isCommonComputer() ? computer : null;
        }
        return level.getBlockEntity(pos) instanceof MicrocomputerEntity micro ? micro
            : level.getBlockEntity(pos) instanceof DisplayBoardBlockEntity board ? board.builtInComputer() : null;
    }

    private static CompoundTag data(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    private static void save(ItemStack stack, CompoundTag tag) {
        CustomData.set(DataComponents.CUSTOM_DATA, stack, tag);
    }

    /** The chosen computer's position when it is in this level, or null. */
    public static BlockPos chosen(ItemStack stack, Level level) {
        var tag = data(stack);
        return tag.contains(COMPUTER) && level.dimension().location().toString().equals(tag.getString(DIMENSION))
            ? BlockPos.of(tag.getLong(COMPUTER)) : null;
    }

    /** The first corner of a range being chosen, or null. */
    public static BlockPos corner(ItemStack stack) {
        var tag = data(stack);
        return tag.contains(CORNER) ? BlockPos.of(tag.getLong(CORNER)) : null;
    }

    private static void choose(ItemStack stack, Level level, BlockPos computer) {
        var tag = new CompoundTag();
        tag.putLong(COMPUTER, computer.asLong());
        tag.putString(DIMENSION, level.dimension().location().toString());
        save(stack, tag);
    }

    private static void setCorner(ItemStack stack, BlockPos corner) {
        var tag = data(stack);
        if (corner == null) {
            tag.remove(CORNER);
        } else {
            tag.putLong(CORNER, corner.asLong());
        }
        save(stack, tag);
    }

    private static net.minecraft.network.chat.MutableComponent text(String key, Object... args) {
        return Component.translatable("item.create_train_controlling_systems.info_link_tool." + key, args);
    }

    /** The name of a computer and its display slots in use, as the tool shows them. */
    public static Component status(ControlComputerEntity computer) {
        return text("status", computer.getBlockState().getBlock().getName(), net.createtraincontrol.computer.ComputerSlots.registered(computer),
            net.createtraincontrol.computer.ComputerSlots.capacity(computer));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        var level = context.getLevel();
        if (player == null || player.isSpectator() || !player.mayBuild()) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        var result = use((ServerLevel) level, player, context.getItemInHand(), context.getClickedPos());
        player.displayClientMessage(result, true);
        return InteractionResult.SUCCESS;
    }

    /** Server: one right-click on a block with the tool. Returns the message for the player. Also used by tests and fixtures. */
    public static Component use(ServerLevel level, Player player, ItemStack stack, BlockPos pos) {
        var clicked = computerAt(level, pos);
        if (clicked != null) {
            if (!clicked.mayLink(player)) {
                return text("denied");
            }
            choose(stack, level, clicked.getBlockPos());
            level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, .3f, 1.5f);
            return text("chosen", status(clicked));
        }
        var chosen = chosen(stack, level);
        var entity = chosen == null ? null : net.createtraincontrol.computer.Computers.at(level, chosen);
        var computer = entity != null && (entity.isCommonComputer() || entity.isMicrocomputer()) ? entity : null;
        if (computer == null) {
            return text(data(stack).contains(COMPUTER) && chosen == null ? "other_dimension" : "choose_computer");
        }
        if (!computer.mayLink(player)) {
            return text("denied");
        }
        if (level.getBlockEntity(pos) instanceof DisplayBoardBlockEntity panel) {
            return screen(level, player, stack, computer, panel, pos);
        }
        if (computer instanceof MicrocomputerEntity micro && MicroBoard.readable(level, pos)) {
            return input(player, micro, pos);
        }
        return text("nothing");
    }

    private static Component screen(ServerLevel level, Player player, ItemStack stack, ControlComputerEntity computer,
                                    DisplayBoardBlockEntity panel, BlockPos pos) {
        var board = panel.controller();
        if (player.isShiftKeyDown()) {
            setCorner(stack, null);
            if (board != null && board.builtInLinked()) {
                return text("built_in");
            }
            if (board != null && computer.holdsScreen(board.getBlockPos())) {
                board.unregister();
                return text("removed", status(computer));
            }
            return text("not_registered");
        }
        var first = corner(stack);
        if (first == null || !(level.getBlockEntity(first) instanceof DisplayBoardBlockEntity)) {
            setCorner(stack, pos.immutable());
            return text("corner");
        }
        setCorner(stack, null);
        if (board != null && board.builtInLinked()) {
            return text("built_in");
        }
        Component refusal = refusal(level, computer, first, pos, board);
        if (refusal != null) {
            return refusal;
        }
        if (!board.registerWith(computer)) {
            return text("full", net.createtraincontrol.computer.ComputerSlots.registered(computer),
                net.createtraincontrol.computer.ComputerSlots.capacity(computer));
        }
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, .6f, 1.4f);
        return text("registered", status(computer));
    }

    /** Why a range cannot be registered as a screen of this computer, or null when it can. */
    public static Component refusal(Level level, ControlComputerEntity computer, BlockPos first, BlockPos second,
                                    DisplayBoardBlockEntity board) {
        if (board == null || !(level.getBlockEntity(first) instanceof DisplayBoardBlockEntity other) || other.controller() != board) {
            return text("incomplete");
        }
        var right = board.facing().getCounterClockWise();
        var origin = board.getBlockPos();
        int r1 = column(origin, first, right), r2 = column(origin, second, right);
        int y1 = first.getY() - origin.getY(), y2 = second.getY() - origin.getY();
        if (Math.min(r1, r2) != 0 || Math.max(r1, r2) != board.width() - 1 || Math.min(y1, y2) != 0 || Math.max(y1, y2) != board.height() - 1) {
            return text("incomplete");
        }
        var owner = board.registeredComputer();
        var holder = owner == null ? null : net.createtraincontrol.computer.Computers.at(level, owner);
        if (holder != null && holder.holdsScreen(origin)) {
            return text(holder == computer ? "already" : "taken");
        }
        var end = origin.relative(right, board.width() - 1).above(board.height() - 1);
        for (var corner : List.of(origin, end, origin.relative(right, board.width() - 1), origin.above(board.height() - 1))) {
            if (!within(computer, corner)) {
                return text("too_far", computer.linkReach());
            }
        }
        if (net.createtraincontrol.computer.ComputerSlots.registered(computer) >= net.createtraincontrol.computer.ComputerSlots.capacity(computer)) {
            return text("full", net.createtraincontrol.computer.ComputerSlots.registered(computer),
                net.createtraincontrol.computer.ComputerSlots.capacity(computer));
        }
        return null;
    }

    private static int column(BlockPos origin, BlockPos pos, net.minecraft.core.Direction right) {
        return (pos.getX() - origin.getX()) * right.getStepX() + (pos.getZ() - origin.getZ()) * right.getStepZ();
    }

    /**
     * Whether a block is within reach of the computer: measured between block centers, from any rack linked to it.
     */
    public static boolean within(ControlComputerEntity computer, BlockPos pos) {
        int reach = computer.linkReach();
        for (var rack : computer.linkedComputers()) {
            if (Vec3.atCenterOf(rack.getBlockPos()).distanceToSqr(Vec3.atCenterOf(pos)) <= (double) reach * reach) {
                return true;
            }
        }
        return false;
    }

    private static Component input(Player player, MicrocomputerEntity micro, BlockPos pos) {
        if (player.isShiftKeyDown()) {
            return micro.removeInput(pos) ? text("input_removed", micro.inputs().size(), MicrocomputerEntity.MAX_INPUTS)
                : text("not_registered");
        }
        if (micro.hasInput(pos)) {
            return text("input_already");
        }
        if (!within(micro, pos)) {
            return text("too_far", micro.linkReach());
        }
        if (!micro.addInput(pos)) {
            return text("inputs_full", MicrocomputerEntity.MAX_INPUTS);
        }
        return text("input_added", micro.inputs().size(), MicrocomputerEntity.MAX_INPUTS);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide) {
                save(stack, new CompoundTag());
                player.displayClientMessage(text("cleared"), true);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        return InteractionResultHolder.pass(stack);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return data(stack).contains(COMPUTER);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        var tag = data(stack);
        if (tag.contains(COMPUTER)) {
            var pos = BlockPos.of(tag.getLong(COMPUTER));
            tooltip.add(text("tooltip_chosen", pos.getX(), pos.getY(), pos.getZ(),
                ResourceLocation.tryParse(tag.getString(DIMENSION)) == null ? "" : tag.getString(DIMENSION)).withStyle(net.minecraft.ChatFormatting.GRAY));
        } else {
            tooltip.add(text("tooltip_empty").withStyle(net.minecraft.ChatFormatting.GRAY));
        }
    }
}
