package net.createtraincontrol.lcd.network;

import net.createtraincontrol.CreateTrainControl;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.createfrontier.CreateFrontier;
import net.createtraincontrol.lcd.train.StationBoards;
import net.createtraincontrol.lcd.train.StationNames;
import net.createtraincontrol.lcd.train.StationTarget;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class StationPayloads {
    public static final int MAX_OPTIONS = 64;
    public static final int MAX_JSON = 32_768;
    private static final StreamCodec<ByteBuf, String> KEY = ByteBufCodecs.stringUtf8(StationTarget.MAX_KEY);
    private static final StreamCodec<ByteBuf, String> LABEL = ByteBufCodecs.stringUtf8(StationTarget.MAX_NAME + 1);
    public static Consumer<Catalog> catalogReceiver = payload -> {};
    private static final StreamCodec<ByteBuf, String> SPELLING = ByteBufCodecs.stringUtf8(StationNames.MAX_LENGTH);
    public static Consumer<Board> boardReceiver = payload -> {};
    public static Consumer<Names> namesReceiver = payload -> {};

    private StationPayloads() {}

    public record Option(String key, String label) {}

    public record CatalogRequest(int request, String filter, boolean byTag) implements CustomPacketPayload {
        public static final Type<CatalogRequest> TYPE = new Type<>(CreateTrainControl.location("station_catalog_request"));
        public static final StreamCodec<ByteBuf, CatalogRequest> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, CatalogRequest::request, ByteBufCodecs.stringUtf8(StationTarget.MAX_NAME),
                CatalogRequest::filter, ByteBufCodecs.BOOL, CatalogRequest::byTag, CatalogRequest::new);
        @Override public Type<CatalogRequest> type() { return TYPE; }
    }

    public record Catalog(int request, List<Option> options, boolean more) implements CustomPacketPayload {
        public static final Type<Catalog> TYPE = new Type<>(CreateTrainControl.location("station_catalog"));
        public static final StreamCodec<ByteBuf, Catalog> CODEC = StreamCodec.of((buffer, catalog) -> {
            ByteBufCodecs.VAR_INT.encode(buffer, catalog.request);
            ByteBufCodecs.VAR_INT.encode(buffer, catalog.options.size());
            for (var option : catalog.options) {
                KEY.encode(buffer, option.key());
                LABEL.encode(buffer, option.label());
            }
            buffer.writeBoolean(catalog.more);
        }, buffer -> {
            int request = ByteBufCodecs.VAR_INT.decode(buffer);
            int count = ByteBufCodecs.VAR_INT.decode(buffer);
            if (count < 0 || count > MAX_OPTIONS) throw new DecoderException("Invalid station catalog size");
            var options = new ArrayList<Option>(count);
            for (int i = 0; i < count; i++) options.add(new Option(KEY.decode(buffer), LABEL.decode(buffer)));
            return new Catalog(request, options, buffer.readBoolean());
        });

        public Catalog {
            if (options.size() > MAX_OPTIONS) throw new IllegalArgumentException("Too many station options");
            options = List.copyOf(options);
        }

        @Override public Type<Catalog> type() { return TYPE; }
    }

    public record BoardRequest(String key) implements CustomPacketPayload {
        public static final Type<BoardRequest> TYPE = new Type<>(CreateTrainControl.location("station_board_request"));
        public static final StreamCodec<ByteBuf, BoardRequest> CODEC = KEY.map(BoardRequest::new, BoardRequest::key);
        @Override public Type<BoardRequest> type() { return TYPE; }
    }

    public record Board(String key, String json) implements CustomPacketPayload {
        public static final Type<Board> TYPE = new Type<>(CreateTrainControl.location("station_board"));
        public static final StreamCodec<ByteBuf, Board> CODEC = StreamCodec.composite(
                KEY, Board::key, ByteBufCodecs.stringUtf8(MAX_JSON), Board::json, Board::new);
        @Override public Type<Board> type() { return TYPE; }
    }

    /** Asks for the spellings of the station at a station block, for Create's station screen. */
    public record NamesRequest(BlockPos pos) implements CustomPacketPayload {
        public static final Type<NamesRequest> TYPE = new Type<>(CreateTrainControl.location("station_names_request"));
        public static final StreamCodec<ByteBuf, NamesRequest> CODEC = BlockPos.STREAM_CODEC.map(NamesRequest::new, NamesRequest::pos);
        @Override public Type<NamesRequest> type() { return TYPE; }
    }

    public record Names(BlockPos pos, String kanji, String kana, String en) implements CustomPacketPayload {
        public static final Type<Names> TYPE = new Type<>(CreateTrainControl.location("station_names"));
        public static final StreamCodec<ByteBuf, Names> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Names::pos, SPELLING, Names::kanji, SPELLING, Names::kana, SPELLING, Names::en, Names::new);
        @Override public Type<Names> type() { return TYPE; }
    }

    /** {@code edited} is false when the player closed the station screen without typing in the spellings. */
    public record SetNames(BlockPos pos, String kanji, String kana, String en, boolean edited) implements CustomPacketPayload {
        public static final Type<SetNames> TYPE = new Type<>(CreateTrainControl.location("station_names_set"));
        public static final StreamCodec<ByteBuf, SetNames> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, SetNames::pos, SPELLING, SetNames::kanji, SPELLING, SetNames::kana, SPELLING, SetNames::en,
                ByteBufCodecs.BOOL, SetNames::edited, SetNames::new);
        @Override public Type<SetNames> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        SignCatalog.register(event);
        var registrar = event.registrar("1");
        event.registrar("2").playToServer(CatalogRequest.TYPE, CatalogRequest.CODEC,
                (payload, context) -> StationBoards.catalog((ServerPlayer) context.player(), payload));
        registrar.playToServer(BoardRequest.TYPE, BoardRequest.CODEC,
                (payload, context) -> StationBoards.request((ServerPlayer) context.player(), payload));
        registrar.playToServer(NamesRequest.TYPE, NamesRequest.CODEC,
                (payload, context) -> StationNames.request((ServerPlayer) context.player(), payload));
        registrar.playToServer(SetNames.TYPE, SetNames.CODEC,
                (payload, context) -> StationNames.save((ServerPlayer) context.player(), payload));
        registrar.playToClient(Names.TYPE, Names.CODEC, (payload, context) -> namesReceiver.accept(payload));
        registrar.playToClient(Catalog.TYPE, Catalog.CODEC, (payload, context) -> catalogReceiver.accept(payload));
        registrar.playToClient(Board.TYPE, Board.CODEC, (payload, context) -> boardReceiver.accept(payload));
    }
}
