package net.createtraincontrol.lcd.network;

import net.createtraincontrol.CreateTrainControl;

import net.createfrontier.CreateFrontier;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.function.Consumer;

public record TrainDataPayload(int entityId, String json) implements CustomPacketPayload {
    public static final int MAX_LENGTH = 16_384;
    public static final Type<TrainDataPayload> TYPE = new Type<>(CreateTrainControl.location("train_data"));
    public static final StreamCodec<ByteBuf, TrainDataPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, TrainDataPayload::entityId,
            ByteBufCodecs.stringUtf8(MAX_LENGTH), TrainDataPayload::json, TrainDataPayload::new);
    public static Consumer<TrainDataPayload> receiver = payload -> {};

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, CODEC, (payload, context) -> receiver.accept(payload));
    }

    @Override
    public Type<TrainDataPayload> type() {
        return TYPE;
    }
}
