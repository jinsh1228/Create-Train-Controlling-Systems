package net.createtraincontrol.train.sound;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Random;

/**
 * Resistance-controlled EMU: DC series motor + gear whine (no inverter tones) and the cam controller's step clicks.
 * Steps (km/h): series 13 over 0-32, bridge transition at 32, parallel 11 over 32-55, weak field 4 over 55-70.
 */
public final class ResistanceControlSynth {
    public static final int SERIES = 13, PARALLEL = 11, WEAK = 4;
    /** Cam position at which the series-parallel transition clunk happens. */
    static final int TRANSITION = SERIES;
    /** Last cam position (series + transition + parallel - 1 + weak field). */
    static final int TOP = SERIES + PARALLEL + WEAK;
    private static final double RATE = VvvfSynth.SAMPLE_RATE;
    private static final double FILTER = 1 - Math.exp(-1 / (RATE * .10));
    private static final double TEETH = 15, RATIO = 6.07, WHEEL = .86;

    private static final class Click {
        double age, amp, thumpHz, decay;
        boolean heavy;
        double lp, prev;
    }

    private final Random random;
    private final ArrayList<Click> clicks = new ArrayList<>();
    private double speed, amplitude, rough, dip, shaft, mesh, slot, noiseLp, fanLp, fanBand;
    private int pos;
    private boolean wasPowered;
    private double pending, pendingGap, runWait;
    private int rattle;
    private double rattleWait;
    int stepClicks, rattleClicks, transitions;

    public ResistanceControlSynth(long seed) {
        random = new Random(seed);
    }

    /** Cam position reached at the given speed in km/h. */
    static int position(double kmh) {
        if (kmh < 32) {
            return (int)(kmh * SERIES / 32);
        }
        if (kmh < 55) {
            return SERIES + (int)((kmh - 32) * PARALLEL / 23);
        }
        return Math.min(TOP, SERIES + PARALLEL + (int)((kmh - 55) * WEAK / 15));
    }

    private void click(boolean heavy, double amp) {
        var c = new Click();
        c.heavy = heavy;
        c.amp = amp * (.8 + .4 * random.nextDouble());
        c.thumpHz = (heavy ? 80 : 120) + 80 * random.nextDouble();
        c.decay = heavy ? .05 : .012 + .008 * random.nextDouble();
        clicks.add(c);
    }

    public void render(ByteBuffer pcm, int frames, VvvfSynth.Control control, double motorVolume) {
        if (frames < 0 || frames * 2 > pcm.remaining()) {
            throw new IllegalArgumentException("Not enough PCM space");
        }
        double volume = Double.isFinite(motorVolume) ? Math.clamp(motorVolume, 0, 1) : 0;
        double kmh = control.speedMps() * 3.6;
        boolean powering = control.powered() && !control.braking() && control.load() > 0;
        if (powering) {
            int target = position(kmh);
            if (target > pos) {
                pending = target - pos;
                pendingGap = pending;
            }
        } else if (wasPowered && pos > 0) {
            rattle = Math.min(pos, 10);
            rattleWait = 0;
            pos = 0;
            pending = 0;
        }
        wasPowered = powering;
        double load = powering ? .45 + .55 * control.load() : .18;
        // Motor and gear noise grow with speed; quiet at a standstill start, so the cam clicks stand out as they do on real cars.
        double target = control.speedMps() > .05 ? (.08 + .92 * Math.pow(Math.min(1, kmh / 90), .8)) * load * volume : 0;
        double roughTarget = powering ? 1 : .2;
        int start = pcm.position();
        for (int i = 0; i < frames; i++) {
            double dt = 1 / RATE;
            // steps: one at a time while following the speed, a quick run when catching up
            if (pending > 0) {
                runWait -= dt;
                if (runWait <= 0) {
                    pos++;
                    pending--;
                    stepClicks++;
                    if (pos == TRANSITION) {
                        click(true, 1.5);
                        dip = 1;
                        transitions++;
                    } else {
                        click(false, .7);
                    }
                    runWait = pendingGap > 2 ? .04 : 0;
                }
            }
            if (rattle > 0) {
                rattleWait -= dt;
                if (rattleWait <= 0) {
                    click(false, .35);
                    rattle--;
                    rattleClicks++;
                    rattleWait = .05;
                }
            }
            speed += (control.speedMps() - speed) * FILTER;
            amplitude += (target - amplitude) * FILTER;
            rough += (roughTarget - rough) * FILTER;
            dip = Math.max(0, dip - dt / .3);
            double shaftHz = speed * RATIO / (Math.PI * WHEEL);
            shaft = wrap(shaft + shaftHz / RATE);
            mesh = wrap(mesh + shaftHz * TEETH / RATE);
            slot = wrap(slot + shaftHz * 24 / RATE);
            noiseLp += (random.nextDouble() * 2 - 1 - noiseLp) * .25;
            double brush = noiseLp * (.5 + .5 * VvvfSynth.sine(slot)) * (.06 + .1 * rough);
            // Self-ventilated motor fan: broadband rush rising with the square of speed.
            fanLp += (random.nextDouble() * 2 - 1 - fanLp) * .08;
            fanBand += (fanLp - fanBand) * .02;
            double fan = (fanLp - fanBand) * .9 * Math.min(1, speed * speed / 625);
            double tone = fan + .10 * VvvfSynth.sine(shaft) + .08 * VvvfSynth.sine(2 * shaft)
                + (.22 + .08 * rough) * VvvfSynth.sine(mesh) * (1 + .1 * VvvfSynth.sine(shaft))
                + .08 * VvvfSynth.sine(2 * mesh) + brush;
            double out = tone * amplitude * (1 - .6 * dip);
            for (int k = clicks.size() - 1; k >= 0; k--) {
                var c = clicks.get(k);
                double env = Math.exp(-c.age / c.decay);
                if (env < 1e-3) {
                    clicks.remove(k);
                    continue;
                }
                double n = random.nextDouble() * 2 - 1;
                double hp = n - c.prev;
                c.prev = n;
                c.lp += (hp - c.lp) * .45;
                double thump = Math.sin(2 * Math.PI * c.thumpHz * c.age) * Math.exp(-c.age / (c.decay * 2));
                out += c.amp * volume * (.45 * env * c.lp + .3 * thump * (c.heavy ? 1.3 : .8));
                c.age += dt;
            }
            pcm.putShort(start + i * 2, (short)Math.round(Math.clamp(out, -.95, .95) * 32767));
        }
        pcm.position(start + frames * 2);
    }

    private static double wrap(double p) {
        return p - Math.floor(p);
    }
}
