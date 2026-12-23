package net.createtraincontrol.displayboard;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

/**
 * Rebuilt on placement, neighbours and load; never scans or loads chunks during normal display ticks.
 * <p>
 * A screen takes its power from one power board: the {@code lcd_power_board} or the {@code micro_lcd_power_board} in the
 * rectangle. Only that board keeps its CEE terminals. If there are several, the lowest one, and of those the one at the back-left
 * corner side, keeps them; the others lose theirs. Without any power board the screen is valid but gets no power. A micro power
 * board that keeps its terminals registers the screen with its built-in microcomputer.
 */
public final class BoardStructure {
    public static final int MAX_SIDE = 16;

    private BoardStructure() { }

    public static void rebuild(ServerLevel level, BlockPos origin) {
        if (!(level.getBlockEntity(origin) instanceof DisplayBoardBlockEntity initial)) {
            return;
        }
        Direction facing = initial.facing(), right = facing.getCounterClockWise();
        var queue = new ArrayDeque<BlockPos>();
        Set<BlockPos> found = new HashSet<>();
        queue.add(origin);
        int minR = 0, maxR = 0, minY = 0, maxY = 0;
        boolean complete = true;
        while (!queue.isEmpty()) {
            BlockPos pos = queue.removeFirst();
            if (found.contains(pos)) {
                continue;
            }
            if (!level.hasChunkAt(pos)) {
                complete = false;
                continue;
            }
            if (!(level.getBlockEntity(pos) instanceof DisplayBoardBlockEntity board) || board.facing() != facing) {
                continue;
            }
            int r = (pos.getX() - origin.getX()) * right.getStepX() + (pos.getZ() - origin.getZ()) * right.getStepZ();
            int y = pos.getY() - origin.getY();
            if (Math.abs(r) >= MAX_SIDE || Math.abs(y) >= MAX_SIDE || found.size() >= MAX_SIDE * MAX_SIDE) {
                complete = false;
                continue;
            }
            found.add(pos);
            minR = Math.min(minR, r);
            maxR = Math.max(maxR, r);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            for (Direction direction : new Direction[] {right, right.getOpposite(), Direction.UP, Direction.DOWN}) {
                queue.add(pos.relative(direction));
            }
        }
        int width = maxR - minR + 1, height = maxY - minY + 1;
        boolean valid = complete && width <= MAX_SIDE && height <= MAX_SIDE && width * height == found.size();
        BlockPos controller = valid ? origin.relative(right, minR).above(minY) : null;
        BlockPos feeder = null;
        int feederY = Integer.MAX_VALUE, feederR = Integer.MIN_VALUE;
        for (BlockPos pos : found) {
            var kind = DisplayBoardBlock.kindOf(level.getBlockState(pos));
            if (kind == null || !kind.feeds()) {
                continue;
            }
            int r = (pos.getX() - origin.getX()) * right.getStepX() + (pos.getZ() - origin.getZ()) * right.getStepZ();
            int y = pos.getY() - origin.getY();
            if (y < feederY || y == feederY && r > feederR) {
                feeder = pos;
                feederY = y;
                feederR = r;
            }
        }
        for (BlockPos pos : found) {
            if (level.getBlockEntity(pos) instanceof DisplayBoardBlockEntity board) {
                board.setStructure(controller, valid ? width : 1, valid ? height : 1, valid && feeder != null);
                // Keep existing wires when the array is being rebuilt or a chunk is temporarily unavailable.
                if (valid) {
                    var state = board.getBlockState();
                    ((DisplayBoardBlock) state.getBlock()).updateTerminals(level, pos, state, pos.equals(feeder));
                }
            }
        }
        if (valid && feeder != null && level.getBlockEntity(feeder) instanceof DisplayBoardBlockEntity host && host.builtInComputer() != null
                && level.getBlockEntity(controller) instanceof DisplayBoardBlockEntity screen) {
            screen.linkBuiltIn(host);
        }
    }
}
