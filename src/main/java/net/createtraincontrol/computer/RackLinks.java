package net.createtraincontrol.computer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Server racks joined by optical fiber: every rack reachable through fiber blocks that touch any of its cells, whoever
 * placed it. Loaded chunks only; the search stops at {@link #MAX_FIBERS} fiber blocks and {@link #MAX_RACKS} racks.
 */
public final class RackLinks {
    public static final int MAX_FIBERS = 4096, MAX_RACKS = 32;

    private RackLinks() { }

    /** The rear terminals of the racks linked to this one, this rack's first. */
    public static List<BlockPos> find(Level level, BlockPos terminal) {
        var racks = new LinkedHashSet<BlockPos>();
        racks.add(terminal.immutable());
        var rackQueue = new ArrayDeque<BlockPos>(racks);
        var fibers = new HashSet<BlockPos>();
        var fiberQueue = new ArrayDeque<BlockPos>();
        while (!rackQueue.isEmpty()) {
            var rack = rackQueue.poll();
            var state = level.getBlockState(rack);
            if (!RackStructure.isRack(state)) {
                continue;
            }
            var front = state.getValue(ControlComputerBlock.FACING);
            var base = RackStructure.anchor(rack, state);
            for (int tier = 0; tier < RackStructure.TIERS; tier++) {
                for (int part = 0; part < 6; part++) {
                    var cell = RackStructure.cell(base, front, tier, part);
                    for (var direction : Direction.values()) {
                        var next = cell.relative(direction);
                        if (level.hasChunkAt(next) && fibers.size() < MAX_FIBERS && level.getBlockState(next).getBlock() instanceof OpticalFiberBlock
                                && fibers.add(next)) {
                            fiberQueue.add(next);
                        }
                    }
                }
            }
            while (!fiberQueue.isEmpty()) {
                var fiber = fiberQueue.poll();
                for (var direction : Direction.values()) {
                    var next = fiber.relative(direction);
                    if (!level.hasChunkAt(next)) {
                        continue;
                    }
                    var neighbor = level.getBlockState(next);
                    if (neighbor.getBlock() instanceof OpticalFiberBlock) {
                        if (fibers.size() < MAX_FIBERS && fibers.add(next)) {
                            fiberQueue.add(next);
                        }
                    } else if (RackStructure.isRack(neighbor) && racks.size() < MAX_RACKS) {
                        var other = terminal(next, neighbor);
                        if (racks.add(other)) {
                            rackQueue.add(other);
                        }
                    }
                }
            }
        }
        return new ArrayList<>(racks);
    }

    /** The rear terminal, where the computer of a rack is, for any cell of it. */
    public static BlockPos terminal(BlockPos cell, BlockState state) {
        var front = state.getValue(ControlComputerBlock.FACING);
        return RackStructure.cell(RackStructure.anchor(cell, state), front, 0, RackStructure.REAR_TERMINAL).immutable();
    }
}
