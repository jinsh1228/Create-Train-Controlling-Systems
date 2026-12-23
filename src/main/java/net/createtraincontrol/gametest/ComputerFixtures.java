package net.createtraincontrol.gametest;

import net.createtraincontrol.computer.RackStructure;
import net.createtraincontrol.computer.ComputerFront;
import net.createtraincontrol.computer.ControlComputerEntity;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Control computers for tests: a complete server rack, and screens registered as the info link tool does. */
public final class ComputerFixtures {
    private ComputerFixtures() { }

    /**
     * A server rack with twelve clusters whose rear terminal is at {@code terminal} (relative): the rack stands two blocks wide to the
     * right of its front and three deep, with its front {@code front}. The owner is the placing player. The rack is switched on and
     * powered for this tick: a test that waits longer feeds it with {@link #power} or a CEE source, or it stops after an outage.
     * Returns the terminal's computer.
     */
    public static ControlComputerEntity rack(GameTestHelper h, BlockPos terminal, Direction front, Player owner) {
        var base = h.absolutePos(terminal).relative(front, 2);
        var level = h.getLevel();
        if (!RackStructure.placeCabinet(level, base, front, owner)) {
            throw new IllegalStateException("No room for the test rack at " + base);
        }
        for (int cluster = 0; cluster < RackStructure.CAPACITY; cluster++) {
            RackStructure.addCluster(level, base, front, owner, true);
        }
        var computer = (ControlComputerEntity) level.getBlockEntity(h.absolutePos(terminal));
        // A rack starts switched off; the fixture skips the front button and the boot screen.
        computer.bootNow();
        computer.setVoltageSquared(14400);
        computer.refreshRack();
        computer.setVoltageSquared(14400);
        // A rack without a GPU card drives no screens.
        computer.installGpuCard(net.createtraincontrol.registry.CTItems.GPU_CARD.get().getDefaultInstance());
        return computer;
    }

    /**
     * Feeds a rack every tick for {@code ticks} ticks. CEE solves a rack without wires as unpowered each tick, so this only holds the
     * supply until a real circuit ({@link #battery}) takes over, or for checks made in the same tick.
     */
    public static void power(GameTestHelper h, ControlComputerEntity computer, int ticks) {
        for (int tick = 0; tick <= ticks; tick++) {
            h.runAfterDelay(tick, () -> computer.setVoltageSquared(14400));
        }
    }

    /**
     * A 120 V creative battery at {@code relative}, wired to the blocks at {@code loads} (absolute) after {@code connectAt} ticks (at
     * least 25: the battery's device needs that long to appear). Call it when the test starts: delayed tasks cannot schedule more.
     */
    public static void battery(GameTestHelper h, BlockPos relative, int connectAt, BlockPos... loads) {
        var level = h.getLevel();
        var battery = h.absolutePos(relative);
        var type = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("electroenergetics", "creative_battery");
        level.setBlockAndUpdate(battery, net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(type).defaultBlockState());
        h.runAfterDelay(Math.max(25, connectAt), () -> {
            var source = com.george_vi.electroenergetics.devices.device.DevicesSavedData.load(level).getDevice(battery,
                com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice.class);
            source.voltage = 120;
            source.acFrequency = 0;
            var wires = com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData.load(level);
            for (var load : loads) {
                for (int node = 0; node < 2; node++) {
                    wires.connect(new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, battery),
                        new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, load),
                        com.george_vi.electroenergetics.CEEWireTypes.STANDARD.get());
                }
            }
        });
    }

    /** Registers a board with a computer, as the info link tool would after its checks. */
    public static void register(DisplayBoardBlockEntity board, ControlComputerEntity computer) {
        if (!board.registerWith(computer)) {
            throw new IllegalStateException("The test board could not be registered");
        }
    }

    /** Presses the power button on the front of a server rack whose front block is at {@code base} (absolute). */
    public static void pressRackButton(ServerPlayer player, BlockPos base, Direction front) {
        var right = front.getCounterClockWise();
        double u = (ComputerFront.RACK_BUTTON_LEFT + ComputerFront.RACK_BUTTON_RIGHT) / 2;
        double v = (ComputerFront.RACK_BUTTON_BOTTOM + ComputerFront.RACK_BUTTON_TOP) / 2;
        var hit = Vec3.atCenterOf(base).add(Vec3.atLowerCornerOf(right.getNormal()).scale((u - 8) / 16))
            .add(0, (v - 8) / 16, 0).add(Vec3.atLowerCornerOf(front.getNormal()).scale(.499));
        player.setPos(Vec3.atCenterOf(base).add(Vec3.atLowerCornerOf(front.getNormal()).scale(2)));
        player.gameMode.useItemOn(player, player.level(), ItemStack.EMPTY, InteractionHand.MAIN_HAND,
            new BlockHitResult(hit, front, base, false));
    }

    /** The front block of the rack whose rear terminal is at this absolute position. */
    public static BlockPos rackFront(BlockPos terminal, Direction front) {
        return terminal.relative(front, 2);
    }
}
