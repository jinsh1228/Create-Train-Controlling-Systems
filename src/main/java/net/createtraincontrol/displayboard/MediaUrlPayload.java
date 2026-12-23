package net.createtraincontrol.displayboard;

import io.netty.buffer.ByteBuf;

import net.createtraincontrol.CreateTrainControl;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * A URL pasted from the client's clipboard into the address bar of the image or video app on an LCD.
 * The server checks the panel, the open app, the player's permission and CMS's URL policy before storing it.
 */
public record MediaUrlPayload(BlockPos panel, int media, String url) implements CustomPacketPayload {
    public static final Type<MediaUrlPayload> TYPE = new Type<>(CreateTrainControl.location("board_media_url"));
    public static final StreamCodec<ByteBuf, MediaUrlPayload> CODEC = StreamCodec.composite(
        BlockPos.STREAM_CODEC,
        MediaUrlPayload::panel,
        ByteBufCodecs.VAR_INT,
        MediaUrlPayload::media,
        ByteBufCodecs.stringUtf8(DisplayBoardBlockEntity.MAX_URL),
        MediaUrlPayload::url,
        MediaUrlPayload::new);

    @Override
    public Type<MediaUrlPayload> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(TYPE, CODEC, (payload, context) -> handle((ServerPlayer) context.player(), payload));
    }

    public static void handle(ServerPlayer player, MediaUrlPayload payload) {
        var level = player.serverLevel();
        if (!level.hasChunkAt(payload.panel()) || !(level.getBlockEntity(payload.panel()) instanceof DisplayBoardBlockEntity panel)) {
            return;
        }
        var board = panel.controller();
        if (board == null || board.activeMedia() != payload.media() || !board.mayChangeMedia(player, payload.panel())) {
            return;
        }
        boolean accepted = !payload.url().isBlank() && board.setMediaUrl(payload.media(), payload.url());
        player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.board." + (accepted ? "configured" : "rejected")), true);
    }
}
