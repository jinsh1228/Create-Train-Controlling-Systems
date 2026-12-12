package net.createtraincontrol.lcd.network;

import net.createtraincontrol.CreateTrainControl;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.createfrontier.CreateFrontier;

import java.util.Optional;
import java.util.function.Consumer;

public record SetLayoutResultPayload(BlockPos pos, int requestId, Optional<Component> failure) implements CustomPacketPayload {
    public static final Type<SetLayoutResultPayload> TYPE = new Type<>(CreateTrainControl.location("set_layout_result"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SetLayoutResultPayload> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SetLayoutResultPayload::pos,
            ByteBufCodecs.VAR_INT, SetLayoutResultPayload::requestId,
            ComponentSerialization.OPTIONAL_STREAM_CODEC, SetLayoutResultPayload::failure, SetLayoutResultPayload::new);
    public static Consumer<SetLayoutResultPayload> receiver = payload -> {};

    @Override
    public Type<SetLayoutResultPayload> type() {
        return TYPE;
    }
}
