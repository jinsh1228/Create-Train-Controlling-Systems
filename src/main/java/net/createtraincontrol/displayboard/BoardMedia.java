package net.createtraincontrol.displayboard;

import java.net.URI;

import net.createtraincontrol.compat.media.CmsBoardCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;

public final class BoardMedia {
    private BoardMedia() { }

    public static boolean available() {
        return ModList.get().isLoaded("create_media_systems");
    }

    public static DisplayBoardBlockEntity create(BlockPos pos, BlockState state) {
        return available() ? CmsBoardCompat.create(pos, state) : new DisplayBoardBlockEntity(pos, state);
    }

    public static boolean validAddress(String url) {
        if (url.length() > DisplayBoardBlockEntity.MAX_URL) {
            return false;
        }
        try {
            URI uri = URI.create(url);
            return uri.getHost() != null && uri.getUserInfo() == null
                && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    public static boolean allowed(String url) {
        return available() && validAddress(url) && CmsBoardCompat.allowed(url);
    }
}
