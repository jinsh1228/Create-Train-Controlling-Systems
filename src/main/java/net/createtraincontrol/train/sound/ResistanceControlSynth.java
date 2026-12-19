package net.createtraincontrol.train.sound;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Random;

/**
 * Resistance-controlled EMU (a 103-series style car: DC series motors, 15:91 gears, 860 mm wheels, a camshaft controller).
 * Built from the physical sources rather than from tones:
 * <ul>
 * <li>Gear mesh of four axles: each pinion tooth meshes with its own small error (a pattern that repeats every turn),
 *     the axles' worn wheels differ a little so they beat, and the gear case radiates through fixed resonances, so the
 *     timbre swells as the pitch passes them; narrow-band noise around the mesh keeps it from sounding like a pure tone.</li>
 * <li>Traction current: each cam step drops a resistor out, so the current jumps and falls back as the train speeds up
 *     to the next step; the motors' magnetic growl and the gear load follow it, which gives the pulsing pull of a
 *     resistance car. At the series-parallel bridge transition the current dips for a moment.</li>
 * <li>Self-ventilated motor fans: band-limited noise around the blade pass, rising steeply with speed.</li>
 * <li>Commutator brushes: a faint hiss with the current.</li>
 * <li>Camshaft and line switches: struck metal (a few damped modes) and a body thump, not synthetic clicks.</li>
 * </ul>
 * The mix goes through a short car-body reflection so it is heard as from under the floor.
 * Steps (km/h): series 13 over 0-32, bridge transition at 32, parallel 11 over 32-55, weak field 4 over 55-70.
 */
public final class ResistanceControlSynth {
    public static final int SERIES = 13, PARALLEL = 11, WEAK = 4;
    /** Cam position at which the series-parallel transition clunk happens. */
    static final int TRANSITION = SERIES;
    /** Last cam position (series + transition + parallel - 1 + weak field). */
    static final int TOP = SERIES + PARALLEL + WEAK;
    private static final double RATE = VvvfSynth.SAMPLE_RATE;
    private static final double DT = 1 / RATE;
    private static final double FILTER = 1 - Math.exp(-1 / (RATE * .10));
    private static final double CURRENT_FILTER = 1 - Math.exp(-1 / (RATE * .015));
    private static final double TEETH = 15, RATIO = 6.07, WHEEL = .86, SLOTS = 37, BLADES = 12;
    /** Wheel wear of the four motored axles: their gears mesh at slightly different pitches and beat. */
    private static final double[] AXLES = {1, 1.0031, .9962, 1.0068};
    /** Gear case and bogie frame resonances (Hz, bandwidth, gain). */
    private static final double[][] CASE = {{480, 160, .9}, {1050, 220, 1.1}, {1800, 320, .8}, {2850, 500, .45}};
    private static final int RETUNE = 32;

    /** RBJ band-pass with 0 dB peak gain. */
    private static final class Band {
        double b0, a1, a2, x1, x2, y1, y2;

        void tune(double hz, double bandwidth) {
            double w = 2 * Math.PI * Math.clamp(hz, 20, RATE * .45) / RATE;
            double alpha = Math.sin(w) * Math.clamp(bandwidth, 5, RATE * .2) / (2 * Math.clamp(hz, 20, RATE * .45));
            double a0 = 1 + alpha;
            b0 = alpha / a0;
            a1 = -2 * Math.cos(w) / a0;
            a2 = (1 - alpha) / a0;
        }

        double tick(double x) {
            double y = b0 * (x - x2) - a1 * y1 - a2 * y2;
            x2 = x1;
            x1 = x;
            y2 = y1;
            y1 = y;
            return y;
        }
    }

    private static final class Axle {
        final double detune;
        final double[] teeth = new double[(int) TEETH];
        double mesh, drift;

        Axle(double detune, Random random) {
            this.detune = detune;
            for (int i = 0; i < teeth.length; i++) {
                teeth[i] = .82 + .36 * random.nextDouble();
            }
            mesh = random.nextDouble() * TEETH;
        }
    }

    /** A struck switch: a short noise burst ringing a few metal modes, and a low thump of the box it sits in. */
    private static final class Strike {
        final Band[] modes;
        final double[] gains;
        final double burst, amp;
        double age;

        Strike(boolean heavy, double amp, Random random) {
            this.amp = amp * (.8 + .4 * random.nextDouble());
            burst = heavy ? .004 : .0015;
            double[][] spec = heavy
                ? new double[][] {{95, 18, 1.6}, {210, 30, 1.0}, {1350, 70, .5}, {2600, 120, .35}, {4100, 200, .2}}
                : new double[][] {{160, 35, .5}, {1850, 60, .7}, {3150, 110, .5}, {4700, 180, .3}};
            modes = new Band[spec.length];
            gains = new double[spec.length];
            for (int i = 0; i < spec.length; i++) {
                modes[i] = new Band();
                modes[i].tune(spec[i][0] * (.94 + .12 * random.nextDouble()), spec[i][1]);
                gains[i] = spec[i][2];
            }
        }

        /** The next sample; NaN once it has died away. */
        double tick(double noise) {
            double x = age < burst ? noise * (1 - age / burst) : 0;
            double out = 0;
            for (int i = 0; i < modes.length; i++) {
                out += gains[i] * modes[i].tick(x);
            }
            age += DT;
            return age > .6 ? Double.NaN : out * amp;
        }
    }

    private final Random random;
    private final Axle[] axles = new Axle[AXLES.length];
    private final Band[] gearCase = new Band[CASE.length];
    private final Band meshNoise = new Band(), slotNoise = new Band(), fanBand = new Band(), growl = new Band();
    private final ArrayList<Strike> strikes = new ArrayList<>();
    private final double[] room = new double[(int) (RATE * .05)];
    private int roomAt, tuneIn;
    private double speed, amplitude, coastLevel, current, pulse, dip, shaft, rush, rushLow, hissPrev, floorLp;
    private int pos;
    private boolean wasPowered;
    private double pending, pendingGap, runWait;
    private int rattle;
    private double rattleWait;
    int stepClicks, rattleClicks, transitions;

    public ResistanceControlSynth(long seed) {
        random = new Random(seed);
        for (int i = 0; i < axles.length; i++) {
            axles[i] = new Axle(AXLES[i], random);
        }
        for (int i = 0; i < gearCase.length; i++) {
            gearCase[i] = new Band();
            gearCase[i].tune(CASE[i][0], CASE[i][1]);
        }
    }

    /** Cam position reached at the given speed in km/h. */
    static int position(double kmh) {
        if (kmh < 32) {
            return (int) (kmh * SERIES / 32);
        }
        if (kmh < 55) {
            return SERIES + (int) ((kmh - 32) * PARALLEL / 23);
        }
        return Math.min(TOP, SERIES + PARALLEL + (int) ((kmh - 55) * WEAK / 15));
    }

    private void strike(boolean heavy, double amp) {
        strikes.add(new Strike(heavy, amp, random));
    }

    private double noise() {
        return random.nextDouble() * 2 - 1;
    }

    public void render(ByteBuffer pcm, int frames, VvvfSynth.Control control, double motorVolume) {
        if (frames < 0 || frames * 2 > pcm.remaining()) {
            throw new IllegalArgumentException("Not enough PCM space");
        }
        double volume = Double.isFinite(motorVolume) ? Math.clamp(motorVolume, 0, 1) : 0;
        double kmh = control.speedMps() * 3.6;
        boolean powering = control.powered() && !control.braking() && control.load() > 0;
        if (powering) {
            if (!wasPowered) {
                strike(true, .5); // the line breaker closes
            }
            int target = position(kmh);
            if (target > pos) {
                pending = target - pos;
                pendingGap = pending;
            }
        } else if (wasPowered) {
            strike(true, .35); // line breaker opens
            if (pos > 0) {
                rattle = Math.min(pos, 10);
                rattleWait = .08;
                pos = 0;
                pending = 0;
            }
        }
        wasPowered = powering;
        // the current falls once the cam is at its last step and the motors' back EMF catches up
        double fieldEnd = Math.clamp(1 - (kmh - 72) / 55, .3, 1);
        double load = powering ? (.5 + .5 * control.load()) * fieldEnd : 0;
        double target = control.speedMps() > .05 ? volume : 0;
        double coastTarget = powering ? 0 : 1;
        int start = pcm.position();
        for (int i = 0; i < frames; i++) {
            if (pending > 0) {
                runWait -= DT;
                if (runWait <= 0) {
                    pos++;
                    pending--;
                    stepClicks++;
                    if (pos == TRANSITION) {
                        strike(true, 1.1);
                        dip = 1;
                        transitions++;
                    } else {
                        strike(false, .55);
                    }
                    pulse = 1;
                    runWait = pendingGap > 2 ? .045 : 0;
                }
            }
            if (rattle > 0) {
                rattleWait -= DT;
                if (rattleWait <= 0) {
                    strike(false, .3);
                    rattle--;
                    rattleClicks++;
                    rattleWait = .045 + .015 * random.nextDouble();
                }
            }
            speed += (control.speedMps() - speed) * FILTER;
            amplitude += (target - amplitude) * FILTER;
            coastLevel += (coastTarget - coastLevel) * FILTER;
            pulse *= 1 - DT / .7;
            dip = Math.max(0, dip - DT / .35);
            double drawn = load * (.78 + .22 * pulse) * (1 - .85 * dip);
            current += (drawn - current) * CURRENT_FILTER;

            double v = speed * 3.6;
            double shaftHz = speed * RATIO / (Math.PI * WHEEL);
            shaft += shaftHz * DT;
            double meshHz = shaftHz * TEETH;
            if (--tuneIn <= 0) {
                tuneIn = RETUNE;
                meshNoise.tune(Math.max(30, meshHz), Math.max(12, meshHz * .035));
                slotNoise.tune(Math.max(40, shaftHz * SLOTS), Math.max(15, shaftHz * SLOTS * .05));
                fanBand.tune(Math.max(40, shaftHz * BLADES), Math.max(40, shaftHz * BLADES * .45));
                growl.tune(Math.max(25, shaftHz * 4), Math.max(15, shaftHz * 1.5));
            }

            // gears: tooth by tooth, each axle on its own wheel
            double gear = 0;
            for (Axle axle : axles) {
                axle.drift += (noise() * .002 - axle.drift) * .0005;
                axle.mesh += meshHz * axle.detune * (1 + axle.drift) * DT;
                if (axle.mesh >= TEETH * 1e6) {
                    axle.mesh -= TEETH * 1e6;
                }
                int tooth = (int) axle.mesh;
                double frac = axle.mesh - tooth;
                double error = axle.teeth[tooth % axle.teeth.length] * (1 - frac) + axle.teeth[(tooth + 1) % axle.teeth.length] * frac;
                double p = frac;
                gear += error * (VvvfSynth.sine(p) + .38 * VvvfSynth.sine(2 * p + .13) + .14 * VvvfSynth.sine(3 * p + .41));
            }
            gear = gear / axles.length + 2.2 * meshNoise.tick(noise());
            double cased = .35 * gear;
            for (int k = 0; k < gearCase.length; k++) {
                cased += CASE[k][2] * gearCase[k].tick(gear);
            }
            double rise = Math.min(1, v / 75);
            double gearLevel = rise * Math.sqrt(rise) * (.35 + .65 * Math.max(current, .3 * coastLevel));

            // motors: magnetic growl and slot noise with the current, brushes hiss
            double magnetic = (1.6 * growl.tick(noise()) * Math.min(1, v / 6) + 1.4 * slotNoise.tick(noise()) * Math.min(1, v / 25))
                * current * Math.sqrt(current);
            double n = noise();
            hissPrev += ((n - hissPrev) - hissPrev) * .5;
            double hiss = hissPrev * .007 * current * Math.min(1, v / 30);

            // fans: blade pass and the broad rush of air
            rush += (noise() - rush) * .15;
            rushLow += (rush - rushLow) * .01;
            double air = Math.min(1.3, Math.pow(v / 90, 2.2));
            double fan = air * (.9 * fanBand.tick(noise()) * 2.5 + .55 * (rush - rushLow));

            double dry = (.75 * cased * gearLevel + 1.0 * magnetic + hiss + .55 * fan) * amplitude;
            for (int k = strikes.size() - 1; k >= 0; k--) {
                double s = strikes.get(k).tick(noise());
                if (Double.isNaN(s)) {
                    strikes.remove(k);
                } else {
                    dry += s * volume;
                }
            }
            // heard through the floor: the highs soften, and the car body answers a few milliseconds later
            floorLp += (dry - floorLp) * .55;
            double early = room[Math.floorMod(roomAt - 397, room.length)] * .32 + room[Math.floorMod(roomAt - 911, room.length)] * .22
                + room[Math.floorMod(roomAt - 1543, room.length)] * .14;
            room[roomAt] = floorLp + early * .35;
            roomAt = (roomAt + 1) % room.length;
            double out = floorLp + early;
            out = out / (1 + Math.abs(out) * .4);
            pcm.putShort(start + i * 2, (short) Math.round(Math.clamp(out, -.95, .95) * 32767));
        }
        pcm.position(start + frames * 2);
    }
}
