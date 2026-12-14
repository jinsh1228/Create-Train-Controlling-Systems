package net.createtraincontrol.announce;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.Vec3;

/** What the train speaker and the platform speaker share. */
public final class Speakers {
    public static final DirectionProperty FACING = BlockStateProperties.FACING;

    private Speakers() { }

    /** Where the sound comes from: the middle of the front face. */
    public static Vec3 mouth(BlockPos pos, Direction facing) {
        return pos.getCenter().add(Vec3.atLowerCornerOf(facing.getNormal()).scale(0.5));
    }
}
