package net.createtraincontrol.announce.audio;

import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import javax.sound.sampled.AudioFormat;

import net.createtraincontrol.CreateTrainControl;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** A decoded clip as a sound: it follows {@code position}, at {@code gain} (faded to it), until it ends or {@code alive} turns false. */
final class ClipSound extends AbstractTickableSoundInstance {
    /** Ticks to fade between silence and the full volume: short, so a melody isn't cut into. */
    private static final int FADE_TICKS = 4;
    private final ClipDecoder.Pcm pcm;
    @Nullable
    private final Supplier<Vec3> position;
    private final DoubleSupplier gain;
    private final BooleanSupplier alive;
    private int loopFrom = -1;

    ClipSound(ClipDecoder.Pcm pcm, SoundSource source, @Nullable Supplier<Vec3> position, DoubleSupplier gain,
              BooleanSupplier alive) {
        super(net.createtraincontrol.registry.CTTrains.ANNOUNCE_STREAM.get(), source, SoundInstance.createUnseededRandom());
        this.pcm = pcm;
        this.position = position;
        this.gain = gain;
        this.alive = alive;
        attenuation = Attenuation.NONE;
        relative = position == null;
        volume = 0;
        follow();
    }

    /** From byte {@code from} of the clip on, it repeats until stopped (-1: plays once). Set before it starts. */
    void loopFrom(int from) {
        loopFrom = from;
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        if (!alive.getAsBoolean()) {
            stop();
            return;
        }
        double step = 1.0 / FADE_TICKS;
        volume = (float) Mth.clamp(gain.getAsDouble(), volume - step, volume + step);
        follow();
    }

    private void follow() {
        if (position != null) {
            Vec3 at = position.get();
            x = at.x;
            y = at.y;
            z = at.z;
        }
    }

    @Override
    public CompletableFuture<AudioStream> getStream(SoundBufferLibrary soundBuffers, Sound sound, boolean looping) {
        return CompletableFuture.completedFuture(new Stream(pcm, loopFrom));
    }

    /** The decoded samples, handed to the engine in pieces; from {@code loopFrom} on they repeat, for at most 15 minutes. */
    static final class Stream implements AudioStream {
        private static final int MAX_LOOP_SECONDS = 15 * 60;
        private final ClipDecoder.Pcm pcm;
        private final int loopFrom;
        private long left;
        private int at;

        Stream(ClipDecoder.Pcm pcm, int loopFrom) {
            this.pcm = pcm;
            int length = pcm.bytes().length;
            // whole 16-bit samples, and a loop that has something in it
            this.loopFrom = loopFrom >= 0 && loopFrom < length ? loopFrom & ~1 : -1;
            left = (long) (pcm.format().getSampleRate() * 2) * MAX_LOOP_SECONDS;
        }

        @Override
        public AudioFormat getFormat() {
            return pcm.format();
        }

        @Override
        public ByteBuffer read(int size) {
            byte[] bytes = pcm.bytes();
            ByteBuffer out = ByteBuffer.allocateDirect(Math.max(size, 0));
            while (out.hasRemaining()) {
                if (at >= bytes.length) {
                    if (loopFrom < 0 || left <= 0) {
                        break;
                    }
                    left -= bytes.length - loopFrom;
                    at = loopFrom;
                }
                int n = Math.min(out.remaining(), bytes.length - at);
                out.put(bytes, at, n);
                at += n;
            }
            out.flip();
            return out;
        }

        @Override
        public void close() {
        }
    }
}
