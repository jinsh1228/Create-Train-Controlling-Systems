package net.createtraincontrol.client.sound;

import java.nio.ByteBuffer;
import net.createtraincontrol.train.sound.VvvfSynth;

/**
 * Runtime interpretation of the user-approved E235 SC104 + MT79 V7 preview.
 * Synthesizes original oscillator/noise PCM, never samples or loops the reference recording.
 * The source preview's timestamp envelopes are expressed in live train speed and drive state.
 * It only changes acoustics, not traction, electrical energy or regenerative braking.
 */
public final class SicV7Audio {
    private static final int SAMPLE_RATE = VvvfSynth.SAMPLE_RATE;
    private static final double TWO_PI = 2 * Math.PI;
    private static final double SPEED_ALPHA = smoothAlpha(.085);
    private static final double LOAD_ALPHA = smoothAlpha(.090);
    private static final double MODE_ALPHA = smoothAlpha(.120);
    private static final double GAIN_ALPHA = smoothAlpha(.090);
    private static final double LOW_ALPHA = 1 - Math.exp(-TWO_PI * 6400 / SAMPLE_RATE);
    private static final double HIGH_ALPHA = Math.exp(-TWO_PI * 18 / SAMPLE_RATE);
    private static final int SINE_SIZE = 4096;
    private static final double[] SINE = new double[SINE_SIZE + 1];
    private static final double[] UPPER_ORDERS = {11, 12, 13, 14, 15, 16};
    private static final double[] UPPER_LEVELS = {.060, .075, .130, .160, .110, .085};
    private static final double[] UPPER_OFFSETS = {.3, .1, .8, .2, 1.0, .5};

    static {
        for (int i = 0; i <= SINE_SIZE; i++) {
            SINE[i] = Math.sin(i * TWO_PI / SINE_SIZE);
        }
    }

    private final BandPass whistle = new BandPass(2380, 5.8);
    private final BandPass upperWhistle = new BandPass(4740, 8);
    private final BandPass machineHum = new BandPass(630, .65);
    private long noiseState;
    private long humState;
    private long samples;
    // Phase is kept over 100 fundamental revolutions so fractional orders
    // (2.43, 3.5, 8.5, 9.5 and .7) never jump at a 1-cycle wrap.
    private double mainCycles;
    private double chirpCycles;
    private double slowCycles;
    private double speed;
    private double power;
    private double braking;
    private double gain;
    private double low;
    private double high;
    private double previous;
    private double mainHz;

    public SicV7Audio(long seed) {
        noiseState = seed == 0 ? 0x6C8E9CF570932BD5L : seed;
        humState = noiseState ^ 0x9E3779B97F4A7C15L;
    }

    /**
     * Mix the V7 motor and inverter texture into the PCM already rendered by
     * CFS's phase-continuous three-phase SiC PWM engine.
     *
     * @param motorVolume 1 equals V7's default motor balance; 0 mutes motor
     *                    harmonics but retains the V7 inverter/PWM components.
     */
    public void mix(ByteBuffer pcm, int frames, VvvfSynth.Control control, double motorVolume) {
        if (frames < 0 || pcm.position() < frames * Short.BYTES) {
            throw new IllegalArgumentException("V7 mixing requires rendered inverter PCM");
        }
        int start = pcm.position() - frames * Short.BYTES;
        double targetSpeed = control.speedMps();
        double targetPower = control.powered() ? control.load() : 0;
        double targetBraking = control.powered() && control.braking() ? 1 : 0;
        double targetGain = Double.isFinite(motorVolume) ? Math.clamp(motorVolume, 0, 3) : 0;
        if (samples == 0) {
            speed = targetSpeed;
            gain = targetGain;
        }
        for (int i = 0; i < frames; i++) {
            speed += (targetSpeed - speed) * SPEED_ALPHA;
            power += (targetPower - power) * LOAD_ALPHA;
            braking += (targetBraking - braking) * MODE_ALPHA;
            gain += (targetGain - gain) * GAIN_ALPHA;
            double kmh = speed * 3.6;
            double movement = smooth(kmh, .3, 6);
            double drive = power * (1 - braking);
            double regen = power * braking;
            double motorLoad = control.powered() ? .30 + .70 * power : .18;
            double motorEnvelope = movement * motorLoad * gain;
            // Dominant ridge measured in the reference reproduction: about 2*f_e.
            // The mapping is an acoustic approximation, not a verified motor slot order.
            mainHz = 2 * (.65 + 4.266 * speed);
            mainCycles += mainHz / SAMPLE_RATE;
            if (mainCycles >= 100) {
                mainCycles -= 100;
            }
            double p = mainCycles;
            double main = .40 * sine(p + .2 / TWO_PI)
                + .24 * sine(2 * p + .45 / TWO_PI)
                + .13 * sine(.5 * p + .3 / TWO_PI)
                + .14 * sine(2.43 * p + .5 / TWO_PI)
                + .25 * sine(3.5 * p + .9 / TWO_PI)
                + .055 * sine(4 * p + .7 / TWO_PI);
            double mainRise = smooth(kmh, 1, 16);
            double mainTimbre = (1 - braking) * (.40 + .60 * smooth(kmh, 40, 75))
                + braking * (.50 + .50 * smooth(kmh, 40, 78));
            double motor = .27 * main * mainRise * mainTimbre;

            // V7's 11th–16th partial family survives at high speed and in regen.
            double upper = 0;
            for (int j = 0; j < UPPER_ORDERS.length; j++) {
                double offset = UPPER_OFFSETS[j];
                upper += UPPER_LEVELS[j] * sine(UPPER_ORDERS[j] * p + offset / TWO_PI
                    + (.035 / TWO_PI) * sine(.7 * p + offset / TWO_PI));
            }
            double upperEnvelope = (1 - braking) * smooth(kmh, 53, 59)
                + braking * smooth(kmh, 74, 84);
            motor += upper * .11 * upperEnvelope;

            double early = .19 * sine(7 * p + .3 / TWO_PI)
                + .17 * sine(8.5 * p + .2 / TWO_PI)
                + .12 * sine(9.5 * p + .7 / TWO_PI)
                + .09 * sine(11 * p + .1 / TWO_PI);
            motor += early * .576 * smooth(kmh, 3, 13)
                * (1 - smooth(kmh, 50, 61));
            motor *= motorEnvelope;

            // Chirps are oscillators following speed in both directions, never a timed clip.
            chirpCycles = wrap(chirpCycles + (250 + 64 * Math.max(0, kmh - 3)) / SAMPLE_RATE);
            double chirpWindow = smooth(kmh, 3.5, 7) * (1 - smooth(kmh, 22, 27));
            double chirp = (.022 * drive + .023 * regen) * chirpWindow * sine(chirpCycles);

            // The reference's broad, gentle 2.35 kHz cluster, rather than V8's loud,
            // narrowly focused carrier line. Band-limited electrical noise, not rail noise.
            noiseState = next(noiseState);
            humState = next(humState);
            double white = uniform(noiseState);
            double humWhite = uniform(humState);
            double whistleNoise = 12.0 * whistle.process(white);
            double upperNoise = 14.0 * upperWhistle.process(white);
            double humNoise = 9.0 * machineHum.process(humWhite);
            double whistleDrive = smooth(kmh, 1.5, 12) * (1 - smooth(kmh, 49, 56));
            double whistleBrake = smooth(kmh, 5, 9) * (1 - smooth(kmh, 65, 77));
            double whistleWindow = (1 - braking) * whistleDrive + braking * whistleBrake;
            double whistleStrength = (1 - braking) * (.39 + .42 * (1 - smooth(kmh, 8, 20)))
                + braking * (.36 + .18 * (1 - smooth(kmh, 13, 24)));
            slowCycles = wrap(slowCycles + .11 / SAMPLE_RATE);
            double shimmer = sine(slowCycles);
            double electronic = whistleWindow * power
                * ((.044 + .009 * shimmer * shimmer) * whistleStrength * whistleNoise
                    + .013 * upperNoise);
            // V7 mechanical / power-module hum; no wheel, rail, joint or friction model.
            double humWindow = smooth(kmh, 5, 58) * (.030 + .017 * smooth(kmh, 40, 75));
            motor += humNoise * humWindow * motorEnvelope;

            int offset = start + i * Short.BYTES;
            double originalPwm = pcm.getShort(offset) / 32768d;
            double mixed = (.19 * originalPwm + motor + chirp + electronic) * .87;
            low += (mixed - low) * LOW_ALPHA;
            high = HIGH_ALPHA * (high + low - previous);
            previous = low;
            // Soft limiting from the V7 prototype; no fixed WAV/OGG or time cursor.
            double value = Math.tanh(1.6 * high) / 1.6;
            pcm.putShort(offset, (short)Math.round(Math.clamp(value, -.83, .83) * 32767));
            samples++;
        }
    }

    public long samples() {
        return samples;
    }

    public double mainFrequencyHz() {
        return mainHz;
    }

    private static double smoothAlpha(double seconds) {
        return 1 - Math.exp(-1d / (SAMPLE_RATE * seconds));
    }

    private static double smooth(double value, double from, double to) {
        double x = Math.clamp((value - from) / (to - from), 0, 1);
        return x * x * (3 - 2 * x);
    }

    private static double wrap(double x) {
        return x - Math.floor(x);
    }

    private static double sine(double phase) {
        double position = wrap(phase) * SINE_SIZE;
        int index = Math.min(SINE_SIZE - 1, (int)position);
        return SINE[index] + (SINE[index + 1] - SINE[index]) * (position - index);
    }

    private static long next(long x) {
        x ^= x << 13;
        x ^= x >>> 7;
        return x ^ (x << 17);
    }

    private static double uniform(long bits) {
        return 2 * ((bits >>> 11) * 0x1.0p-53) - 1;
    }

    /** Single stateful band-pass, no FFT, allocations or device I/O in the audio loop. */
    private static final class BandPass {
        private final double b0;
        private final double b2;
        private final double a1;
        private final double a2;
        private double z1;
        private double z2;

        BandPass(double hz, double q) {
            double omega = TWO_PI * hz / SAMPLE_RATE;
            double alpha = Math.sin(omega) / (2 * q);
            double norm = 1 / (1 + alpha);
            b0 = alpha * norm;
            b2 = -b0;
            a1 = -2 * Math.cos(omega) * norm;
            a2 = (1 - alpha) * norm;
        }

        double process(double input) {
            double out = b0 * input + z1;
            z1 = -a1 * out + z2;
            z2 = b2 * input - a2 * out;
            return out;
        }
    }
}
