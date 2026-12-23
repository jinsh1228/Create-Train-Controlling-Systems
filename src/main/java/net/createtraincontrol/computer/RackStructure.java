package net.createtraincontrol.computer;

import net.createtraincontrol.registry.CTBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class RackStructure {
    public static final int TIERS = 3;
    public static final int PER_TIER = 4;
    public static final int CAPACITY = TIERS * PER_TIER;
    public static final IntegerProperty TIER = IntegerProperty.create("tier", 0, TIERS - 1);
    public static final IntegerProperty PART = IntegerProperty.create("part", 0, 5);
    public static final IntegerProperty LAYERS = IntegerProperty.create("layers", 0, PER_TIER);
    public static final BooleanProperty CABINET = BooleanProperty.create("cabinet");
    public static final int REAR_TERMINAL = 4;
    private static final VoxelShape[] SHAPES = {
        Shapes.empty(), Block.box(0, 0, 0, 16, 4, 16), Block.box(0, 0, 0, 16, 8, 16),
        Block.box(0, 0, 0, 16, 12, 16), Block.box(0, 0, 0, 16, 16, 16)
    };
    private static final VoxelShape[][][] CABINET_SHAPES = cabinetShapes();
    private static final ThreadLocal<Boolean> UPDATING = ThreadLocal.withInitial(() -> false);

    private RackStructure() { }

    static void addProperties(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(TIER, PART, LAYERS, CABINET);
    }

    static VoxelShape shape(BlockState state) {
        int layers = state.getValue(LAYERS);
        if (state.getValue(CABINET)) {
            int part = state.getValue(PART);
            Direction front = state.getValue(ControlComputerBlock.FACING);
            return CABINET_SHAPES[front.get2DDataValue()][part][layers];
        }
        return SHAPES[layers];
    }

    public static boolean isRack(BlockState state) {
        return state.is(CTBlocks.RACK_MEMBER.get()) && state.getValue(CABINET) || state.is(CTBlocks.SERVER_RACK.get());
    }

    public static BlockPos anchor(BlockPos pos, BlockState state) {
        Direction front = state.getValue(ControlComputerBlock.FACING);
        int part = state.getValue(PART);
        return pos.below(state.getValue(TIER)).relative(front.getCounterClockWise(), part % 2).relative(front, part / 2);
    }

    public static BlockPos cell(BlockPos base, Direction front, int tier, int part) {
        return base.above(tier).relative(front.getClockWise(), part % 2).relative(front.getOpposite(), part / 2);
    }

    public static BlockState cellState(Direction front, int tier, int part, int layers, boolean cabinet) {
        Block block = CTBlocks.RACK_MEMBER.get();
        if (cabinet && tier == 0 && part == REAR_TERMINAL) {
            block = CTBlocks.SERVER_RACK.get();
        }
        return block.defaultBlockState().setValue(ControlComputerBlock.FACING, front)
            .setValue(TIER, tier).setValue(PART, part).setValue(LAYERS, layers).setValue(CABINET, cabinet);
    }

    // -1 denotes a blocked, inconsistent, or unloaded tier. Zero is an unpopulated tier.
    private static int layers(Level level, BlockPos base, Direction front, int tier, boolean cabinet) {
        BlockPos first = cell(base, front, tier, 0);
        if (!level.hasChunkAt(first)) {
            return -1;
        }
        BlockState start = level.getBlockState(first);
        int count = isRack(start) ? start.getValue(LAYERS) : 0;
        for (int part = 0; part < 6; part++) {
            BlockPos pos = cell(base, front, tier, part);
            if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)) {
                return -1;
            }
            BlockState state = level.getBlockState(pos);
            if (!cabinet && count == 0 ? !state.isAir() : state != cellState(front, tier, part, count, cabinet)) {
                return -1;
            }
        }
        return count;
    }

    public static int installed(Level level, BlockPos base, Direction front, boolean cabinet) {
        int count = 0;
        for (int tier = 0; tier < TIERS; tier++) {
            count += Math.max(0, layers(level, base, front, tier, cabinet));
        }
        return count;
    }

    public static boolean placeCabinet(Level level, BlockPos base, Direction front, Player player) {
        for (int tier = 0; tier < TIERS; tier++) {
            for (int part = 0; part < 6; part++) {
                var pos = cell(base, front, tier, part);
                if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos) || !level.getBlockState(pos).isAir()
                        || !mayPlace(level, player, pos, cellState(front, tier, part, 0, true))) {
                    return false;
                }
            }
        }
        if (level.isClientSide) {
            return true;
        }
        for (int tier = 0; tier < TIERS; tier++) {
            if (!writeTier(level, base, front, tier, -1, 0, true)) {
                for (int previous = 0; previous < tier; previous++) {
                    writeTier(level, base, front, previous, 0, -1, true);
                }
                return false;
            }
        }
        BlockPos terminal = cell(base, front, 0, REAR_TERMINAL);
        CTBlocks.SERVER_RACK.get().setPlacedBy(level, terminal, level.getBlockState(terminal), player, player.getMainHandItem());
        return true;
    }

    private static boolean mayPlace(Level level, Player player, BlockPos pos, BlockState state) {
        return level.mayInteract(player, pos) && level.getWorldBorder().isWithinBounds(pos)
            && level.isUnobstructed(state, pos, CollisionContext.empty());
    }

    public static boolean addCluster(Level level, BlockPos base, Direction front, Player player, boolean cabinet) {
        for (int tier = 0; tier < TIERS; tier++) {
            int count = layers(level, base, front, tier, cabinet);
            if (count < 0) {
                return false;
            }
            if (count == PER_TIER) {
                continue;
            }
            for (int part = 0; part < 6; part++) {
                BlockPos pos = cell(base, front, tier, part);
                if (!mayPlace(level, player, pos, cellState(front, tier, part, count + 1, cabinet))) {
                    return false;
                }
            }
            if (level.isClientSide) {
                return true;
            }
            int old = !cabinet && count == 0 ? -1 : count;
            if (!writeTier(level, base, front, tier, old, count + 1, cabinet)) {
                return false;
            }
            BlockPos controller = cell(base, front, 0, cabinet ? REAR_TERMINAL : 0);
            if (level.getBlockEntity(controller) instanceof ControlComputerEntity computer) {
                computer.addCluster();
                computer.refreshRack();
            }
            return true;
        }
        return false;
    }

    private static boolean writeTier(Level level, BlockPos base, Direction front, int tier, int old, int layers, boolean cabinet) {
        UPDATING.set(true);
        try {
            for (int part = 0; part < 6; part++) {
                BlockState next = layers < 0 ? Blocks.AIR.defaultBlockState() : cellState(front, tier, part, layers, cabinet);
                if (!level.setBlock(cell(base, front, tier, part), next, Block.UPDATE_ALL)) {
                    for (int rollback = part - 1; rollback >= 0; rollback--) {
                        BlockState previous = old < 0 ? Blocks.AIR.defaultBlockState() : cellState(front, tier, rollback, old, cabinet);
                        level.setBlock(cell(base, front, tier, rollback), previous, Block.UPDATE_ALL);
                    }
                    return false;
                }
            }
            return true;
        } finally {
            UPDATING.remove();
        }
    }

    static void removeTier(Level level, BlockPos pos, BlockState state, BlockState replacement) {
        if (level.isClientSide || replacement.is(state.getBlock()) || UPDATING.get()) {
            return;
        }
        BlockPos base = anchor(pos, state);
        Direction front = state.getValue(ControlComputerBlock.FACING);
        if (state.getValue(CABINET)) {
            removeCabinet(level, pos, state, base, front);
            return;
        }
        int tier = state.getValue(TIER);
        UPDATING.set(true);
        try {
            for (int part = 0; part < 6; part++) {
                BlockPos other = cell(base, front, tier, part);
                // Load the other cells on dismantle so an unloaded fragment cannot drop the trays again.
                if (!other.equals(pos)
                        && level.getBlockState(other) == cellState(front, tier, part, state.getValue(LAYERS), false)) {
                    level.removeBlock(other, false);
                }
            }
        } finally {
            UPDATING.remove();
        }
        if (level.getBlockEntity(base) instanceof ControlComputerEntity computer) {
            computer.refreshRack();
        }
    }

    private static void removeCabinet(Level level, BlockPos pos, BlockState removed, BlockPos base, Direction front) {
        UPDATING.set(true);
        try {
            for (int tier = 0; tier < TIERS; tier++) {
                int count = 0;
                for (int part = 0; part < 6; part++) {
                    BlockPos cell = cell(base, front, tier, part);
                    BlockState state = cell.equals(pos) ? removed : level.getBlockState(cell);
                    if (isRack(state) && state.getValue(CABINET) && anchor(cell, state).equals(base)) {
                        count = Math.max(count, state.getValue(LAYERS));
                        if (!cell.equals(pos)) {
                            level.removeBlock(cell, false);
                        }
                    }
                }
            }
        } finally {
            UPDATING.remove();
        }
        // The clusters keep their CPU designs: the rack's computer drops them as it is removed (ControlComputerEntity.removed).
    }

    /**
     * Sets the trays of a cabinet to {@code count} clusters, filling the tiers from the bottom. Used when the trays do not match the
     * clusters the computer keeps: standard clusters of 1.0.7 and earlier have no CPU design and are gone. False when a tier is
     * unloaded or blocked, so nothing changes then.
     */
    public static boolean syncTrays(Level level, BlockPos base, Direction front, int count) {
        int[] now = new int[TIERS];
        for (int tier = 0; tier < TIERS; tier++) {
            now[tier] = layers(level, base, front, tier, true);
            if (now[tier] < 0) {
                return false;
            }
        }
        for (int tier = 0; tier < TIERS; tier++) {
            int wanted = Math.clamp(count - tier * PER_TIER, 0, PER_TIER);
            if (now[tier] != wanted && !writeTier(level, base, front, tier, now[tier], wanted, true)) {
                return false;
            }
        }
        return true;
    }

    private static VoxelShape[][][] cabinetShapes() {
        var shapes = new VoxelShape[4][6][PER_TIER + 1];
        for (Direction front : Direction.Plane.HORIZONTAL) {
            for (int part = 0; part < 6; part++) {
                Direction side = part % 2 == 0 ? front.getCounterClockWise() : front.getClockWise();
                VoxelShape frame = panel(side);
                if (part >= REAR_TERMINAL) {
                    frame = Shapes.or(frame, panel(front.getOpposite()));
                }
                for (int layers = 0; layers <= PER_TIER; layers++) {
                    shapes[front.get2DDataValue()][part][layers] = Shapes.or(frame, SHAPES[layers]);
                }
            }
        }
        return shapes;
    }

    private static VoxelShape panel(Direction direction) {
        return switch (direction) {
            case NORTH -> Block.box(0, 0, 0, 16, 16, 0.75);
            case SOUTH -> Block.box(0, 0, 15.25, 16, 16, 16);
            case WEST -> Block.box(0, 0, 0, 0.75, 16, 16);
            case EAST -> Block.box(15.25, 0, 0, 16, 16, 16);
            default -> throw new IllegalArgumentException("Rack panels are horizontal");
        };
    }
}
