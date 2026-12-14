package net.createtraincontrol.announce.audio;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * An audio file a player put into the world: {@code id} is the SHA-256 of its bytes (so the same file is stored once),
 * {@code name} what it was uploaded as, {@code seconds} its length (0 if unknown), {@code bytes} its size.
 */
public record AudioClip(String id, String name, float seconds, int bytes) {
    public static final StreamCodec<ByteBuf, AudioClip> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(64), AudioClip::id,
            ByteBufCodecs.stringUtf8(128), AudioClip::name,
            ByteBufCodecs.FLOAT, AudioClip::seconds,
            ByteBufCodecs.VAR_INT, AudioClip::bytes,
            AudioClip::new);
}
