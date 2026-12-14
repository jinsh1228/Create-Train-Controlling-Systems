package net.createtraincontrol.announce;

import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/** A recorded word of the dictionary: the file that says {@code value} (a category, a destination, a platform...) for {@code var}. */
public record Word(Var var, String value, String audio) {
    public static final int MAX_WORDS = 512;
    public static final int MAX_VALUE = 64;

    public Word clean() {
        String cleanValue = value == null ? "" : value.replaceAll("\\p{Cntrl}", "").strip();
        if (cleanValue.length() > MAX_VALUE) {
            cleanValue = cleanValue.substring(0, MAX_VALUE);
        }
        return new Word(var == null ? Var.PLATFORM : var, cleanValue, audio != null && audio.matches("[0-9a-f]{64}") ? audio : "");
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Var", var.key);
        tag.putString("Value", value);
        tag.putString("Audio", audio);
        return tag;
    }

    public static Word load(CompoundTag tag) {
        return new Word(Var.byKey(tag.getString("Var")), tag.getString("Value"), tag.getString("Audio")).clean();
    }

    public static final StreamCodec<ByteBuf, Word> CODEC = new StreamCodec<>() {
        @Override
        public Word decode(ByteBuf in) {
            FriendlyByteBuf buf = new FriendlyByteBuf(in);
            return new Word(Var.byId(buf.readVarInt()), buf.readUtf(MAX_VALUE * 4), buf.readUtf(64)).clean();
        }

        @Override
        public void encode(ByteBuf out, Word word) {
            FriendlyByteBuf buf = new FriendlyByteBuf(out);
            buf.writeVarInt(word.var().ordinal());
            buf.writeUtf(word.value(), MAX_VALUE * 4);
            buf.writeUtf(word.audio(), 64);
        }
    };
}
