package net.createtraincontrol.train.sound;

import java.nio.ByteBuffer;

/** A separate rotation/gear layer; it never resets or changes the inverter's phase. */
public final class TractionMotorSynth {
    private static final double FILTER = 1 - Math.exp(-1d / (VvvfSynth.SAMPLE_RATE * .10));
    private double speed;
    private double amplitude;
    private double shaft;
    private double mesh;

    public void mix(ByteBuffer pcm, int frames, VvvfSynth.Control control, double volume) {
        if (frames < 0 || frames > pcm.position() / 2) {
            throw new IllegalArgumentException("Motor mix requires rendered mono PCM");
        }
        volume = Double.isFinite(volume) ? Math.clamp(volume, 0, 1) : 0;
        double target = control.speedMps() > .05 ? Math.min(1, control.speedMps() / 2)
            * (control.powered() ? .45 + .55 * control.load() : .18) * volume : 0;
        int start = pcm.position() - frames * 2;
        for (int i = 0; i < frames; i++) {
            speed += (control.speedMps() - speed) * FILTER;
            amplitude += (target - amplitude) * FILTER;
            // 0.86 m wheel, 3.9:1 gear, 23-tooth pinion: representative game tuning.
            double shaftHz = speed * 3.9 / (Math.PI * .86);
            shaft = wrap(shaft + shaftHz / VvvfSynth.SAMPLE_RATE);
            mesh = wrap(mesh + shaftHz * 23 / VvvfSynth.SAMPLE_RATE);
            double tone = .16 * VvvfSynth.sine(4 * shaft) + .08 * VvvfSynth.sine(8 * shaft)
                + .28 * VvvfSynth.sine(mesh) * (1 + .12 * VvvfSynth.sine(shaft)) + .06 * VvvfSynth.sine(2 * mesh);
            int offset = start + i * 2;
            double mixed = pcm.getShort(offset) / 32767d + tone * amplitude;
            pcm.putShort(offset, (short)Math.round(Math.clamp(mixed, -.95, .95) * 32767));
        }
    }

    private static double wrap(double phase) {
        return phase - Math.floor(phase);
    }
}
