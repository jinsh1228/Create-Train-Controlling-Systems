package net.createtraincontrol.train.sound;

import java.util.List;
import net.createtraincontrol.train.UnderfloorKind;

/** Only profiles with reviewed control evidence are selectable. Generic sounds remain the default. */
public final class VvvfVariants {
    public static final String TOYO_2100 = "toyo_igbt";
    public static final String MITSUBISHI_E233 = "mitsubishi_igbt_2level";
    public static final String MITSUBISHI_E231 = "mitsubishi_igbt_3level";
    public static final String TOSHIBA_313 = "toshiba_igbt";
    public static final String SIEMENS_GTO_1000 = "siemens_gto";
    /** 0.3.53 control-table sound (shared PWM synthesizer); SIEMENS_GTO_1000 uses the dedicated V23 synthesizer. */
    public static final String SIEMENS_GTO_1000_TABLE = "siemens_gto_table";
    public static final String MITSUBISHI_209 = "mitsubishi_gto";
    public static final String SIEMENS_IGBT_1000 = "siemens_igbt";
    public static final String HITACHI_E231 = "hitachi_igbt";
    public static final String TOYO_GTO_1500 = "toyo_gto";
    public static final String MITSUBISHI_E235_MT79 = "mitsubishi_sic";
    public static final String HITACHI_GTO = "hitachi_gto";
    public static final String RESISTANCE = "resistance";
    public static final List<String> GTO = List.of("gto", TOYO_GTO_1500, SIEMENS_GTO_1000, SIEMENS_GTO_1000_TABLE, MITSUBISHI_209,
        HITACHI_GTO);
    public static final List<String> IGBT = List.of("igbt", TOYO_2100, MITSUBISHI_E233, MITSUBISHI_E231, TOSHIBA_313,
        SIEMENS_IGBT_1000, HITACHI_E231);
    public static final List<String> SIC = List.of("sic", MITSUBISHI_E235_MT79);
    public static final List<String> ALL = List.of("gto", "igbt", "sic", TOYO_2100, MITSUBISHI_E233,
        MITSUBISHI_E235_MT79, TOYO_GTO_1500, MITSUBISHI_E231, TOSHIBA_313, SIEMENS_GTO_1000, SIEMENS_GTO_1000_TABLE, MITSUBISHI_209,
        SIEMENS_IGBT_1000, HITACHI_E231, HITACHI_GTO, RESISTANCE);
    /** IDs before 0.3.55 named the train as well; saved blocks, items and trains keep their selection. */
    private static final java.util.Map<String, String> LEGACY = java.util.Map.ofEntries(
        java.util.Map.entry("toyo_igbt_keikyu_2100_updated", TOYO_2100),
        java.util.Map.entry("mitsubishi_igbt_e233_1000", MITSUBISHI_E233),
        java.util.Map.entry("mitsubishi_igbt_e231_0_original", MITSUBISHI_E231),
        java.util.Map.entry("toshiba_igbt_313_early", TOSHIBA_313),
        java.util.Map.entry("siemens_gto_keikyu_1000_original", SIEMENS_GTO_1000),
        java.util.Map.entry("siemens_gto_keikyu_1000_table", SIEMENS_GTO_1000_TABLE),
        java.util.Map.entry("mitsubishi_gto_209_original", MITSUBISHI_209),
        java.util.Map.entry("siemens_igbt_keikyu_1000_original", SIEMENS_IGBT_1000),
        java.util.Map.entry("hitachi_igbt_e231_1000_original", HITACHI_E231),
        java.util.Map.entry("toyo_gto_keikyu_1500_120kw", TOYO_GTO_1500),
        java.util.Map.entry("mitsubishi_sic_e235_0_mt79", MITSUBISHI_E235_MT79));

    /** Maps a saved ID from an older version to its current name. */
    public static String canonical(String id) {
        return LEGACY.getOrDefault(id, id);
    }

    private VvvfVariants() { }

    public static List<String> choices(UnderfloorKind kind) {
        return switch (kind) {
            case GTO -> GTO;
            case IGBT -> IGBT;
            case SIC -> SIC;
            case COMPRESSOR -> BrakeReleaseSounds.ALL;
            default -> List.of();
        };
    }

    public static String normalize(UnderfloorKind kind, String id) {
        var choices = choices(kind);
        id = canonical(id);
        return choices.isEmpty() ? "" : choices.contains(id) ? id : choices.getFirst();
    }

    public static String generation(String id) {
        return RESISTANCE.equals(id) ? RESISTANCE : SIC.contains(id) ? "sic" : IGBT.contains(id) ? "igbt" : GTO.contains(id) ? "gto" : "";
    }

    public static String defaultFor(int gto, int igbt, int sic) {
        return sic > 0 ? "sic" : igbt > 0 ? "igbt" : gto > 0 ? "gto" : "";
    }

    public static String choose(String first, String second) {
        int a = priority(first), b = priority(second);
        return b > a || a == b && !second.isEmpty() && second.compareTo(first) < 0 ? second : first;
    }

    private static int priority(String id) {
        return switch (generation(id)) {
            case "sic" -> id.equals("sic") ? 300 : 301;
            case "igbt" -> id.equals("igbt") ? 200 : 201;
            case "gto" -> id.equals("gto") ? 100 : 101;
            case "resistance" -> 1;
            default -> 0;
        };
    }
}
