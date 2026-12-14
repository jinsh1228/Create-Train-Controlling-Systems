package net.createtraincontrol.announce;

import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Mth;

/**
 * One piece of a broadcast, played in order with the others without a gap.
 * {@code FILE} plays an audio file ({@code audio}); {@code WORD} says the value of a variable ({@code text} holds
 * its {@link Var} key) from the recorded dictionary, or by text to speech if the dictionary lacks it; {@code TEXT}
 * has text to speech read {@code text}, with {@code {platform}}, {@code {category}}, {@code {destination}},
 * {@code {line}} and {@code {station}} replaced; {@code PAUSE} is {@code value} milliseconds of silence.
 * A part that cannot be played (no file, no value, no speech) is left out.
 */
public record Part(Type type, String text, String audio, int value) {
    public static final int MAX_TEXT = 200;
    public static final int MAX_PAUSE = 5000;

    public enum Type {
        FILE, WORD, TEXT, PAUSE;

        public static Type byId(int id) {
            return values()[Mth.clamp(id, 0, values().length - 1)];
        }
    }

    public static Part file(String audio) {
        return new Part(Type.FILE, "", audio, 0);
    }

    public static Part word(Var var) {
        return new Part(Type.WORD, var.key, "", 0);
    }

    public static Part text(String text) {
        return new Part(Type.TEXT, text, "", 0);
    }

    public static Part pause(int millis) {
        return new Part(Type.PAUSE, "", "", millis);
    }

    public Part clean() {
        String cleanText = text == null ? "" : text.replaceAll("\\p{Cntrl}", " ").strip();
        if (cleanText.length() > MAX_TEXT) {
            cleanText = cleanText.substring(0, MAX_TEXT);
        }
        Type kind = type == null ? Type.FILE : type;
        return new Part(kind, kind == Type.WORD ? Var.byKey(cleanText).key : cleanText,
            audio != null && audio.matches("[0-9a-f]{64}") ? audio : "", Mth.clamp(value, 0, MAX_PAUSE));
    }

    public Var var() {
        return Var.byKey(text);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Type", type.name().toLowerCase(java.util.Locale.ROOT));
        tag.putString("Text", text);
        tag.putString("Audio", audio);
        tag.putInt("Value", value);
        return tag;
    }

    public static Part load(CompoundTag tag) {
        Type kind = Type.FILE;
        for (Type candidate : Type.values()) {
            if (candidate.name().equalsIgnoreCase(tag.getString("Type"))) {
                kind = candidate;
            }
        }
        return new Part(kind, tag.getString("Text"), tag.getString("Audio"), tag.getInt("Value")).clean();
    }

    public static final StreamCodec<ByteBuf, Part> CODEC = new StreamCodec<>() {
        @Override
        public Part decode(ByteBuf in) {
            FriendlyByteBuf buf = new FriendlyByteBuf(in);
            return new Part(Type.byId(buf.readVarInt()), buf.readUtf(MAX_TEXT * 4), buf.readUtf(64), buf.readVarInt()).clean();
        }

        @Override
        public void encode(ByteBuf out, Part part) {
            FriendlyByteBuf buf = new FriendlyByteBuf(out);
            buf.writeVarInt(part.type().ordinal());
            buf.writeUtf(part.text(), MAX_TEXT * 4);
            buf.writeUtf(part.audio(), 64);
            buf.writeVarInt(part.value());
        }
    };
}
