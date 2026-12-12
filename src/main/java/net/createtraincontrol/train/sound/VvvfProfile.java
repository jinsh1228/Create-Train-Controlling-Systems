package net.createtraincontrol.train.sound;

import java.util.List;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Sound-only parameters; these are generic examples, not measured manufacturer data. */
public record VvvfProfile(double hzPerMps, double slipHz, double attackSeconds, double releaseSeconds,
    double slewHzPerSecond, double gain, double motorGain, double carrierGain, double sidebandGain,
    double hysteresisHz, double startHz, double carrierJitterHz, List<Band> bands, int pwmLevels,
    List<Band> brakingBands, boolean voltageCompensation, double carrierResponseSeconds) {
    public VvvfProfile(double hzPerMps, double slipHz, double attackSeconds, double releaseSeconds,
        double slewHzPerSecond, double gain, double motorGain, double carrierGain, double sidebandGain,
        double hysteresisHz, double startHz, double carrierJitterHz, List<Band> bands, int pwmLevels) {
        this(hzPerMps, slipHz, attackSeconds, releaseSeconds, slewHzPerSecond, gain, motorGain, carrierGain,
            sidebandGain, hysteresisHz, startHz, carrierJitterHz, bands, pwmLevels, bands, false, .045);
    }
    public VvvfProfile(double hzPerMps, double slipHz, double attackSeconds, double releaseSeconds,
        double slewHzPerSecond, double gain, double motorGain, double carrierGain, double sidebandGain,
        double hysteresisHz, double startHz, double carrierJitterHz, List<Band> bands) {
        this(hzPerMps, slipHz, attackSeconds, releaseSeconds, slewHzPerSecond, gain, motorGain,
            carrierGain, sidebandGain, hysteresisHz, startHz, carrierJitterHz, bands, 2);
    }

    /** dipolar is the VVVF-Simulator three-level carrier amplitude; -1 keeps unipolar (0.5). */
    public record Band(double fromHz, double carrierHz, double slope, int pulses, double modulation, double modulationSlope,
        double dipolar) {
        public Band(double fromHz, double carrierHz, double slope, int pulses) {
            this(fromHz, carrierHz, slope, pulses, -1, 0);
        }
        public Band(double fromHz, double carrierHz, double slope, int pulses, double modulation, double modulationSlope) {
            this(fromHz, carrierHz, slope, pulses, modulation, modulationSlope, -1);
        }
        public Band {
            range(fromHz, 0, 500);
            range(carrierHz, 20, 9000);
            range(slope, -200, 200);
            if (dipolar != -1) {
                range(dipolar, .25, 2);
            }
            if (modulation != -1) {
                range(modulation, 0, 1.5);
            }
            range(modulationSlope, -1, 1);
            if (pulses != 0 && (pulses < 1 || pulses > 63 || pulses % 2 == 0)) {
                throw new IllegalArgumentException("Synchronous pulse count must be odd, from 1 to 63");
            }
        }

        public double modulationAt(double frequency, double fallback) {
            return modulation < 0 ? fallback : Math.clamp(modulation + modulationSlope * (frequency - fromHz), 0, 1.5);
        }

        public double carrier(double frequency) {
            return Math.clamp(pulses == 0 ? carrierHz + slope * (frequency - fromHz) : pulses * frequency, 20, 9000);
        }
    }

    public static final VvvfProfile GTO = new VvvfProfile(3.4, 1.5, .06, .16, 100, .5, .24, .22, .85, .8, 0, 4,
        List.of(new Band(0, 480, 4, 0), new Band(20, 480, 0, 15), new Band(40, 480, 0, 9), new Band(70, 480, 0, 3)));
    public static final VvvfProfile IGBT = new VvvfProfile(3.4, 1, .04, .10, 140, .5, .18, .1, 1, .8, 0, 18,
        List.of(new Band(0, 1800, 9, 0), new Band(30, 1800, 0, 27), new Band(55, 1800, 0, 15),
            new Band(85, 1800, 0, 9), new Band(120, 1800, 0, 3)), 3);

    public static final VvvfProfile SIC = new VvvfProfile(4.266, .7, .03, .08, 180, .4, .14, .04, .6, .8, .65, 28,
        List.of(new Band(0, 1200, 0, 0), new Band(39, 1200, 0, 27)));

    public VvvfProfile {
        range(hzPerMps, .1, 20);
        range(slipHz, 0, 20);
        range(attackSeconds, .01, 2);
        range(releaseSeconds, .01, .25);
        range(slewHzPerSecond, 1, 1000);
        range(gain, 0, .9);
        range(motorGain, 0, 1);
        range(carrierGain, 0, 1);
        range(sidebandGain, 0, 1);
        range(hysteresisHz, 0, 5);
        range(startHz, 0, 20);
        range(carrierJitterHz, 0, 500);
        if (pwmLevels != 2 && pwmLevels != 3) {
            throw new IllegalArgumentException("PWM level count must be 2 or 3");
        }
        bands = checkedBands(bands);
        brakingBands = checkedBands(brakingBands);
        range(carrierResponseSeconds, .001, .2);
    }

    private static List<Band> checkedBands(List<Band> bands) {
        if (bands == null || bands.isEmpty() || bands.size() > 24 || bands.getFirst().fromHz() != 0) {
            throw new IllegalArgumentException("A profile needs 1 to 24 ordered bands starting at zero");
        }
        bands = List.copyOf(bands);
        for (int i = 1; i < bands.size(); i++) {
            if (bands.get(i).fromHz() <= bands.get(i - 1).fromHz()) {
                throw new IllegalArgumentException("Band thresholds must increase");
            }
        }
        return bands;
    }

    public List<Band> bands(boolean braking) {
        return braking ? brakingBands : bands;
    }

    public double selectionFrequency(double frequency, double supplyRatio) {
        return voltageCompensation ? frequency / Math.max(.5, supplyRatio) : frequency;
    }

    public static VvvfProfile read(JsonElement json) {
        JsonObject object = json.getAsJsonObject();
        double format = object.get("format").getAsDouble();
        if ((format != 1 && format != 2) || !java.util.Set.of("three_phase_pwm", "spectral_pwm").contains(object.get("model").getAsString())) {
            throw new IllegalArgumentException("Unsupported CFS sound profile format");
        }
        var bands = readBands(object, "bands");
        return new VvvfProfile(value(object, "hz_per_mps"), value(object, "slip_hz"), value(object, "attack_seconds"),
            value(object, "release_seconds"), value(object, "slew_hz_per_second"), value(object, "gain"),
            value(object, "motor_gain"), value(object, "carrier_gain"), value(object, "sideband_gain"),
            value(object, "hysteresis_hz"), optional(object, "start_hz", 0), optional(object, "carrier_jitter_hz", 0),
            bands, whole(object, "pwm_levels", 2), object.has("braking_bands") ? readBands(object, "braking_bands") : bands,
            object.has("voltage_compensation") && object.get("voltage_compensation").getAsBoolean(),
            optional(object, "carrier_response_seconds", .045));
    }

    private static List<Band> readBands(JsonObject object, String name) {
        var bands = new java.util.ArrayList<Band>();
        var source = object.getAsJsonArray(name);
        if (source == null || source.size() < 1 || source.size() > 24) {
            throw new IllegalArgumentException("Invalid number of VVVF bands");
        }
        for (var element : source) {
            var band = element.getAsJsonObject();
            double pulses = band.get("pulses").getAsDouble();
            if (pulses != Math.rint(pulses)) {
                throw new IllegalArgumentException("Pulse count must be an integer");
            }
            bands.add(new Band(value(band, "from_hz"), value(band, "carrier_hz"), value(band, "slope"), (int)pulses,
                optional(band, "modulation", -1), optional(band, "modulation_slope", 0), optional(band, "dipolar", -1)));
        }
        return bands;
    }

    private static int whole(JsonObject object, String name, int fallback) {
        double value = optional(object, name, fallback);
        if (value != Math.rint(value) || value < 2 || value > 3) {
            throw new IllegalArgumentException("Invalid PWM level count");
        }
        return (int)value;
    }

    private static double optional(JsonObject object, String name, double fallback) {
        return object.has(name) ? value(object, name) : fallback;
    }

    private static double value(JsonObject object, String name) {
        return object.get(name).getAsDouble();
    }

    private static void range(double value, double minimum, double maximum) {
        if (!Double.isFinite(value) || value < minimum || value > maximum) {
            throw new IllegalArgumentException("Invalid sound parameter: " + value);
        }
    }
}
