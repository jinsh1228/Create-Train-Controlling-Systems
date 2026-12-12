package net.createtraincontrol.train.sound;

import java.nio.ByteBuffer;
import java.util.Random;

/** Three-phase carrier-comparison PWM acoustics, generalized from the SiC PR. */
public final class VvvfSynth {
    public static final int SAMPLE_RATE = 44_100;
    private static final int TABLE_SIZE = 4096;
    private static final double CARRIER_FILTER = 1 - Math.exp(-1d / (SAMPLE_RATE * .045));
    private static final double MODULATION_FILTER = 1 - Math.exp(-1d / (SAMPLE_RATE * .055));
    private static final double LOAD_FILTER = 1 - Math.exp(-1d / (SAMPLE_RATE * .090));
    private static final double SPEED_FILTER = 1 - Math.exp(-1d / (SAMPLE_RATE * .085));
    private static final double[] SINE = new double[TABLE_SIZE + 1];

    static {
        for (int i = 0; i <= TABLE_SIZE; i++) {
            SINE[i] = Math.sin(2 * Math.PI * i / TABLE_SIZE);
        }
    }

    public record Control(double speedMps, double load, boolean powered, boolean braking, double supplyRatio) {
        public Control(double speedMps, double load, boolean powered, boolean braking) {
            this(speedMps, load, powered, braking, 1);
        }
        public Control(double speedMps, double load, boolean powered) {
            this(speedMps, load, powered, false, 1);
        }
        public static Control from(double speedMps, DriveSoundState state) {
            return new Control(speedMps, Math.sqrt(state.load() / 32d),
                (state.mode() == DriveSoundState.TRACTION || state.mode() == DriveSoundState.BRAKE) && state.supply() > 0,
                state.mode() == DriveSoundState.BRAKE, state.supply() / 32d);
        }

        public Control {
            speedMps = Double.isFinite(speedMps) ? Math.clamp(Math.abs(speedMps), 0, 150) : 0;
            supplyRatio = Double.isFinite(supplyRatio) ? Math.clamp(supplyRatio, 0, 1) : 0;
            load = Double.isFinite(load) ? Math.clamp(load, 0, 1) : 0;
        }
    }

    public static final Control SILENT = new Control(0, 0, false);

    private final VvvfProfile profile;
    private java.util.List<VvvfProfile.Band> activeBands;
    private final double carrierFilter;
    private double onePulseMix;
    private static final double PULSE_FILTER = 1 - Math.exp(-1d / (SAMPLE_RATE * .003));
    private final Random random;
    private final double motorScale;
    private final double carrierScale;
    private final double sidebandScale;
    private final double outputGain;
    private final Biquad resonance1 = Biquad.bandPass(740, .7);
    private final Biquad resonance2 = Biquad.bandPass(2300, 1.2);
    private final Biquad resonance3 = Biquad.bandPass(4800, 1.5);
    private final Biquad currentLow = Biquad.lowPass(370);
    private final Biquad currentHigh = Biquad.highPass(45);
    private final Biquad acousticLow = Biquad.lowPass(6500);
    private double fundamentalPhase;
    private double carrierPhase;
    private double frequency;
    private double carrierFrequency;
    private double modulationIndex;
    private double controlLoad;
    private double envelope;
    private double regenBias;
    private double jitter;
    private double jitterTarget;
    private int jitterFrames;
    private int band;
    private double hp;
    private double previous;
    private long samples;

    public VvvfSynth(VvvfProfile profile) {
        this(profile, 0);
    }

    public VvvfSynth(VvvfProfile profile, long seed) {
        this.profile = profile;
        activeBands = profile.bands();
        carrierFilter = 1 - Math.exp(-1d / (SAMPLE_RATE * profile.carrierResponseSeconds()));
        random = new Random(seed);
        motorScale = profile.motorGain() / .14;
        carrierScale = profile.carrierGain() / .04;
        sidebandScale = profile.sidebandGain() / .6;
        outputGain = 1.25 * profile.gain() * Math.min(1, 2.25
            / Math.max(1, .23 * motorScale + .65 * carrierScale + 1.37 * sidebandScale));
        fundamentalPhase = random.nextDouble();
        carrierPhase = random.nextDouble();
    }

    public void render(ByteBuffer output, int frames, Control control) {
        if (frames < 0 || frames > output.remaining() / 2) {
            throw new IllegalArgumentException("PCM buffer too small");
        }
        activeBands = profile.bands(control.braking());
        band = Math.min(band, activeBands.size() - 1);
        double targetFrequency = Math.clamp(profile.startHz() + profile.hzPerMps() * control.speedMps()
            + (control.powered() ? (control.braking() ? -1 : 1) * profile.slipHz() * control.load() : 0), 0, 500);
        double targetEnvelope = control.powered() ? control.load() : 0;
        if (samples == 0) {
            controlLoad = targetEnvelope;
        }
        double frequencyStep = profile.slewHzPerSecond() / SAMPLE_RATE;
        double attackStep = 1 / (SAMPLE_RATE * profile.attackSeconds());
        double releaseStep = 1 / (SAMPLE_RATE * profile.releaseSeconds());
        for (int i = 0; i < frames; i++) {
            frequency = followFrequency(frequency, targetFrequency, frequencyStep);
            controlLoad += (targetEnvelope - controlLoad) * LOAD_FILTER;
            double wantedEnvelope = control.powered() ? controlLoad : 0;
            envelope = approach(envelope, wantedEnvelope, wantedEnvelope > envelope ? attackStep : releaseStep);
            regenBias = approach(regenBias, control.braking() ? .07 : 0, .07 / (SAMPLE_RATE * .04));
            fundamentalPhase = wrap(fundamentalPhase + frequency / SAMPLE_RATE);
            if (--jitterFrames <= 0) {
                jitterFrames = Math.max(1, (int)(SAMPLE_RATE * .023));
                jitterTarget = random.nextGaussian();
            }
            jitter += (jitterTarget - jitter) * .0008;
            double t = samples / (double)SAMPLE_RATE;
            double selectedFrequency = profile.selectionFrequency(frequency, control.supplyRatio());
            while (band + 1 < activeBands.size() && selectedFrequency >= activeBands.get(band + 1).fromHz() + profile.hysteresisHz()) {
                band++;
            }
            while (band > 0 && selectedFrequency < activeBands.get(band).fromHz() - profile.hysteresisHz()) {
                band--;
            }
            var active = activeBands.get(band);
            boolean synchronous = active.pulses() > 0;
            double carrierTarget = active.carrier(frequency);
            if (!synchronous) {
                carrierTarget += profile.carrierJitterHz() * (jitter + (23d / 28) * sine(6.31 * t)
                    + (16d / 28) * sine(13.27 * t + .8 / (2 * Math.PI)));
            }
            carrierTarget = Math.clamp(carrierTarget, 20, 9000);
            double modulationTarget = active.modulationAt(frequency, synchronous ? modulation(frequency)
                : Math.clamp(.14 + .0185 * frequency, .14, .91));
            if (samples == 0) {
                carrierFrequency = carrierTarget;
                modulationIndex = modulationTarget;
            }
            // Smooth carrier and modulation independently; a PWM-band switch must not jump in one audio sample.
            carrierFrequency += (carrierTarget - carrierFrequency) * carrierFilter;
            modulationIndex += (modulationTarget - modulationIndex) * MODULATION_FILTER;
            // In synchronous PWM, lock the carrier to an integer multiple of the motor's electrical phase.
            // The bounded phase correction preserves waveform continuity instead of resetting the carrier oscillator.
            double phaseError = synchronous ? active.pulses() * fundamentalPhase - carrierPhase : 0;
            phaseError -= Math.rint(phaseError);
            double phaseCorrectionHz = synchronous ? Math.clamp(5 * phaseError, -2.5, 2.5) : 0;
            carrierPhase = wrap(carrierPhase + (carrierFrequency + phaseCorrectionHz) / SAMPLE_RATE);
            double triangle = 4 * Math.abs(carrierPhase - .5) - 1;
            double phase = fundamentalPhase + regenBias / (2 * Math.PI);
            onePulseMix += ((active.pulses() == 1 ? 1 : 0) - onePulseMix) * PULSE_FILTER;
            double va = leg(sine(phase), triangle);
            double vb = leg(sine(phase - 1d / 3), triangle);
            double vc = leg(sine(phase + 1d / 3), triangle);
            double raw = .68 * (va - vb) + .26 * (vb - vc) + .06 * (vc - va);
            double current = currentHigh.process(currentLow.process(raw));
            double motor = .23 * sine(2 * phase + (.08 / (2 * Math.PI)) * sine(phase))
                + .11 * sine(6 * phase + .12 / (2 * Math.PI)) + .06 * sine(12 * phase);
            double magnetic = sidebandScale * (.75 * resonance1.process(raw) + .40 * resonance2.process(raw)
                + .22 * resonance3.process(raw)) + .65 * carrierScale * current + motorScale * motor;
            double y = acousticLow.process(magnetic) * envelope * outputGain;
            double shaped = y / (1 + Math.abs(y) * .45);
            hp = .9993 * (hp + shaped - previous);
            previous = shaped;
            output.putShort((short)Math.round(Math.clamp(hp, -.9, .9) * 32767));
            samples++;
        }
    }

    private double leg(double reference, double carrier) {
        double square = reference >= 0 ? 1 : 0;
        double switched;
        if (profile.pwmLevels() == 3) {
            double u = modulationIndex * reference > .5 + .5 * carrier ? 1 : 0;
            double l = modulationIndex * reference > -.5 + .5 * carrier ? 1 : 0;
            switched = (u + l) * .5;
        } else {
            switched = modulationIndex * reference >= carrier ? 1 : 0;
        }
        return switched + onePulseMix * (square - switched);
    }

    public long samples() {
        return samples;
    }

    public int band() {
        return band;
    }

    public double frequency() {
        return frequency;
    }

    /** Interpolates 20 Hz train-speed steps without exceeding the motor's configured slew limit. */
    public static double followFrequency(double current, double target, double maximumStep) {
        return current + Math.clamp((target - current) * SPEED_FILTER, -maximumStep, maximumStep);
    }

    public double carrierFrequency() {
        return carrierFrequency;
    }

    public double modulationIndex() {
        return modulationIndex;
    }

    public double syncPhaseError() {
        var active = activeBands.get(band);
        if (active.pulses() == 0) {
            return 0;
        }
        double error = active.pulses() * fundamentalPhase - carrierPhase;
        return error - Math.rint(error);
    }

    private static double modulation(double f) {
        if (f < 44) {
            return .93 + (f - 39) * .022;
        }
        if (f < 52) {
            return 1.04 + (f - 44) * .015;
        }
        if (f < 65) {
            return 1.16 + (f - 52) * (1.30 - 1.16) / 13;
        }
        if (f < 85) {
            return 1.30 + (f - 65) * .005;
        }
        return 1.40;
    }

    private static double approach(double current, double target, double maximum) {
        return current + Math.clamp(target - current, -maximum, maximum);
    }

    private static double wrap(double phase) {
        return phase - Math.floor(phase);
    }

    static double sine(double phase) {
        double index = wrap(phase) * TABLE_SIZE;
        int integer = Math.min(TABLE_SIZE - 1, (int)index);
        return SINE[integer] + (SINE[integer + 1] - SINE[integer]) * (index - integer);
    }

    private static final class Biquad {
        final double b0, b1, b2, a1, a2;
        double z1, z2;

        private Biquad(double b0, double b1, double b2, double a0, double a1, double a2) {
            this.b0 = b0 / a0;
            this.b1 = b1 / a0;
            this.b2 = b2 / a0;
            this.a1 = a1 / a0;
            this.a2 = a2 / a0;
        }

        static Biquad bandPass(double frequency, double q) {
            double w = 2 * Math.PI * frequency / SAMPLE_RATE;
            double alpha = Math.sin(w) / (2 * q);
            return new Biquad(alpha, 0, -alpha, 1 + alpha, -2 * Math.cos(w), 1 - alpha);
        }

        static Biquad lowPass(double frequency) {
            double w = 2 * Math.PI * frequency / SAMPLE_RATE;
            double alpha = Math.sin(w) / Math.sqrt(2);
            double b = (1 - Math.cos(w)) / 2;
            return new Biquad(b, 2 * b, b, 1 + alpha, -2 * Math.cos(w), 1 - alpha);
        }

        static Biquad highPass(double frequency) {
            double w = 2 * Math.PI * frequency / SAMPLE_RATE;
            double alpha = Math.sin(w) / Math.sqrt(2);
            double b = (1 + Math.cos(w)) / 2;
            return new Biquad(b, -2 * b, b, 1 + alpha, -2 * Math.cos(w), 1 - alpha);
        }

        double process(double input) {
            double v = b0 * input + z1;
            z1 = b1 * input - a1 * v + z2;
            z2 = b2 * input - a2 * v;
            return v;
        }
    }
}
