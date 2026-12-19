package net.createtraincontrol.announce.audio;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;

import net.minecraft.client.sounds.JOrbisAudioStream;

/** Client side: turns a stored file into mono 16-bit PCM, which is what a positioned sound needs. */
public final class ClipDecoder {
    private ClipDecoder() {
    }

    /** Mono 16-bit little-endian samples at {@code format}'s rate. */
    public record Pcm(AudioFormat format, byte[] bytes) {
        public double seconds() {
            return bytes.length / 2.0 / format.getSampleRate();
        }
    }

    public static Pcm decode(Path file) throws IOException {
        byte[] data = Files.readAllBytes(file);
        return decode(data);
    }

    public static Pcm decode(byte[] data) throws IOException {
        String format = AudioStore.format(data);
        if (format == null) {
            throw new IOException("Not a WAV or Ogg file");
        }
        return format.equals("wav") ? wav(data) : ogg(data);
    }

    private static Pcm wav(byte[] data) throws IOException {
        try (AudioInputStream source = AudioSystem.getAudioInputStream(new ByteArrayInputStream(data))) {
            AudioFormat in = source.getFormat();
            AudioFormat target = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, in.getSampleRate(), 16,
                    in.getChannels(), in.getChannels() * 2, in.getSampleRate(), false);
            try (AudioInputStream pcm = in.matches(target) ? source : AudioSystem.getAudioInputStream(target, source)) {
                return mono(pcm.readAllBytes(), in.getSampleRate(), in.getChannels());
            }
        } catch (UnsupportedAudioFileException | IllegalArgumentException e) {
            throw new IOException("Unsupported WAV: " + e.getMessage(), e);
        }
    }

    private static Pcm ogg(byte[] data) throws IOException {
        InputStream in = new ByteArrayInputStream(data);
        try (JOrbisAudioStream decoder = new JOrbisAudioStream(in)) {
            AudioFormat format = decoder.getFormat();
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            while (true) {
                ByteBuffer chunk = decoder.read(16 * 1024);
                if (!chunk.hasRemaining()) {
                    break;
                }
                byte[] part = new byte[chunk.remaining()];
                chunk.get(part);
                all.writeBytes(part);
            }
            return mono(all.toByteArray(), format.getSampleRate(), format.getChannels());
        } catch (RuntimeException e) {
            throw new IOException("Corrupt Ogg file", e);
        }
    }

    /** Averages the channels of 16-bit little-endian {@code samples}. */
    static Pcm mono(byte[] samples, float rate, int channels) {
        AudioFormat format = new AudioFormat(rate, 16, 1, true, false);
        if (channels == 1) {
            return new Pcm(format, samples);
        }
        int frames = samples.length / (2 * channels);
        byte[] out = new byte[frames * 2];
        for (int f = 0; f < frames; f++) {
            int sum = 0;
            for (int c = 0; c < channels; c++) {
                int at = (f * channels + c) * 2;
                sum += (short) ((samples[at] & 0xff) | (samples[at + 1] << 8));
            }
            short average = (short) (sum / channels);
            out[f * 2] = (byte) average;
            out[f * 2 + 1] = (byte) (average >> 8);
        }
        return new Pcm(format, out);
    }

    /** {@code pcm} at {@code rate}, by linear interpolation. */
    public static Pcm resample(Pcm pcm, float rate) {
        float from = pcm.format().getSampleRate();
        if (Math.abs(from - rate) < 0.5f || pcm.bytes().length < 4) {
            return pcm;
        }
        int in = pcm.bytes().length / 2;
        int out = (int) Math.max(1, Math.round(in * (double) rate / from));
        byte[] bytes = new byte[out * 2];
        for (int i = 0; i < out; i++) {
            double at = i * (double) from / rate;
            int a = Math.min(in - 1, (int) at);
            int b = Math.min(in - 1, a + 1);
            double t = at - a;
            short sa = (short) ((pcm.bytes()[a * 2] & 0xff) | (pcm.bytes()[a * 2 + 1] << 8));
            short sb = (short) ((pcm.bytes()[b * 2] & 0xff) | (pcm.bytes()[b * 2 + 1] << 8));
            short mixed = (short) Math.round(sa + (sb - sa) * t);
            bytes[i * 2] = (byte) mixed;
            bytes[i * 2 + 1] = (byte) (mixed >> 8);
        }
        return new Pcm(new AudioFormat(rate, 16, 1, true, false), bytes);
    }

    /** {@code millis} of silence at {@code rate}. */
    public static Pcm silence(int millis, float rate) {
        return new Pcm(new AudioFormat(rate, 16, 1, true, false), new byte[(int) (rate * millis / 1000) * 2]);
    }

    /** A clip cut to start part way, and where its loop now starts (-1: none). */
    public record Cut(Pcm pcm, int loopFrom) { }

    /**
     * {@code pcm} (looping from byte {@code loopFrom}, -1: not) started {@code millis} in: what is left of it, a loop
     * rotated so it still repeats seamlessly; null once a clip without a loop would already have ended.
     */
    public static Cut from(Pcm pcm, int loopFrom, long millis) {
        int frame = Math.max(1, pcm.format().getFrameSize());
        long start = (long) (pcm.format().getFrameRate() * Math.max(0, millis) / 1000) * frame;
        int length = pcm.bytes().length;
        if (start <= 0) {
            return new Cut(pcm, loopFrom);
        }
        if (start < length && (loopFrom < 0 || start < loopFrom)) {
            return new Cut(new Pcm(pcm.format(), java.util.Arrays.copyOfRange(pcm.bytes(), (int) start, length)),
                loopFrom < 0 ? -1 : loopFrom - (int) start);
        }
        if (loopFrom < 0 || loopFrom >= length) {
            return null;
        }
        int at = loopFrom + (int) ((start - loopFrom) % (length - loopFrom) / frame * frame);
        byte[] out = new byte[length - loopFrom];
        System.arraycopy(pcm.bytes(), at, out, 0, length - at);
        System.arraycopy(pcm.bytes(), loopFrom, out, length - at, at - loopFrom);
        return new Cut(new Pcm(pcm.format(), out), 0);
    }

    /** Where part {@code index} starts in {@link #join}{@code (parts)}, in bytes. */
    public static int offset(java.util.List<Pcm> parts, int index) {
        float rate = 8000;
        for (Pcm part : parts) {
            rate = Math.max(rate, part.format().getSampleRate());
        }
        int bytes = 0;
        for (int i = 0; i < index && i < parts.size(); i++) {
            bytes += resample(parts.get(i), rate).bytes().length;
        }
        return bytes;
    }

    /** The parts one after the other as one gapless clip, at the highest of their rates (at least 8 kHz). */
    public static Pcm join(java.util.List<Pcm> parts) {
        float rate = 8000;
        for (Pcm part : parts) {
            rate = Math.max(rate, part.format().getSampleRate());
        }
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (Pcm part : parts) {
            all.writeBytes(resample(part, rate).bytes());
        }
        return new Pcm(new AudioFormat(rate, 16, 1, true, false), all.toByteArray());
    }
}
