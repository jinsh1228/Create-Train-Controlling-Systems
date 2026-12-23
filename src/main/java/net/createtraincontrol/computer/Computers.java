package net.createtraincontrol.computer;

import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/** Finds the computer at a position: a computer block, or the microcomputer built into a micro power board. */
public final class Computers {
    private Computers() { }

    /** The computer whose block is at {@code pos}, or null. Does not load chunks. */
    public static ControlComputerEntity at(Level level, BlockPos pos) {
        if (level == null || !level.hasChunkAt(pos)) {
            return null;
        }
        var entity = level.getBlockEntity(pos);
        if (entity instanceof ControlComputerEntity computer) {
            return computer;
        }
        return entity instanceof DisplayBoardBlockEntity board ? board.builtInComputer() : null;
    }
}
