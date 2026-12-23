package net.createtraincontrol.gametest;

import java.util.List;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllDisplaySources;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlock;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlockEntity;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.computer.RackStructure;
import net.createtraincontrol.displayboard.BoardMedia;
import net.createtraincontrol.displayboard.BoardStructure;
import net.createtraincontrol.displayboard.ComputerApp;
import net.createtraincontrol.displayboard.DisplayBoardBlock;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.createtraincontrol.displayboard.MediaUrlPayload;
import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTItems;
import net.createtraincontrol.computer.ControlComputerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DisplayBoardGameTests {
    private static final BlockPos BASE = new BlockPos(5, 2, 4);

    @GameTest(template = "test_empty")
    public static void clustersOnlyGoIntoServerRacks(GameTestHelper h) {
        var level = h.getLevel();
        var base = h.absolutePos(new BlockPos(3, 2, 3));
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        level.setBlockAndUpdate(base.below(), Blocks.STONE.defaultBlockState());
        var trays = new ItemStack(CTItems.CPU_CLUSTER.get(), 2);
        install(player, base.below(), trays);
        h.assertTrue(trays.getCount() == 2 && level.getBlockState(base).isAir(),
            "A cluster is not placed as a block of its own");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void serverRackAcceptsTwelveClustersAndReturnsThemOnce(GameTestHelper h) {
        var level = h.getLevel();
        var base = h.absolutePos(new BlockPos(3, 2, 3));
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        player.setYRot(0);
        var front = Direction.NORTH;
        var terminal = RackStructure.cell(base, front, 0, RackStructure.REAR_TERMINAL);
        var blocked = RackStructure.cell(base, front, 2, 5);
        level.setBlockAndUpdate(base.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(blocked, Blocks.STONE.defaultBlockState());
        var rack = new ItemStack(CTBlocks.SERVER_RACK.asItem());
        install(player, base.below(), rack);
        h.assertTrue(rack.getCount() == 1 && level.getBlockState(base).isAir(), "An obstruction preserves the rack item and leaves the footprint untouched");
        level.removeBlock(blocked, false);
        install(player, base.below(), rack);
        h.assertTrue(rack.isEmpty() && RackStructure.installed(level, base, front, true) == 0
                && level.getBlockState(blocked).getValue(RackStructure.CABINET), "An empty rack occupies the complete three-block-high footprint");
        var computer = (ControlComputerEntity) level.getBlockEntity(terminal);
        h.assertTrue(computer != null && !(level.getBlockEntity(base) instanceof ControlComputerEntity)
                && CTBlocks.SERVER_RACK.get().getNodePosition(level, terminal, computer.getBlockState(), 0).z == 1,
            "The computer and its electrical terminals are on the rear-facing side");
        var clusters = new ItemStack(CTItems.CPU_CLUSTER.get(), 13);
        for (int slot = 0; slot < 11; slot++) {
            install(player, base, clusters);
        }
        computer.setVoltageSquared(14400);
        h.assertTrue(!computer.powered() && clusters.getCount() == 2, "An eleven-cluster rack stays offline");
        install(player, base, clusters);
        install(player, base, clusters);
        computer.setVoltageSquared(14400);
        h.assertTrue(clusters.getCount() == 1 && !computer.powerRequested() && !computer.powered(),
            "Twelve installed clusters complete the rack, which waits switched off for its front button");
        computer.bootNow();
        computer.setVoltageSquared(14400);
        h.assertTrue(computer.powered(), "Twelve installed clusters run one computer and further clusters are unchanged");
        level.destroyBlock(blocked, true);
        var drops = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
            new net.minecraft.world.phys.AABB(blocked).inflate(2));
        h.assertTrue(level.getBlockState(base).isAir() && level.getBlockEntity(terminal) == null
                && drops.stream().filter(drop -> drop.getItem().is(CTBlocks.SERVER_RACK.asItem())).mapToInt(drop -> drop.getItem().getCount()).sum() == 1
                && drops.stream().filter(drop -> drop.getItem().is(CTItems.CPU_CLUSTER.get())).mapToInt(drop -> drop.getItem().getCount()).sum() == 12,
            "Breaking a case section dismantles the entire rack and drops the rack and its clusters exactly once");
        h.succeed();
    }

    private static void install(ServerPlayer player, BlockPos pos, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(pos).add(0, 5 / 16d, 0), Direction.UP, pos, false);
        player.gameMode.useItemOn(player, player.level(), stack, InteractionHand.MAIN_HAND, hit);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    private static DisplayBoardBlockEntity build(GameTestHelper h, Direction facing, int width, int height) {
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                h.setBlock(BASE.relative(facing.getCounterClockWise(), x).above(y), (x == width - 1 && y == 0 ? CTBlocks.POWER_BOARD : CTBlocks.DISPLAY_BOARD).get().defaultBlockState().setValue(DisplayBoardBlock.FACING, facing));
            }
        }
        BoardStructure.rebuild(h.getLevel(), h.absolutePos(BASE));
        return (DisplayBoardBlockEntity) h.getBlockEntity(BASE);
    }

    private static DisplayBoardBlockEntity feed(DisplayBoardBlockEntity board) {
        var pos = board.getBlockPos().relative(board.facing().getCounterClockWise(), board.width() - 1);
        return (DisplayBoardBlockEntity) board.getLevel().getBlockEntity(pos);
    }

    @GameTest(template = "test_empty")
    public static void withoutTheControlComputerTheBoardOnlyShowsTheLogo(GameTestHelper h) {
        var board = build(h, Direction.NORTH, 2, 2);
        feed(board).setVoltageSquared(14400);
        board.tick();
        h.assertTrue(board.powered() && board.mode() == DisplayBoardBlockEntity.LOGO, "A powered board without a computer shows the logo");
        var speedPos = new BlockPos(5, 3, 1);
        h.setBlock(speedPos.below(), AllBlocks.SPEEDOMETER.get());
        ((KineticBlockEntity) h.getBlockEntity(speedPos.below())).setSpeed(64);
        var speedLink = link(h, speedPos, board.getBlockPos());
        speedLink.updateGatheredData();
        h.assertTrue(board.mode() == DisplayBoardBlockEntity.LOGO && board.desktopData() == null
            && board.mediaUrl().isEmpty(), "Create text links cannot drive the board on their own");
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(h.getLevel(),
            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "BoardControlTest"));
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var book = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WRITABLE_BOOK);
        book.set(net.minecraft.core.component.DataComponents.WRITABLE_BOOK_CONTENT, new net.minecraft.world.item.component.WritableBookContent(
            List.of(net.minecraft.server.network.Filterable.passThrough("video https://youtu.be/fixture"))));
        var dye = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.LIME_DYE, 2);
        var hit = new BlockHitResult(Vec3.atCenterOf(board.getBlockPos()), Direction.NORTH, board.getBlockPos(), false);
        for (var stack : List.of(book, dye)) {
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
            player.gameMode.useItemOn(player, h.getLevel(), stack, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        }
        h.assertTrue(book.getCount() == 1 && dye.getCount() == 2 && board.mode() == DisplayBoardBlockEntity.LOGO && board.mediaUrl().isEmpty(),
            "Books and dyes do nothing to a board on its own");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void rectangularBoardsHaveOneLoadAndRotatedRearTerminals(GameTestHelper h) {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            var board = build(h, facing, 2, 2);
            var supply = feed(board);
            h.assertTrue(board.isController() && board.width() == 2 && board.height() == 2 && Math.abs(supply.ohms() - 180) < .001,
                "A 2x2 screen has a 180 ohm load at its power board: " + facing);
            var positions = CTBlocks.POWER_BOARD.get().getNodePositions(h.getLevel(), supply.getBlockPos(), supply.getBlockState());
            var a = positions.get(0).subtract(.5, .5, .5);
            var b = positions.get(1).subtract(.5, .5, .5);
            var normal = net.minecraft.world.phys.Vec3.atLowerCornerOf(facing.getOpposite().getNormal());
            h.assertTrue(Math.abs(a.dot(normal) - .5) < .0001 && Math.abs(b.dot(normal) - .5) < .0001,
                "Both CEE terminals stay on the back when rotated");
            for (int x = 0; x < 2; x++) {
                for (int y = 0; y < 2; y++) {
                    var pos = BASE.relative(facing.getCounterClockWise(), x).above(y);
                    var panel = (DisplayBoardBlockEntity) h.getBlockEntity(pos);
                    boolean hasTerminals = x == 1 && y == 0;
                    h.assertTrue(panel.controller() == board && panel.getBlockState().getValue(DisplayBoardBlock.TERMINALS) == hasTerminals,
                        "Only the power board has the terminal model");
                    if (!hasTerminals) {
                        h.assertTrue(panel.ohms() == 0 && CTBlocks.DISPLAY_BOARD.get().getNodePositions(h.getLevel(), panel.getBlockPos(), panel.getBlockState()).isEmpty(),
                            "Plain panels expose no CEE load or nodes");
                    }
                }
            }
            for (int x = 0; x < 2; x++) {
                h.setBlock(BASE.relative(facing.getCounterClockWise(), x).above(), Blocks.AIR);
            }
            h.setBlock(BASE.relative(facing.getCounterClockWise()), Blocks.AIR);
            BoardStructure.rebuild(h.getLevel(), board.getBlockPos());
            h.assertTrue(board.controller() == board && !board.getBlockState().getValue(DisplayBoardBlock.TERMINALS) && board.ohms() == 0,
                "Taking the power board away leaves a plain board with no CEE load");
            h.setBlock(BASE, CTBlocks.POWER_BOARD.get().defaultBlockState().setValue(DisplayBoardBlock.FACING, facing));
            BoardStructure.rebuild(h.getLevel(), h.absolutePos(BASE));
            var single = (DisplayBoardBlockEntity) h.getBlockEntity(BASE);
            h.assertTrue(single.getBlockState().getValue(DisplayBoardBlock.TERMINALS) && single.ohms() == 720,
                "A power board alone has its terminals and a 20 W load");
            h.setBlock(BASE, Blocks.AIR);
        }
        h.succeed();
    }

    @GameTest(template = "test_display_board_large")
    public static void maximumRectangleIsAcceptedAndAnExtraColumnIsRejected(GameTestHelper h) {
        BlockPos root = new BlockPos(18, 2, 2);
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                h.setBlock(root.west(x).above(y), (x == 16 - 1 && y == 0 ? CTBlocks.POWER_BOARD : CTBlocks.DISPLAY_BOARD).get());
            }
        }
        var board = (DisplayBoardBlockEntity) h.getBlockEntity(root);
        BoardStructure.rebuild(h.getLevel(), board.getBlockPos());
        h.assertTrue(board.isController() && board.width() == 16 && board.height() == 16 && Math.abs(feed(board).ohms() - 2.8125) < .0001,
            "The documented 256-panel limit forms exactly");
        for (int y = 0; y < 16; y++) {
            h.setBlock(root.west(16).above(y), CTBlocks.DISPLAY_BOARD.get());
        }
        BoardStructure.rebuild(h.getLevel(), board.getBlockPos());
        h.assertTrue(board.controller() == null && board.ohms() == 0, "A seventeenth column is rejected rather than partly powered");
        for (int y = 0; y < 16; y++) {
            h.setBlock(root.west(16).above(y), Blocks.AIR);
        }
        BoardStructure.rebuild(h.getLevel(), board.getBlockPos());
        h.assertTrue(board.isController() && board.width() == 16, "Removing the oversized extension restores the valid rectangle");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void incompleteRectanglesStopAndReformedScreensRecover(GameTestHelper h) {
        var board = build(h, Direction.NORTH, 3, 3);
        feed(board).setVoltageSquared(14400);
        board.tick();
        h.assertTrue(board.powered(), "Nominal input powers a complete screen");
        h.setBlock(BASE.west().above(), Blocks.AIR);
        BoardStructure.rebuild(h.getLevel(), board.getBlockPos());
        h.assertTrue(board.controller() == null && board.ohms() == 0 && !board.powered(), "A hole stops the whole connected rectangle");
        h.setBlock(BASE.west().above(), CTBlocks.DISPLAY_BOARD.get());
        BoardStructure.rebuild(h.getLevel(), board.getBlockPos());
        h.assertTrue(board.isController() && board.width() == 3, "Repair restores the controller");
        board.tick();
        h.assertTrue(!board.powered(), "Repair waits for a fresh electrical solution");
        h.succeed();
    }

    private static DisplayLinkBlockEntity link(GameTestHelper h, BlockPos pos, BlockPos target) {
        h.setBlock(pos, AllBlocks.DISPLAY_LINK.getDefaultState().setValue(DisplayLinkBlock.FACING, Direction.UP));
        var link = (DisplayLinkBlockEntity) h.getBlockEntity(pos);
        link.target(target);
        link.activeSource = AllDisplaySources.KINETIC_SPEED.get();
        return link;
    }

    @GameTest(template = "test_computer", timeoutTicks = ControlComputerEntity.BOOT_TICKS + 155)
    public static void frontPowerAndStartMenuControlTheLinkedComputer(GameTestHelper h) {
        var board = build(h, Direction.NORTH, 2, 2);
        var level = h.getLevel();
        var player = new net.neoforged.neoforge.common.util.FakePlayer(level,
            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "Power Operator"));
        var computerPos = new BlockPos(9, 2, 4);
        var computer = ComputerFixtures.rack(h, computerPos, Direction.SOUTH, player);
        computer.setVoltageSquared(14400);
        computer.tick();
        feed(board).setVoltageSquared(14400);
        board.tick();
        ComputerFixtures.register(board, computer);

        player.setPos(Vec3.atCenterOf(board.getBlockPos()).add(0, 0, -3));
        var start = ComputerApp.HOME.taskbarSlot(2, 2);
        clickComputer(board, player, ComputerApp.centerX(start), ComputerApp.centerY(start));
        h.assertTrue(board.startMenuOpen() && computer.frontRunning(), "The start button opens the menu on a running computer");
        var shutdown = ComputerApp.startMenuEntry(2, 2, 4);
        clickComputer(board, player, ComputerApp.centerX(shutdown), ComputerApp.centerY(shutdown));
        h.assertTrue(board.startPage() == DisplayBoardBlockEntity.PAGE_SHUTDOWN && computer.powerRequested(),
            "Shut down asks for confirmation first");
        var confirm = ComputerApp.startPageAction(2, 2);
        clickComputer(board, player, ComputerApp.centerX(confirm), ComputerApp.centerY(confirm));
        h.assertTrue(!computer.powerRequested() && !computer.frontRunning() && computer.ohms() == 0
                && board.mode() == DisplayBoardBlockEntity.COMPUTER_OFF && !board.startMenuOpen(),
            "Shutdown opens the circuit, extinguishes the indicator and clears the desktop");
        var saved = computer.saveWithFullMetadata(level.registryAccess());
        computer.loadWithComponents(saved, level.registryAccess());
        h.assertTrue(!computer.powerRequested(), "The manual shutdown survives loading");
        var front = computer.getBlockPos();
        var battery = h.absolutePos(new BlockPos(11, 2, 8));
        var batteryType = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("electroenergetics", "creative_battery");
        level.setBlockAndUpdate(battery, net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(batteryType).defaultBlockState());
        h.runAfterDelay(25, () -> {
            var source = com.george_vi.electroenergetics.devices.device.DevicesSavedData.load(level).getDevice(battery,
                com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice.class);
            source.voltage = 120;
            source.acFrequency = 0;
            var wires = com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData.load(level);
            for (var destination : List.of(front, feed(board).getBlockPos())) {
                for (int node = 0; node < 2; node++) wires.connect(
                    new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, battery),
                    new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, destination),
                    com.george_vi.electroenergetics.CEEWireTypes.STANDARD.get());
            }
        });
        h.runAfterDelay(50, () -> {
            ComputerFixtures.pressRackButton(player, ComputerFixtures.rackFront(front, Direction.SOUTH), Direction.SOUTH);
            h.assertTrue(computer.powerRequested() && computer.ohms() > 0 && !computer.powered(),
                "The physical button enables supply and holds applications until boot completes");
        });
        h.runAfterDelay(70, () -> h.assertTrue(board.mode() == DisplayBoardBlockEntity.COMPUTER_BOOT && computer.frontRunning(),
            "The linked screen displays the boot screen"));
        h.runAfterDelay(ControlComputerEntity.BOOT_TICKS + 40, () -> h.assertTrue(!computer.powered(),
            "Booting from the front button takes five seconds"));
        h.runAfterDelay(ControlComputerEntity.BOOT_TICKS + 85, () -> {
            h.assertTrue(computer.powered() && board.mode() == DisplayBoardBlockEntity.COMPUTER_HOME,
                "The desktop opens after continuous boot power; running=" + computer.powered() + " mode=" + board.mode());
            h.succeed();
        });
    }

    private static void clickComputer(DisplayBoardBlockEntity board, net.minecraft.server.level.ServerPlayer player, double x, double y) {
        var origin = board.getBlockPos();
        var hit = new Vec3(origin.getX() + 1 - x * board.width(), origin.getY() + (1 - y) * board.height(), origin.getZ() + .75);
        var tile = BlockPos.containing(hit);
        player.gameMode.useItemOn(player, player.level(), net.minecraft.world.item.ItemStack.EMPTY, net.minecraft.world.InteractionHand.MAIN_HAND,
            new BlockHitResult(hit, Direction.NORTH, tile, false));
    }

    @GameTest(template = "test_empty")
    public static void settingsPersistWithoutRestoringUnpaidElectricalPower(GameTestHelper h) {
        var board = build(h, Direction.NORTH, 2, 1);
        var chunk = h.getLevel().getChunkAt(board.getBlockPos());
        chunk.setUnsaved(false);
        board.setPaused(true);
        h.assertTrue(chunk.isUnsaved(), "Changing pause state marks the world chunk for saving");
        feed(board).setVoltageSquared(14400);
        board.tick();
        h.assertTrue(board.powered(), "Nominal input powers the board");
        var saved = board.saveWithFullMetadata(h.getLevel().registryAccess());
        board.loadWithComponents(saved, h.getLevel().registryAccess());
        BoardStructure.rebuild(h.getLevel(), board.getBlockPos());
        board.tick();
        h.assertTrue(!board.powered() && board.watts() == 0 && board.paused() && board.mode() == DisplayBoardBlockEntity.LOGO,
            "Reload keeps settings but never restores voltage");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void voltageWindowAndExpiredSolutionsFailClosed(GameTestHelper h) {
        var board = build(h, Direction.NORTH, 1, 1);
        for (double value : new double[] {0, 80, 151, Double.NaN, Double.POSITIVE_INFINITY}) {
            feed(board).setVoltageSquared(value * value);
            board.tick();
            h.assertTrue(!board.powered(), "Invalid or out-of-range voltage leaves the LCD dark: " + value);
        }
        feed(board).setVoltageSquared(14400);
        board.tick();
        h.assertTrue(board.powered(), "120 V powers a single panel");
        h.runAfterDelay(3, () -> {
            board.tick();
            h.assertTrue(!board.powered() && board.watts() == 0, "A stale CEE solution cannot keep the screen lit");
            h.succeed();
        });
    }

    @GameTest(template = "test_empty", timeoutTicks = 160)
    public static void realCeeCircuitSuppliesTheWholeBoardAndPowerLossStopsIt(GameTestHelper h) {
        var board = build(h, Direction.NORTH, 2, 2);
        var terminals = feed(board).getBlockPos();
        var battery = h.absolutePos(new BlockPos(1, 2, 4));
        h.getLevel().setBlock(battery, net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("electroenergetics", "creative_battery")).defaultBlockState(), 3);
        h.runAfterDelay(25, () -> {
            var infrastructure = com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData.load(h.getLevel());
            h.assertTrue(infrastructure.getNodesAt(board.getBlockPos()).isEmpty() && infrastructure.getNodesAt(terminals).size() == 2,
                "Only the panel with physical terminals is registered with CEE");
            wireDisplayBattery(h.getLevel(), battery, terminals);
        });
        h.runAfterDelay(85, () -> {
            h.assertTrue(board.powered() && board.watts() > 75 && board.watts() <= 80.1, "CEE actually delivers about 80 W to four panels: " + board.watts());
            var source = com.george_vi.electroenergetics.devices.device.DevicesSavedData.load(h.getLevel()).getDevice(battery,
                com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice.class);
            source.voltage = 0;
        });
        h.runAfterDelay(125, () -> {
            h.assertTrue(!board.powered(), "Removing real source voltage turns the screen off");
            h.setBlock(BASE.west(2), CTBlocks.DISPLAY_BOARD.get());
            h.setBlock(BASE.west(2).above(), CTBlocks.DISPLAY_BOARD.get());
        });
        h.runAfterDelay(130, () -> {
            h.assertTrue(board.width() == 3, "The widened rectangle keeps the same display controller");
            var infrastructure = com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData.load(h.getLevel());
            h.assertTrue(infrastructure.getNodesAt(terminals).size() == 2, "The power board keeps its wired nodes when plain boards join");
            h.assertTrue(infrastructure.getNodesAt(feed(board).getBlockPos()).isEmpty(), "Plain boards at the new corner get no CEE nodes");
            h.succeed();
        });
    }

    private static void wireDisplayBattery(net.minecraft.server.level.ServerLevel level, BlockPos battery, BlockPos terminals) {
        var source = com.george_vi.electroenergetics.devices.device.DevicesSavedData.load(level).getDevice(battery,
            com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice.class);
        source.voltage = 120;
        source.acFrequency = 0;
        var copper = com.george_vi.electroenergetics.CEERegistries.WIRE_TYPE.get(ResourceLocation.parse("electroenergetics:copper"));
        var infrastructure = com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData.load(level);
        for (int node = 0; node < 2; node++) {
            infrastructure.connect(new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, battery),
                new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, terminals), copper);
        }
    }

    @GameTest(template = "test_empty")
    public static void mediaAddressesRejectUnsafeLinks(GameTestHelper h) {
        var board = build(h, Direction.NORTH, 1, 1);
        for (String value : List.of("file:///tmp/a.mp4", "https://user:password@youtu.be/test", "javascript:alert(1)",
                "https://youtu.be/first\nhttps://youtu.be/second", "https://" + "x".repeat(2049))) {
            h.assertTrue(!BoardMedia.validAddress(value), "The clipboard address check refuses invalid input");
            h.assertTrue(!board.setMediaUrl(DisplayBoardBlockEntity.VIDEO, value) && !board.setMediaUrl(DisplayBoardBlockEntity.IMAGE, value),
                "Invalid media input is refused: " + value);
        }
        h.assertTrue(!board.setMediaUrl(DisplayBoardBlockEntity.DESKTOP_APP, ""), "Only the image and video apps take an address");
        if (BoardMedia.available()) {
            h.assertTrue(board.setMediaUrl(DisplayBoardBlockEntity.IMAGE, "https://youtu.be/local-fixture"), "CMS allows its default host");
        } else {
            h.assertTrue(!board.setMediaUrl(DisplayBoardBlockEntity.IMAGE, "https://youtu.be/test"), "Without CMS no address is accepted");
        }
        h.assertTrue(board.mode() == DisplayBoardBlockEntity.LOGO, "Setting an address does not make a board work without a computer");
        h.succeed();
    }
}
