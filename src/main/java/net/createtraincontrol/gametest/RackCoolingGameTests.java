package net.createtraincontrol.gametest;

import java.util.UUID;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.computer.ControlComputerEntity;
import net.createtraincontrol.computer.RackCooling;
import net.createtraincontrol.computer.RackCoolingPorts;
import net.createtraincontrol.computer.RackStructure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Water cooling of server racks : the CEE draw heats the rack and only cooling water takes the
 * heat away.
 */
@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RackCoolingGameTests {
    private static final BlockPos TERMINAL = new BlockPos(16, 2, 14);

    private RackCoolingGameTests() { }

    private static ServerPlayer player(GameTestHelper h, String name) {
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(h.getLevel(),
            new com.mojang.authlib.GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        return player;
    }

    private static IFluidHandler port(GameTestHelper h, ControlComputerEntity rack, boolean inlet, Direction face) {
        return h.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
            RackCoolingPorts.portPos(rack.getBlockPos(), Direction.SOUTH, inlet), face);
    }

    @GameTest(template = "test_computer", timeoutTicks = 220)
    public static void aRackWithoutCoolingWaterOnlyHeatsUp(GameTestHelper h) {
        var owner = player(h, "HeatOwner");
        var rack = ComputerFixtures.rack(h, TERMINAL, Direction.SOUTH, owner);
        ComputerFixtures.battery(h, new BlockPos(18, 2, 12), 25, rack.getBlockPos());
        ComputerFixtures.power(h, rack, 40);
        var rear = Direction.NORTH;
        h.assertTrue(port(h, rack, true, rear) != null && port(h, rack, false, rear) != null
                && port(h, rack, true, Direction.UP) == null && port(h, rack, true, Direction.SOUTH) == null,
            "The ports are on the rear face of the rear right column");
        h.assertTrue(port(h, rack, true, rear).fill(new FluidStack(Fluids.LAVA, 100), FluidAction.SIMULATE) == 0
                && port(h, rack, false, rear).fill(new FluidStack(Fluids.WATER, 100), FluidAction.SIMULATE) == 0
                && port(h, rack, true, rear).drain(100, FluidAction.SIMULATE).isEmpty(),
            "The inlet takes only water and gives nothing; the outlet takes nothing");
        double[] start = new double[2];
        h.runAfterDelay(60, () -> {
            start[0] = rack.cooling().kelvin();
            start[1] = rack.inputWatts();
        });
        h.runAfterDelay(160, () -> {
            double rise = rack.cooling().kelvin() - start[0];
            double expected = start[1] * 100 / 20 / RackCooling.HEAT_CAPACITY;
            h.assertTrue(start[1] > 400 && rack.powered() && Math.abs(rise - expected) < expected * .15,
                "Every watt heats the rack: " + start[1] + " W for 5 s gives " + expected + " K, measured " + rise);
            h.assertTrue(rack.changePower(owner, false), "The owner shuts the rack down");
        });
        // CEE takes a tick to see the load gone; from then on nothing changes the temperature.
        h.runAfterDelay(170, () -> start[0] = rack.cooling().kelvin());
        h.runAfterDelay(200, () -> {
            h.assertTrue(Math.abs(rack.cooling().kelvin() - start[0]) < 1e-9,
                "Without cooling water a stopped rack keeps its heat: " + start[0] + " → " + rack.cooling().kelvin());
            h.succeed();
        });
    }

    @GameTest(template = "test_computer", timeoutTicks = 180)
    public static void coolingWaterCarriesTheHeatAwayUntilTheOutletIsFull(GameTestHelper h) {
        var owner = player(h, "WaterOwner");
        var rack = ComputerFixtures.rack(h, TERMINAL, Direction.SOUTH, owner);
        // An unwired rack draws nothing after the first tick: only the water changes its temperature.
        h.runAfterDelay(2, () -> {
            rack.cooling().setCelsius(60);
            h.assertTrue(port(h, rack, true, Direction.NORTH).fill(new FluidStack(Fluids.WATER, 1000), FluidAction.EXECUTE) == 1000,
                "The inlet takes a bucket");
        });
        h.runAfterDelay(70, () -> {
            int passed = 1000 - rack.cooling().water.getFluidAmount();
            int exchanges = passed / RackCooling.FLOW;
            double expected = 333.15;
            for (int i = 0; i < exchanges; i++) {
                expected -= RackCooling.FLOW * RackCooling.JOULES_PER_MB_KELVIN * (expected - 293.15) / RackCooling.HEAT_CAPACITY;
            }
            h.assertTrue(exchanges >= 3 && passed % RackCooling.FLOW == 0 && Math.abs(rack.cooling().kelvin() - expected) < 1e-6,
                RackCooling.FLOW + " mB a second each take 4.18 J/(mB·K) away: " + exchanges + " exchanges, expected " + expected
                    + " K, measured " + rack.cooling().kelvin());
            var out = port(h, rack, false, Direction.NORTH).drain(1000, FluidAction.SIMULATE);
            h.assertTrue(out.getAmount() == passed && out.is(Fluids.WATER), "The same amount of water leaves by the outlet: " + out.getAmount() + " mB");
            // A full outlet stops the flow: no water passes and the rack keeps its heat.
            rack.cooling().warm.fill(new FluidStack(Fluids.WATER, 1000), FluidAction.EXECUTE);
        });
        double[] held = new double[2];
        h.runAfterDelay(75, () -> {
            h.assertTrue(rack.cooling().warm.getFluidAmount() == RackCooling.TANK, "The outlet is full");
            held[0] = rack.cooling().kelvin();
            held[1] = rack.cooling().water.getFluidAmount();
        });
        h.runAfterDelay(130, () -> {
            h.assertTrue(rack.cooling().water.getFluidAmount() == (int) held[1] && Math.abs(rack.cooling().kelvin() - held[0]) < 1e-9,
                "With the outlet full no water passes: " + held[1] + " → " + rack.cooling().water.getFluidAmount());
            h.succeed();
        });
    }

    /** The temperature a rack drawing {@code watts} settles at on cooling water of {@code inlet}, after {@code ticks}. */
    private static double settle(double watts, FluidStack inlet, int ticks) {
        var cooling = new RackCooling();
        for (int tick = 0; tick < ticks; tick++) {
            if (cooling.water.getFluidAmount() < RackCooling.TANK / 2) {
                cooling.water.fill(inlet.copy(), FluidAction.EXECUTE);
            }
            cooling.warm.drain(RackCooling.TANK, FluidAction.EXECUTE);
            cooling.tick(watts);
        }
        return cooling.celsius();
    }

    @GameTest(template = "test_computer")
    public static void fullCoolingFlowHoldsAFullRackWellUnderItsLimit(GameTestHelper h) {
        double watts = ControlComputerEntity.WATTS * RackStructure.CAPACITY + 40;
        double settled = settle(watts, new FluidStack(Fluids.WATER, RackCooling.TANK), 40000);
        double expected = 20 + watts / (RackCooling.FLOW * RackCooling.JOULES_PER_MB_KELVIN);
        // Read just after a second's exchange the rack sits one second's heating (W / heat capacity) under the peak.
        h.assertTrue(Math.abs(settled - expected) < 1 + watts / RackCooling.HEAT_CAPACITY && settled < RackCooling.SLOW_CELSIUS,
            "A rack settles where the water takes its draw away: " + watts + " W → " + expected + " °C, settled at " + settled);
        h.succeed();
    }
}
