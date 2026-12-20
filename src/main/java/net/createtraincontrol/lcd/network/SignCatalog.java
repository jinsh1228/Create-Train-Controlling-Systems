package net.createtraincontrol.lcd.network;

import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.function.Consumer;
import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.lcd.block.LcdBlockEntity;
import net.createtraincontrol.lcd.train.StationBoards;
import net.createtraincontrol.train.dispatch.SignRoutes;
import net.createtraincontrol.train.dispatch.SignRoutes.Choice;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Read-only station sign drafts. Saving still requires a validated SetLayoutPayload. */
public final class SignCatalog {
    public static Consumer<Reply> receiver = reply -> {};
    private static final StreamCodec<ByteBuf, String> KEY = ByteBufCodecs.stringUtf8(128);
    private static final StreamCodec<ByteBuf, Choice> CHOICE = StreamCodec.composite(
            KEY, Choice::key, ByteBufCodecs.stringUtf8(160), Choice::label,
            ByteBufCodecs.stringUtf8(2048), Choice::data, Choice::new);

    private SignCatalog() {}

    public record Request(int request, BlockPos pos, String route, String filter, int offset) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(CreateTrainControl.location("sign_catalog_request"));
        public static final StreamCodec<ByteBuf, Request> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Request::request, BlockPos.STREAM_CODEC, Request::pos,
                KEY, Request::route, KEY, Request::filter, ByteBufCodecs.VAR_INT, Request::offset, Request::new);

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    public record Reply(int request, List<Choice> options, boolean more) implements CustomPacketPayload {
        static final Type<Reply> TYPE = new Type<>(CreateTrainControl.location("sign_catalog"));
        public static final StreamCodec<ByteBuf, Reply> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Reply::request, CHOICE.apply(ByteBufCodecs.list(32)), Reply::options,
                ByteBufCodecs.BOOL, Reply::more, Reply::new);

        @Override
        public Type<Reply> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Request.TYPE, Request.CODEC,
                (request, context) -> answer((ServerPlayer) context.player(), request));
        registrar.playToClient(Reply.TYPE, Reply.CODEC, (reply, context) -> receiver.accept(reply));
    }

    private static void answer(ServerPlayer player, Request request) {
        var pos = request.pos();
        var level = player.level();
        if (!player.mayBuild() || player.isSpectator() || !level.hasChunkAt(pos)
                || !player.canInteractWithBlock(pos, 1.0) || !level.mayInteract(player, pos)
                || !(level.getBlockEntity(pos) instanceof LcdBlockEntity) || request.offset() < 0
                || request.offset() > 65536 || !StationBoards.allowCatalog(player)) {
            return;
        }
        var options = SignRoutes.find(player.getServer(), request.route(), request.filter(), request.offset());
        PacketDistributor.sendToPlayer(player, new Reply(request.request(),
                options.subList(0, Math.min(32, options.size())), options.size() > 32));
    }
}
