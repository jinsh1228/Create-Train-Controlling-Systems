package net.createtraincontrol.client;

import net.createtraincontrol.registry.CTBlocks;

import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createfrontier.registry.FSBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Opt-in development world, never used by normal gameplay. */
public final class TrainClientCheck {
    private TrainClientCheck() { }

    public static void build(ServerLevel level) {
        var blocks = java.util.List.of(CTBlocks.UNDERFLOOR_DIESEL, CTBlocks.UNDERFLOOR_GTO,
            CTBlocks.UNDERFLOOR_IGBT, CTBlocks.UNDERFLOOR_TANK, CTBlocks.UNDERFLOOR_SIC);
        Block[] floors = {Blocks.OAK_PLANKS, Blocks.IRON_BLOCK, Blocks.GLASS, Blocks.OAK_PLANKS, Blocks.OAK_PLANKS};
        for (int i = 0; i < blocks.size(); i++) {
            BlockPos pos = new BlockPos(i * 2 + 1, -59, 8);
            level.setBlock(pos, blocks.get(i).get().defaultBlockState(), 3);
            var be = (UnderfloorBlockEntity)level.getBlockEntity(pos);
            be.setConsumedItem(floors[i].asItem().getDefaultInstance());
            be.setMaterial(floors[i].defaultBlockState());
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withSuppressedOutput(),
                "give @a create_train_controlling_systems:" + ((net.createtraincontrol.block.UnderfloorBlock)blocks.get(i).get()).kind.id);
        }
        var pipe = com.simibubi.create.AllBlocks.FLUID_PIPE.get();
        for (BlockPos pos : java.util.List.of(new BlockPos(7, -59, 7), new BlockPos(7, -58, 8))) {
            level.setBlock(pos, pipe.updateBlockState(pipe.defaultBlockState(), net.minecraft.core.Direction.NORTH, null, level, pos), 3);
        }
    }
}
