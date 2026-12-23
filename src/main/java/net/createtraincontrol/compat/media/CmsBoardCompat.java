package net.createtraincontrol.compat.media;

import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** Loaded only after ModList confirms CMS, keeping optional interfaces out of the common factory's verifier. */
public final class CmsBoardCompat {
    private CmsBoardCompat() { }

    public static DisplayBoardBlockEntity create(BlockPos pos, BlockState state) {
        return new MediaBoardBlockEntity(pos, state);
    }

    public static boolean allowed(String url) {
        return org.haruyq.createmediasystems.api.media.MediaLinks.allowed(url);
    }
}
