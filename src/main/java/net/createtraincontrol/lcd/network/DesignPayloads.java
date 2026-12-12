package net.createtraincontrol.lcd.network;

import net.createtraincontrol.CreateTrainControl;

import net.createfrontier.CreateFrontier;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.createfrontier.screen.DisplayContent;
import net.createtraincontrol.lcd.design.DesignLibrary;
import net.createfrontier.screen.ScreenDocument;
import net.createtraincontrol.lcd.design.ServerDesigns;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

public final class DesignPayloads {
    private static final StreamCodec<ByteBuf, String> ID = ByteBufCodecs.stringUtf8(DisplayContent.MAX_ID);
    private static final StreamCodec<ByteBuf, String> HASH = ByteBufCodecs.stringUtf8(64);
    private static final StreamCodec<ByteBuf, byte[]> BYTES = ByteBufCodecs.byteArray(ScreenDocument.CHUNK_BYTES);
    public static Consumer<Catalog> catalogReceiver = payload -> {};
    public static Consumer<Ack> ackReceiver = payload -> {};
    public static Consumer<Data> dataReceiver = payload -> {};

    private DesignPayloads() {}

    public record Info(String id, UUID owner, String ownerName, String source, String hash, int size) {
        public static Info from(DesignLibrary.Design design) {
            return new Info(design.id(), design.owner(), design.ownerName(), design.source(), design.document().hash(), design.document().size());
        }
    }

    public record Begin(int request, String target, String source, String expected, int size, String hash) implements CustomPacketPayload {
        public static final Type<Begin> TYPE = new Type<>(CreateTrainControl.location("design_begin"));
        public static final StreamCodec<ByteBuf, Begin> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Begin::request, ID, Begin::target, ID, Begin::source,
                HASH, Begin::expected, ByteBufCodecs.VAR_INT, Begin::size, HASH, Begin::hash, Begin::new);
        @Override public Type<Begin> type() { return TYPE; }
    }

    public record Chunk(int request, int offset, byte[] bytes) implements CustomPacketPayload {
        public static final Type<Chunk> TYPE = new Type<>(CreateTrainControl.location("design_chunk"));
        public static final StreamCodec<ByteBuf, Chunk> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Chunk::request, ByteBufCodecs.VAR_INT, Chunk::offset, BYTES, Chunk::bytes, Chunk::new);
        @Override public Type<Chunk> type() { return TYPE; }
    }

    public record Ack(int request, int offset, String id, String error) implements CustomPacketPayload {
        public static final Type<Ack> TYPE = new Type<>(CreateTrainControl.location("design_ack"));
        public static final StreamCodec<ByteBuf, Ack> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Ack::request, ByteBufCodecs.VAR_INT, Ack::offset, ID, Ack::id, ID, Ack::error, Ack::new);
        @Override public Type<Ack> type() { return TYPE; }
    }

    public record Fetch(int request, String id, String hash, int offset) implements CustomPacketPayload {
        public static final Type<Fetch> TYPE = new Type<>(CreateTrainControl.location("design_fetch"));
        public static final StreamCodec<ByteBuf, Fetch> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Fetch::request, ID, Fetch::id, HASH, Fetch::hash, ByteBufCodecs.VAR_INT, Fetch::offset, Fetch::new);
        @Override public Type<Fetch> type() { return TYPE; }
    }

    public record Data(int request, String id, String hash, int size, int offset, byte[] bytes) implements CustomPacketPayload {
        public static final Type<Data> TYPE = new Type<>(CreateTrainControl.location("design_data"));
        public static final StreamCodec<ByteBuf, Data> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Data::request, ID, Data::id, HASH, Data::hash, ByteBufCodecs.VAR_INT, Data::size,
                ByteBufCodecs.VAR_INT, Data::offset, BYTES, Data::bytes, Data::new);
        @Override public Type<Data> type() { return TYPE; }
    }

    public record Delete(int request, String id, String expected) implements CustomPacketPayload {
        public static final Type<Delete> TYPE = new Type<>(CreateTrainControl.location("design_delete"));
        public static final StreamCodec<ByteBuf, Delete> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Delete::request, ID, Delete::id, HASH, Delete::expected, Delete::new);
        @Override public Type<Delete> type() { return TYPE; }
    }

    public record Catalog(List<Info> designs) implements CustomPacketPayload {
        public static final Type<Catalog> TYPE = new Type<>(CreateTrainControl.location("design_catalog"));
        public static final StreamCodec<ByteBuf, Catalog> CODEC = StreamCodec.of((buffer, catalog) -> {
            ByteBufCodecs.VAR_INT.encode(buffer, catalog.designs.size());
            for (Info info : catalog.designs) {
                ID.encode(buffer, info.id());
                UUIDUtil.STREAM_CODEC.encode(buffer, info.owner());
                ByteBufCodecs.stringUtf8(64).encode(buffer, info.ownerName());
                ID.encode(buffer, info.source());
                HASH.encode(buffer, info.hash());
                ByteBufCodecs.VAR_INT.encode(buffer, info.size());
            }
        }, buffer -> {
            int size = ByteBufCodecs.VAR_INT.decode(buffer);
            if (size < 0 || size > DesignLibrary.MAX_DESIGNS) throw new DecoderException("Invalid CFS LCD catalog size");
            var designs = new ArrayList<Info>();
            for (int i = 0; i < size; i++) designs.add(new Info(ID.decode(buffer), UUIDUtil.STREAM_CODEC.decode(buffer),
                    ByteBufCodecs.stringUtf8(64).decode(buffer), ID.decode(buffer), HASH.decode(buffer), ByteBufCodecs.VAR_INT.decode(buffer)));
            return new Catalog(List.copyOf(designs));
        });
        @Override public Type<Catalog> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Begin.TYPE, Begin.CODEC, (payload, context) -> ServerDesigns.begin((ServerPlayer) context.player(), payload));
        registrar.playToServer(Chunk.TYPE, Chunk.CODEC, (payload, context) -> ServerDesigns.chunk((ServerPlayer) context.player(), payload));
        registrar.playToServer(Delete.TYPE, Delete.CODEC, (payload, context) -> ServerDesigns.delete((ServerPlayer) context.player(), payload));
        registrar.playToServer(Fetch.TYPE, Fetch.CODEC, (payload, context) -> ServerDesigns.fetch((ServerPlayer) context.player(), payload));
        registrar.playToClient(Ack.TYPE, Ack.CODEC, (payload, context) -> ackReceiver.accept(payload));
        registrar.playToClient(Data.TYPE, Data.CODEC, (payload, context) -> dataReceiver.accept(payload));
        registrar.playToClient(Catalog.TYPE, Catalog.CODEC, (payload, context) -> catalogReceiver.accept(payload));
    }
}
