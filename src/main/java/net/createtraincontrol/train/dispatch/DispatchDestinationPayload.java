package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.CreateTrainControl;

import java.util.UUID;

import io.netty.buffer.ByteBuf;
import net.createfrontier.CreateFrontier;
import net.createfrontier.displayboard.DisplayBoardBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public record DispatchDestinationPayload(BlockPos panel, UUID train, String pattern) implements CustomPacketPayload {
    private static final Type<DispatchDestinationPayload> TYPE = new Type<>(CreateTrainControl.location("board_dispatch_destination"));
    private static final StreamCodec<ByteBuf, DispatchDestinationPayload> CODEC = StreamCodec.composite(
        BlockPos.STREAM_CODEC, DispatchDestinationPayload::panel,
        UUIDUtil.STREAM_CODEC, DispatchDestinationPayload::train,
        ByteBufCodecs.stringUtf8(32), DispatchDestinationPayload::pattern,
        DispatchDestinationPayload::new);

    @Override
    public Type<DispatchDestinationPayload> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(TYPE, CODEC, (payload, context) -> payload.handle((ServerPlayer) context.player()));
    }

    private void handle(ServerPlayer player) {
        var level = player.serverLevel();
        if (!level.hasChunkAt(panel) || !(level.getBlockEntity(panel) instanceof DisplayBoardBlockEntity part)
                || !(player.pick(player.blockInteractionRange(), 0, false) instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK || !panel.equals(hit.getBlockPos())) {
            return;
        }
        var board = part.controller();
        if (board != null) {
            RailDesktopApps.queueDestination(board, player, panel, hit, train, pattern);
        }
    }
}
