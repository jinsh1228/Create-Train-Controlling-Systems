package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.util.List;

import net.createfrontier.CreateFrontier;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.TrainAssembly;
import net.createtraincontrol.train.TrainPerformance;
import net.createtraincontrol.train.TrainTraction;
import net.createtraincontrol.train.UnderfloorKind;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Traction controllers built from the power semiconductors: tiers, mixed controllers and the resistance controller. */
@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class TractionControllerGameTests {
    @GameTest(template = "test_empty")
    public static void threeTiersCaptureDifferentPowerEfficiencyAndPersistentPerformance(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        double previousPower = 0, previousSpeed = 0, previousAcceleration = 0, previousEfficiency = 0;
        for (var block : List.of(CTBlocks.UNDERFLOOR_GTO, CTBlocks.UNDERFLOOR_IGBT, CTBlocks.UNDERFLOOR_SIC)) {
            var rig = TrainTractionGameTests.rig(h, 1, block.get().defaultBlockState(), motor, motor);
            TrainTraction.update(h.getLevel(), rig.train());
            var state = TrainTraction.state(rig.train());
            var fixedMass = TrainPerformance.assemble(100_000, state.ratedElectric);
            h.assertTrue(state.ratedElectric > previousPower && state.efficiency > previousEfficiency
                && fixedMass.nominalSpeed() > previousSpeed && fixedMass.accelerationAt(state.ratedElectric, .7) > previousAcceleration,
                "At equal mass, the next tier has higher power, speed, mid-speed acceleration and efficiency");
            previousPower = state.ratedElectric;
            previousEfficiency = state.efficiency;
            previousSpeed = fixedMass.nominalSpeed();
            previousAcceleration = fixedMass.accelerationAt(state.ratedElectric, .7);
            var restored = TrainAssembly.load(state.assembly.save());
            h.assertTrue(restored.ratedElectric() == state.ratedElectric && restored.efficiency() == state.efficiency
                && restored.performance().nominalSpeed() == state.assembly.performance().nominalSpeed(), "Saved assembly keeps exact rating and tables");
            if (block == CTBlocks.UNDERFLOOR_SIC) {
                h.assertTrue(restored.cars().getFirst().sic() == 1 && state.ownVvvf, "SiC count and sound are captured");
            }
        }
        var mixed = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState(), CTBlocks.UNDERFLOOR_SIC.get().defaultBlockState(), motor, motor, motor);
        TrainTraction.update(h.getLevel(), mixed.train());
        var state = TrainTraction.state(mixed.train());
        double expectedInput = UnderfloorKind.GTO.watts / UnderfloorKind.GTO.efficiency + UnderfloorKind.SIC.watts / UnderfloorKind.SIC.efficiency;
        h.assertTrue(state.ratedElectric == 1_300_000 && Math.abs(state.efficiency - 1_300_000 / expectedInput) < 1e-12,
            "Mixed controllers conserve summed rated input using power-weighted losses");
        var old = state.assembly.save();
        var counts = old.getList("Cars", 10).getCompound(0);
        counts.putIntArray("Equipment", new int[] {0, 0, 3, 1, 0});
        var legacy = TrainAssembly.load(old);
        h.assertTrue(legacy.cars().getFirst().sic() == 0 && legacy.ratedElectric() == state.ratedElectric,
            "Five-count legacy data loads without recalculating stored ratings or tables");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void resistanceControllerHalfEfficientWithoutRegeneration(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_RESISTOR.get().defaultBlockState(), motor, motor);
        TrainTraction.update(h.getLevel(), rig.train());
        var state = TrainTraction.state(rig.train());
        h.assertTrue(state.ratedElectric == 300_000 && Math.abs(state.efficiency - .5) < 1e-12 && state.assembly.regenShare() == 0,
            "A resistance controller gives 300 kW at 50 percent and no regeneration");
        var restored = TrainAssembly.load(state.assembly.save());
        h.assertTrue(restored.cars().getFirst().resistors() == 1 && restored.regenShare() == 0
            && restored.ratedElectric() == state.ratedElectric, "The resistor count survives a save with nine equipment entries");
        var mixed = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_RESISTOR.get().defaultBlockState(), CTBlocks.UNDERFLOOR_GTO.get().defaultBlockState(), motor, motor);
        TrainTraction.update(h.getLevel(), mixed.train());
        h.assertTrue(Math.abs(TrainTraction.state(mixed.train()).assembly.regenShare() - .5) < 1e-12, "Equal resistor and inverter ratings regenerate half");
        h.succeed();
    }
}
