package net.createtraincontrol.train.sound;

public record DriveSoundState(int mode, int load, int supply) {
    public static final int OFF = 0;
    public static final int COAST = 1;
    public static final int TRACTION = 2;
    public static final int BRAKE = 3;
    public static final DriveSoundState SILENT = new DriveSoundState(OFF, 0, 0);

    public DriveSoundState {
        if (mode < OFF || mode > BRAKE || load < 0 || load > 32 || supply < 0 || supply > 32) {
            throw new IllegalArgumentException("Invalid traction sound state");
        }
    }

    public static DriveSoundState of(boolean available, boolean demand, double driveFraction, double supplyFraction) {
        return decode(code(available, demand, driveFraction, supplyFraction));
    }

    public static int code(boolean available, boolean demand, double driveFraction, double supplyFraction) {
        if (!available) {
            return 0;
        }
        int load = demand ? quantize(driveFraction) : 0;
        return (demand ? TRACTION : COAST) | load << 2 | quantize(supplyFraction) << 8;
    }

    public static int braking(double fraction) {
        return BRAKE | Math.max(1, quantize(fraction)) << 2 | 32 << 8;
    }

    public static DriveSoundState decode(int code) {
        return code == 0 ? SILENT : new DriveSoundState(code & 3, code >> 2 & 63, code >> 8 & 63);
    }

    private static int quantize(double value) {
        return Double.isFinite(value) ? (int)Math.round(Math.clamp(value, 0, 1) * 32) : 0;
    }
}
