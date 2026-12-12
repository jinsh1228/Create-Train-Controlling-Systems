package net.createtraincontrol.client.sound;

import java.nio.ByteBuffer;
import java.util.Random;
import net.createtraincontrol.train.sound.VvvfProfile;
import net.createtraincontrol.train.sound.VvvfSynth;

/**
 * Motor-acoustic synthesis from three-phase PWM switching states.
 *
 * The two-level and three-level comparator schemes are adapted for noncommercial use from
 * VvvfGeeks/VVVF-Simulator: https://github.com/VvvfGeeks/VVVF-Simulator
 * See docs/third-party-vvvf.md for the upstream notice and permitted use.
 *
 * This is a computationally bounded acoustic model, not a calibrated manufacturer's drive.
 * Mechanical torque, winding geometry and housing resonances remain approximations.
 */
public final class ConventionalPwmSynth {
    private static final int SAMPLE_RATE = VvvfSynth.SAMPLE_RATE;
    private static final double LOAD_FILTER = 1 - Math.exp(-1d / (SAMPLE_RATE * .090));
    private static final double MODULATION_FILTER = 1 - Math.exp(-1d / (SAMPLE_RATE * .055));
    private static final double TWO_PI = 2 * Math.PI;
    private final VvvfProfile profile;
    private java.util.List<VvvfProfile.Band> activeBands;
    private final double carrierFilter;
    private double onePulseMix;
    private static final double PULSE_FILTER = 1 - Math.exp(-1d / (SAMPLE_RATE * .003));
    private final boolean threeLevel;
    private final Random random;
    private final Biquad shellLow;
    private final Biquad shellMid;
    private final Biquad shellHigh;
    private final Biquad currentLow = Biquad.lowPass(850);
    private final Biquad currentHigh = Biquad.highPass(65);
    private final Biquad acousticLow = Biquad.lowPass(6200);
    private static final int OVERSAMPLE = 4;
    private static final double RIPPLE_RATE = 1 - Math.exp(-TWO_PI * 900 / SAMPLE_RATE);
    private static final double FORCE_GAIN = 2.2;
    private static final double NOISE_GAIN = .26;
    private final Biquad noiseLow = Biquad.bandPass(650, .55);
    private final Biquad noiseHigh = Biquad.bandPass(2500, .8);
    private long noiseState;
    private static final int UNITS = 3;
    private static final double[] UNIT_RATIO = {1, 1.0025, .9982};
    private static final double[] UNIT_GAIN = {1, .72, .55};
    private static final double ENSEMBLE_NORM = 1 / Math.sqrt(1 + .72 * .72 + .55 * .55);
    private static final double THIRD = 1d / 3;
    private static final int TABLE = 4096;
    private static final double[] SINE = new double[TABLE + 1];
    private static final double WARM_GAIN = .35;
    private final Biquad warm = Biquad.bandPass(280, .7);
    private double carrierScale = .5;
    private final double[] phases = new double[UNITS];
    private final double[] carrierPhases = new double[UNITS];
    private final double[] carrierOffsets = new double[UNITS];
    private final double[][] ripples = new double[UNITS][3];
    private final double[][] references = new double[UNITS][3];
    private static final double ROOT3_HALF = Math.sqrt(3) / 2;

    static {
        for (int i = 0; i <= TABLE; i++) {
            SINE[i] = Math.sin(TWO_PI * i / TABLE);
        }
    }
    private static final double SHELL_GAIN = 1;
    private static final double BROAD_GAIN = .22;
    private static final double ROOM_WET = .38;
    private static final double ROOM_FEEDBACK = .6;
    // Underfloor reflections between car body, bogies and ballast: 7.5 to 27 ms, decays in about 0.3 s.
    private static final int[] ROOM_DELAYS = {331, 557, 863, 1201};
    private final Biquad broadLow = Biquad.lowPass(4800);
    private final Biquad broadHigh = Biquad.highPass(130);
    private final Biquad[] modes;
    private final double[] modeGains;
    private final double[][] roomLines = new double[ROOM_DELAYS.length][];
    private final int[] roomIndex = new int[ROOM_DELAYS.length];
    private final double[] roomDamp = new double[ROOM_DELAYS.length];
    private final double[] roomOut = new double[ROOM_DELAYS.length];
    private double carrierFrequency;
    private double gearPhase;
    private double frequency;
    private double envelope;
    private double inputLoad;
    private double modulation;
    private double currentU;
    private double currentV;
    private double currentW;
    private double dcState;
    private double previous;
    private int band;
    private long samples;

    public ConventionalPwmSynth(VvvfProfile profile, long seed, boolean threeLevel) {
        this.profile = profile;
        activeBands = profile.bands();
        carrierFilter = 1 - Math.exp(-1d / (SAMPLE_RATE * profile.carrierResponseSeconds()));
        this.threeLevel = threeLevel;
        this.random = new Random(seed);
        for (int k = 0; k < UNITS; k++) {
            phases[k] = random.nextDouble();
            carrierPhases[k] = random.nextDouble();
        }
        noiseState = seed * 0x9E3779B97F4A7C15L | 1;
        if (threeLevel) {
            shellLow = Biquad.bandPass(660, .75);
            shellMid = Biquad.bandPass(1750, 1.1);
            shellHigh = Biquad.bandPass(3150, 1.45);
        } else {
            shellLow = Biquad.bandPass(460, .8);
            shellMid = Biquad.bandPass(1010, 1.0);
            shellHigh = Biquad.bandPass(2200, 1.3);
        }
        double[] frequencies = threeLevel ? new double[] {240, 410, 700, 1120, 1600, 2350, 3300, 4700}
            : new double[] {190, 330, 540, 820, 1250, 1800, 2600, 3700};
        modes = new Biquad[frequencies.length];
        modeGains = new double[frequencies.length];
        for (int i = 0; i < frequencies.length; i++) {
            modes[i] = Biquad.bandPass(frequencies[i], 4.5);
            modeGains[i] = .30 / Math.sqrt(1 + .35 * i);
        }
        for (int i = 0; i < ROOM_DELAYS.length; i++) {
            roomLines[i] = new double[ROOM_DELAYS[i]];
        }
    }

    public void render(ByteBuffer pcm, int frames, VvvfSynth.Control control) {
        if (frames < 0 || frames > pcm.remaining() / 2) {
            throw new IllegalArgumentException("Insufficient PCM buffer");
        }
        activeBands = profile.bands(control.braking());
        band = Math.min(band, activeBands.size() - 1);
        double signedSlip = control.braking() ? -.65 : 1;
        double targetFrequency = Math.clamp(profile.startHz() + control.speedMps() * profile.hzPerMps()
            + (control.powered() ? signedSlip * profile.slipHz() * control.load() : 0), 0, 500);
        double targetEnvelope = control.powered() ? control.load() : 0;
        double frequencyStep = profile.slewHzPerSecond() / SAMPLE_RATE;
        double attackStep = 1 / (SAMPLE_RATE * profile.attackSeconds());
        double releaseStep = 1 / (SAMPLE_RATE * profile.releaseSeconds());
        for (int i = 0; i < frames; i++) {
            frequency = VvvfSynth.followFrequency(frequency, targetFrequency, frequencyStep);
            if (samples == 0) {
                inputLoad = targetEnvelope;
            }
            inputLoad += (targetEnvelope - inputLoad) * LOAD_FILTER;
            double wantedEnvelope = control.powered() ? inputLoad : 0;
            envelope = approach(envelope, wantedEnvelope, wantedEnvelope > envelope ? attackStep : releaseStep);
            double selectedFrequency = profile.selectionFrequency(frequency, control.supplyRatio());
            while (band + 1 < activeBands.size()
                && selectedFrequency >= activeBands.get(band + 1).fromHz() + profile.hysteresisHz()) {
                band++;
            }
            while (band > 0 && selectedFrequency < activeBands.get(band).fromHz() - profile.hysteresisHz()) {
                band--;
            }
            var pulse = activeBands.get(band);
            boolean synchronous = pulse.pulses() != 0;
            double carrierTarget = Math.clamp(pulse.carrier(frequency), 20, 9000);
            double wantedModulation = pulse.modulationAt(frequency, synchronous ? 1.08 : Math.clamp(.20 + frequency * .018, .20, .96));
            if (samples == 0) {
                carrierFrequency = carrierTarget;
                modulation = wantedModulation;
            }
            carrierFrequency += (carrierTarget - carrierFrequency) * carrierFilter;
            modulation += (wantedModulation - modulation) * MODULATION_FILTER;
            onePulseMix += ((pulse.pulses() == 1 ? 1 : 0) - onePulseMix) * PULSE_FILTER;
            double dipolar = pulse.dipolar();
            carrierScale = dipolar < 0 ? .5 : dipolar;
            // Several motor cars: each inverter runs the same software but its own carrier phase, random
            // modulation and a slightly different wheel diameter. Their sum is what makes a train sound full.
            double uv = 0, vw = 0, wu = 0, force = 0, mainU = 0, mainV = 0, mainW = 0;
            for (int k = 0; k < UNITS; k++) {
                double phaseStep = frequency * UNIT_RATIO[k] / SAMPLE_RATE;
                double unitPhase = wrap(phases[k] + phaseStep);
                phases[k] = unitPhase;
                double hz;
                if (synchronous) {
                    // Follow the synchronous electrical phase without restarting the oscillator.
                    double phaseError = centered(wrap(pulse.pulses() * unitPhase - carrierPhases[k]));
                    hz = carrierFrequency * UNIT_RATIO[k] + Math.clamp(5 * phaseError, -2.5, 2.5);
                } else {
                    hz = Math.clamp(carrierFrequency * UNIT_RATIO[k] + carrierOffsets[k], 20, 9000);
                }
                double carrierStep = hz / SAMPLE_RATE;
                double carrier = carrierPhases[k] + carrierStep;
                if (carrier < 0) {
                    carrier += 1;
                } else if (carrier >= 1) {
                    carrier -= 1;
                    // Random modulation picks a new carrier period at every cycle, spreading the whine into a
                    // band instead of wobbling one pitch.
                    carrierOffsets[k] = profile.carrierJitterHz() * (2 * random.nextDouble() - 1);
                }
                carrierPhases[k] = carrier;
                // Box-filtered 4x comparator: switching edges land between samples instead of on the 44.1 kHz grid.
                // The reference moves by under 0.01 cycle per sample, so the sub-samples interpolate it linearly.
                double sin = sine(unitPhase), cos = sine(unitPhase + .25);
                double refU = modulation * sin;
                double refV = modulation * (-.5 * sin - ROOT3_HALF * cos);
                double refW = modulation * (-.5 * sin + ROOT3_HALF * cos);
                double[] last = references[k];
                double u = 0, v = 0, w = 0;
                for (int sub = 1; sub <= OVERSAMPLE; sub++) {
                    double t = sub / (double)OVERSAMPLE;
                    double cycle = carrier - carrierStep * (1 - t);
                    double carrierWave = 4 * Math.abs((cycle < 0 ? cycle + 1 : cycle) - .5) - 1;
                    u += leg(last[0] + (refU - last[0]) * t, carrierWave);
                    v += leg(last[1] + (refV - last[1]) * t, carrierWave);
                    w += leg(last[2] + (refW - last[2]) * t, carrierWave);
                }
                last[0] = refU;
                last[1] = refV;
                last[2] = refW;
                u /= OVERSAMPLE;
                v /= OVERSAMPLE;
                w /= OVERSAMPLE;
                double gain = UNIT_GAIN[k];
                uv += gain * (u - v);
                vw += gain * (v - w);
                wu += gain * (w - u);
                // Magnetic force: each phase's current ripple acts on that phase's main flux (90 degrees behind
                // its voltage). The product spreads every switching line into flux sidebands, as in a stator.
                double neutral = (u + v + w) / 3;
                double[] ripple = ripples[k];
                ripple[0] += RIPPLE_RATE * (u - neutral - refU - ripple[0]);
                ripple[1] += RIPPLE_RATE * (v - neutral - refV - ripple[1]);
                ripple[2] += RIPPLE_RATE * (w - neutral - refW - ripple[2]);
                // Main flux of each phase: cos(x), cos(x - 120 deg), cos(x + 120 deg).
                force += gain * (ripple[0] * cos + .72 * ripple[1] * (-.5 * cos + ROOT3_HALF * sin)
                    + .5 * ripple[2] * (-.5 * cos - ROOT3_HALF * sin));
                if (k == 0) {
                    mainU = u;
                    mainV = v;
                    mainW = w;
                }
            }
            uv *= ENSEMBLE_NORM;
            vw *= ENSEMBLE_NORM;
            wu *= ENSEMBLE_NORM;
            force *= ENSEMBLE_NORM * FORCE_GAIN;
            double phase = phases[0];

            // A bounded RL-current proxy removes unrealistically loud direct switching clicks.
            double currentRate = threeLevel ? .040 : .031;
            currentU += currentRate * (mainU - currentU);
            currentV += currentRate * (mainV - currentV);
            currentW += currentRate * (mainW - currentW);
            double field = currentU * currentU - .25 * (currentV * currentV + currentW * currentW);
            double fundamentalSound = .32 * field + .12 * sine(6 * phase) + .055 * sine(12 * phase)
                + .05 * sine(4 * phase + .11);
            double switchingSound = .7 * shellLow.process(uv) + .38 * shellMid.process(vw)
                + .24 * shellHigh.process(wu);
            // Stator and bogie-frame modes driven by the force and line voltages, a low-mid warmth resonance and
            // a broad path give the carrier and its sidebands a full body instead of one band.
            double body = BROAD_GAIN * broadHigh.process(broadLow.process(force + .35 * uv))
                + WARM_GAIN * warm.process(force + .5 * uv);
            for (int m = 0; m < modes.length; m++) {
                body += modeGains[m] * modes[m].process(m % 3 == 1 ? uv : m % 3 == 2 ? wu : force);
            }
            // Broadband magnetic and structure noise, modulated by the switching force so it breathes with the
            // drive; it excites the same stator modes and fills the gaps between the discrete PWM lines.
            noiseState ^= noiseState << 13;
            noiseState ^= noiseState >>> 7;
            noiseState ^= noiseState << 17;
            double noise = (noiseState >> 11) * 0x1.0p-52 * (.35 + Math.min(1.2, Math.abs(force)));
            body += NOISE_GAIN * (noiseLow.process(noise) + .6 * noiseHigh.process(noise));
            double inductionSound = currentHigh.process(currentLow.process(uv));
            gearPhase = wrap(gearPhase + 6 * frequency / SAMPLE_RATE);
            double gearSound = .026 * sine(gearPhase);
            double raw = profile.motorGain() * (fundamentalSound + gearSound)
                + profile.carrierGain() * .55 * inductionSound
                + profile.sidebandGain() * (SHELL_GAIN * switchingSound + body);
            double dry = acousticLow.process(raw) * (profile.gain() * 1.25) * envelope;
            double sound = dry + ROOM_WET * room(dry);
            double softened = sound / (1 + .65 * Math.abs(sound));
            dcState = .9990 * (dcState + softened - previous);
            previous = softened;
            pcm.putShort((short)Math.round(Math.clamp(dcState, -.9, .9) * 32767));
            samples++;
        }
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

    public double carrierFrequency() {
        return carrierFrequency;
    }

    public double modulationIndex() {
        return modulation;
    }

    public double loadEnvelope() {
        return envelope;
    }

    public double syncPhaseError() {
        var active = activeBands.get(band);
        return active.pulses() == 0 ? 0 : centered(wrap(active.pulses() * phases[0] - carrierPhases[0]));
    }

    private double leg(double modulated, double carrier) {
        if (!threeLevel) {
            double switched = modulated > carrier ? 1 : -1;
            double square = modulated >= 0 ? 1 : -1;
            return switched + onePulseMix * (square - switched);
        }
        // Adapted from VVVF-Simulator L3 asynchronous dual-comparator PWM; a wider carrier gives dipolar switching.
        carrier *= carrierScale;
        int upper = modulated > .5 + carrier ? 1 : 0;
        int lower = modulated > -.5 + carrier ? 1 : 0;
        double switched = upper + lower - 1;
        double square = modulated >= 0 ? 1 : -1;
        return switched + onePulseMix * (square - switched);
    }

    /** Four-line Householder feedback delay network with one-pole damping. */
    private double room(double input) {
        double sum = 0;
        for (int i = 0; i < roomLines.length; i++) {
            roomOut[i] = roomLines[i][roomIndex[i]];
            sum += roomOut[i];
        }
        for (int i = 0; i < roomLines.length; i++) {
            roomDamp[i] += .45 * ((roomOut[i] - .5 * sum) * ROOM_FEEDBACK - roomDamp[i]);
            roomLines[i][roomIndex[i]] = input + roomDamp[i];
            if (++roomIndex[i] == roomLines[i].length) {
                roomIndex[i] = 0;
            }
        }
        return .25 * sum;
    }

    /** Table sine of a phase in cycles. */
    private static double sine(double cycles) {
        double x = (cycles - Math.floor(cycles)) * TABLE;
        int i = (int)x;
        return SINE[i] + (SINE[i + 1] - SINE[i]) * (x - i);
    }

    private static double approach(double current, double target, double step) {
        return current + Math.clamp(target - current, -step, step);
    }

    private static double wrap(double phase) {
        return phase - Math.floor(phase);
    }

    private static double centered(double cycle) {
        return cycle > .5 ? cycle - 1 : cycle;
    }

    private static final class Biquad {
        private final double b0, b1, b2, a1, a2;
        private double z1, z2;

        private Biquad(double b0, double b1, double b2, double a0, double a1, double a2) {
            this.b0 = b0 / a0;
            this.b1 = b1 / a0;
            this.b2 = b2 / a0;
            this.a1 = a1 / a0;
            this.a2 = a2 / a0;
        }

        static Biquad bandPass(double frequency, double q) {
            double w = TWO_PI * frequency / SAMPLE_RATE;
            double a = Math.sin(w) / (2 * q);
            return new Biquad(a, 0, -a, 1 + a, -2 * Math.cos(w), 1 - a);
        }

        static Biquad lowPass(double frequency) {
            double w = TWO_PI * frequency / SAMPLE_RATE;
            double a = Math.sin(w) / Math.sqrt(2);
            double b = (1 - Math.cos(w)) / 2;
            return new Biquad(b, 2 * b, b, 1 + a, -2 * Math.cos(w), 1 - a);
        }

        static Biquad highPass(double frequency) {
            double w = TWO_PI * frequency / SAMPLE_RATE;
            double a = Math.sin(w) / Math.sqrt(2);
            double b = (1 + Math.cos(w)) / 2;
            return new Biquad(b, -2 * b, b, 1 + a, -2 * Math.cos(w), 1 - a);
        }

        double process(double input) {
            double output = b0 * input + z1;
            z1 = b1 * input - a1 * output + z2;
            z2 = b2 * input - a2 * output;
            return output;
        }
    }
}
