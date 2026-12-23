package net.createtraincontrol.computer;

/**
 * The sounds of one running server rack and how loud each is, tick by tick: the start-up sound once when the rack starts, the fan
 * loop of the current {@link RackFan.Level}, a recorded run-up or run-down between two levels, and the shut-down sound when it stops.
 * Every join is a crossfade of {@link #FADE_TICKS} (0.75 s), like a fan that speeds up and slows down: the old loop fades out under
 * the start of the transition, the transition fades into the new loop at its end, the start-up sound into the idle fans, and the fans
 * out under the shut-down sound. The mix only holds numbers; the client plays them.
 */
public final class RackSoundMix {
    public enum Layer {
        STARTUP(160), IDLE(0), MEDIUM(0), HIGH(0), SHUTDOWN(110),
        IDLE_TO_MEDIUM(60), IDLE_TO_HIGH(80), MEDIUM_TO_IDLE(60), MEDIUM_TO_HIGH(60), HIGH_TO_IDLE(80), HIGH_TO_MEDIUM(60);

        /** The length of the recording in ticks; 0 for a loop. */
        public final int ticks;

        Layer(int ticks) {
            this.ticks = ticks;
        }

        public boolean loop() {
            return ticks == 0;
        }

        /** The fan loop of a level. */
        public static Layer of(RackFan.Level level) {
            return values()[1 + level.ordinal()];
        }

        /** The recording that runs the fans from one level to another. */
        public static Layer between(RackFan.Level from, RackFan.Level to) {
            return valueOf(from.name() + "_TO_" + to.name());
        }
    }

    /** A crossfade takes 0.75 s. */
    public static final int FADE_TICKS = 15;
    public static final int STARTUP_TICKS = Layer.STARTUP.ticks, SHUTDOWN_TICKS = Layer.SHUTDOWN.ticks;

    /** How far each layer has faded in, in ticks from 0 to {@link #FADE_TICKS}; whole ticks keep a finished fade exactly 0 or 1. */
    private final int[] fade = new int[Layer.values().length];
    private final boolean[] begun = new boolean[Layer.values().length];
    private boolean known, running;
    private int startupAge = -1, shutdownAge = -1;
    private RackFan.Level settled = RackFan.Level.IDLE;
    private RackFan.Level reaching;
    private Layer transition;
    private int transitionAge;

    /** Moves the mix one tick. A rack that is already running when it first comes into view starts at its level, without a start-up sound. */
    public void update(boolean runningNow, RackFan.Level wanted) {
        if (!known && runningNow) {
            settled = wanted;
        } else if (known && runningNow != running) {
            transition = null;
            settled = RackFan.Level.IDLE;
            if (runningNow) {
                startupAge = 0;
                shutdownAge = -1;
                begin(Layer.STARTUP);
            } else {
                shutdownAge = 0;
                startupAge = -1;
                begin(Layer.SHUTDOWN);
            }
        }
        known = true;
        running = runningNow;
        if (startupAge >= 0 && ++startupAge >= STARTUP_TICKS) {
            startupAge = -1;
        }
        if (shutdownAge >= 0 && ++shutdownAge >= SHUTDOWN_TICKS) {
            shutdownAge = -1;
        }
        boolean starting = startupAge >= 0 && startupAge < STARTUP_TICKS - FADE_TICKS;
        if (transition != null && ++transitionAge >= transition.ticks) {
            settled = reaching;
            transition = null;
        }
        if (running && transition == null && startupAge < 0 && wanted != settled) {
            reaching = wanted;
            transition = Layer.between(settled, wanted);
            transitionAge = 0;
            begun[transition.ordinal()] = true;
        }
        // The loop to hear: the settled level, or the level a transition is about to reach once it is into its last fade.
        RackFan.Level heard = transition == null ? settled : transitionAge >= transition.ticks - FADE_TICKS ? reaching : null;
        for (var layer : Layer.values()) {
            boolean audible;
            if (layer == Layer.SHUTDOWN) {
                audible = !running && shutdownAge >= 0 && shutdownAge < SHUTDOWN_TICKS - FADE_TICKS;
            } else if (layer == Layer.STARTUP) {
                audible = running && starting;
            } else if (layer.loop()) {
                audible = running && !starting && heard != null && layer == Layer.of(heard);
            } else {
                audible = running && layer == transition && transitionAge < transition.ticks - FADE_TICKS;
            }
            approach(layer, audible);
        }
    }

    private void begin(Layer layer) {
        fade[layer.ordinal()] = FADE_TICKS;
        begun[layer.ordinal()] = true;
    }

    private void approach(Layer layer, boolean audible) {
        int i = layer.ordinal();
        fade[i] = audible ? Math.min(FADE_TICKS, fade[i] + 1) : Math.max(0, fade[i] - 1);
    }

    /** The share of full loudness, 0 to 1, as the crossfade has it; two layers that fade against each other add up to 1. */
    public float share(Layer layer) {
        return fade[layer.ordinal()] / (float) FADE_TICKS;
    }

    /** The loudness to play the layer at: equal power, so a crossfade keeps the same level through the middle. */
    public float volume(Layer layer) {
        return (float) Math.sin(share(layer) * Math.PI / 2);
    }

    /** True once after a recording (start-up, shut-down or a transition) was triggered, for the client to start playing it. */
    public boolean takeBegin(Layer layer) {
        boolean was = begun[layer.ordinal()];
        begun[layer.ordinal()] = false;
        return was;
    }
}
