package net.createtraincontrol.announce.audio;

import java.util.List;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;

/** Where a clip sounds from, as a client plays it. */
public sealed interface Anchor {
    StreamCodec<ByteBuf, Vec3> VEC3 = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Vec3::x, ByteBufCodecs.DOUBLE, Vec3::y, ByteBufCodecs.DOUBLE, Vec3::z, Vec3::new);

    /** A point in the world; louder the nearer, silent beyond the clip's range. */
    record Fixed(Vec3 at) implements Anchor {
    }

    /** All around the listener, at the clip's volume. */
    record Listener() implements Anchor {
    }

    /**
     * Inside moving carriages (contraption entities, by id): heard only by a listener aboard one of them, from
     * the nearest of that carriage's {@code mouths} (in the carriage's own coordinates). It stops once the listener
     * has been off all of them for a couple of seconds, and is silent while the carriage they are on has no mouth.
     */
    record Carriages(List<Carriage> carriages) implements Anchor {
    }

    record Carriage(int entityId, List<Vec3> mouths) {
        static final StreamCodec<ByteBuf, Carriage> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Carriage::entityId,
                VEC3.apply(ByteBufCodecs.list()), Carriage::mouths,
                Carriage::new);
    }

    StreamCodec<ByteBuf, Anchor> CODEC = new StreamCodec<>() {
        @Override
        public Anchor decode(ByteBuf buf) {
            return switch (buf.readByte()) {
                case 0 -> new Fixed(VEC3.decode(buf));
                case 1 -> new Listener();
                default -> new Carriages(Carriage.CODEC.apply(ByteBufCodecs.list()).decode(buf));
            };
        }

        @Override
        public void encode(ByteBuf buf, Anchor anchor) {
            switch (anchor) {
                case Fixed fixed -> {
                    buf.writeByte(0);
                    VEC3.encode(buf, fixed.at());
                }
                case Listener listener -> buf.writeByte(1);
                case Carriages carriages -> {
                    buf.writeByte(2);
                    Carriage.CODEC.apply(ByteBufCodecs.list()).encode(buf, carriages.carriages());
                }
            }
        }
    };
}
