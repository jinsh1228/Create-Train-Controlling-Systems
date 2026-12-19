package net.createtraincontrol.train;

/**
 * The air system of one train: the main reservoir (MR) shared by every carriage, the brake cylinders (BC), and the
 * regenerative/air split of a brake demand. Reference: the electric-command air brake with regeneration of JR East
 * E233/E235. Pressures are kPa; brake rates are km/h/s, where 1 km/h/s of air braking is 100 kPa of BC. Game values.
 *
 * Plain state and arithmetic, no Minecraft calls. {@link #blend} runs on the thread that moves the train, which Create
 * Threaded Trains may move off the server tick; {@link #tick} runs on the server tick. Both are synchronized.
 */
public final class TrainAir {
    public static final double FULL = 880;
    public static final double COMPRESSOR_START = 780;
    /** MR below this cuts traction; it is restored at RESTORE. */
    public static final double CUT = 640;
    public static final double RESTORE = 690;
    /** BC can only be filled to what MR exceeds this by. */
    public static final double RESERVE = 150;
    public static final double KPA_PER_KMHS = 100;
    public static final double SERVICE_CAP = 4.0;
    public static final double EMERGENCY_CAP = 4.5;
    /** Per carriage, m^3. */
    public static final double MR_VOLUME = .20;
    public static final double BC_VOLUME = .012;
    /** kPa*m^3/s: air springs and doors, per carriage; one compressor's free air delivery. */
    public static final double LEAK = .005;
    public static final double PUMP = 2.7;
    public static final double COMPRESSOR_WATTS = 11_000;

    private double mainReservoir = FULL;
    private double brakeCylinder;
    private boolean compressorRunning;
    private boolean powerCut;
    private int compressors;
    private double targetKpa;
    private long blendTick = Long.MIN_VALUE / 2;
    private double regenShare;

    /** Regen capacity in km/h/s: the lesser of 5.0 and the rated power over the weight and speed, fading out below 2 m/s. */
    public static double regenCapacity(double ratedWatts, double kilograms, double metresPerSecond) {
        double v = Math.abs(metresPerSecond);
        if (!(v > 0) || !(kilograms > 0) || !(ratedWatts > 0)) {
            return 0;
        }
        return Math.min(MasconNotch.SERVICE_MAX, ratedWatts / (kilograms * v) * 3.6) * Math.clamp(v / 2, 0, 1);
    }

    /**
     * Splits a demand into regeneration first and air for the rest, as far as the main reservoir lets BC rise.
     * Records the BC target and the regen share for {@link #tick}; returns the achieved nominal rate in km/h/s.
     */
    public synchronized double blend(double demandKmhs, boolean emergency, double regenKmhs, long now) {
        double demand = Math.max(0, demandKmhs);
        double regen = emergency ? 0 : Math.clamp(regenKmhs, 0, demand);
        double air = Math.min(Math.min(demand - regen, emergency ? EMERGENCY_CAP : SERVICE_CAP), attainable() / KPA_PER_KMHS);
        targetKpa = air * KPA_PER_KMHS;
        regenShare = regen + air > 0 ? regen / (regen + air) : 0;
        blendTick = now;
        return regen + air;
    }

    private double attainable() {
        return Math.max(0, mainReservoir - RESERVE);
    }

    /** Server tick: BC follows its target, MR is spent, leaks and is refilled by the governed compressors. */
    public synchronized void tick(double seconds, int cars, int compressors, boolean powered, long now) {
        cars = Math.max(1, cars);
        this.compressors = Math.max(0, compressors);
        // A driver easing the brake near a stop renews the demand every other tick; that is still one application, not a new one
        // each time (each renewal after a lapse spends the cylinder volume from the reservoir again).
        if (now - blendTick > 2) {
            targetKpa = 0;
        }
        double bc = Math.min(targetKpa, attainable());
        double rise = Math.max(0, bc - brakeCylinder);
        brakeCylinder = bc;
        double pumped = 0;
        if (compressorRunning && (!powered || this.compressors == 0 || mainReservoir >= FULL)) {
            compressorRunning = false;
        } else if (!compressorRunning && powered && this.compressors > 0 && mainReservoir < COMPRESSOR_START) {
            compressorRunning = true;
        }
        if (compressorRunning) {
            pumped = PUMP * this.compressors * seconds / (MR_VOLUME * cars);
        }
        double spent = rise * BC_VOLUME / MR_VOLUME + LEAK * seconds / MR_VOLUME;
        mainReservoir = Math.clamp(mainReservoir + pumped - spent, 0, FULL);
        if (mainReservoir >= FULL) {
            compressorRunning = false;
        }
        if (mainReservoir < CUT) {
            powerCut = true;
        } else if (mainReservoir >= RESTORE) {
            powerCut = false;
        }
    }

    public synchronized double mainReservoir() {
        return mainReservoir;
    }

    public synchronized void mainReservoir(double kpa) {
        mainReservoir = Double.isFinite(kpa) ? Math.clamp(kpa, 0, FULL) : FULL;
        powerCut = mainReservoir < RESTORE && powerCut || mainReservoir < CUT;
    }

    public synchronized double brakeCylinder() {
        return brakeCylinder;
    }

    public synchronized double regenShare() {
        return regenShare;
    }

    public synchronized boolean compressorRunning() {
        return compressorRunning;
    }

    /** Watts the running compressors draw from the train's electric supply. */
    public synchronized double compressorWatts() {
        return compressorRunning ? compressors * COMPRESSOR_WATTS : 0;
    }

    /** Whether low MR has cut the traction, electric and diesel alike. */
    public synchronized boolean powerCut() {
        return powerCut;
    }
}
