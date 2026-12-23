package net.createtraincontrol.gametest;

import java.util.List;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.computer.ControlComputerEntity;
import net.createtraincontrol.computer.MicroApps;
import net.createtraincontrol.computer.MicrocomputerEntity;
import net.createtraincontrol.displayboard.BoardStructure;
import net.createtraincontrol.displayboard.ComputerApp;
import net.createtraincontrol.displayboard.DisplayBoardBlock;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.createtraincontrol.item.InfoLinkToolItem;
import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The microcomputer, the simple GPU and the info link tool. */
@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MicrocomputerGameTests {
    private static final BlockPos MICRO = new BlockPos(2, 2, 2);

    private MicrocomputerGameTests() { }

    private static DisplayBoardBlockEntity board(GameTestHelper h, BlockPos origin, int width, int height) {
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                h.setBlock(origin.west(x).above(y), (x == width - 1 && y == 0 ? CTBlocks.POWER_BOARD : CTBlocks.DISPLAY_BOARD).get().defaultBlockState().setValue(DisplayBoardBlock.FACING, Direction.NORTH));
            }
        }
        BoardStructure.rebuild(h.getLevel(), h.absolutePos(origin));
        return (DisplayBoardBlockEntity) h.getBlockEntity(origin);
    }

    private static MicrocomputerEntity micro(GameTestHelper h, BlockPos pos) {
        h.setBlock(pos, CTBlocks.MICROCOMPUTER.get());
        var micro = (MicrocomputerEntity) h.getBlockEntity(pos);
        micro.setVoltageSquared(14400);
        return micro;
    }

    private static ServerPlayer player(GameTestHelper h, String name) {
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(h.getLevel(),
            new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes(name.getBytes()), name));
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        return player;
    }

    /** Right-clicks a block with the tool as the player would; returns the message the tool shows. */
    private static String tool(GameTestHelper h, ServerPlayer player, ItemStack stack, BlockPos relative) {
        return InfoLinkToolItem.use(h.getLevel(), player, stack, h.absolutePos(relative)).getString();
    }

    private static String key(String suffix) {
        return net.minecraft.network.chat.Component.translatable("item.create_train_controlling_systems.info_link_tool." + suffix).getString();
    }

    private static void power(ControlComputerEntity computer, DisplayBoardBlockEntity... boards) {
        computer.setVoltageSquared(14400);
        for (var board : boards) {
            var feed = board.getBlockPos().relative(board.facing().getCounterClockWise(), board.width() - 1);
            ((DisplayBoardBlockEntity) board.getLevel().getBlockEntity(feed)).setVoltageSquared(14400);
            board.tick();
            board.refreshComputer();
        }
    }

    @GameTest(template = "test_empty")
    public static void secondScreenNeedsTheSimpleGpuAndTheChosenAppIsKept(GameTestHelper h) {
        var micro = micro(h, MICRO);
        var first = board(h, new BlockPos(6, 2, 6), 2, 1);
        var second = board(h, new BlockPos(6, 4, 6), 2, 1);
        var player = player(h, "MicroOperator");
        var tool = new ItemStack(CTItems.INFO_LINK_TOOL.get());
        tool(h, player, tool, MICRO);
        tool(h, player, tool, new BlockPos(6, 2, 6));
        tool(h, player, tool, new BlockPos(5, 2, 6));
        h.assertTrue(micro.screens().equals(List.of(first.getBlockPos())), "One LCD connects to a microcomputer without a GPU");
        tool(h, player, tool, new BlockPos(6, 4, 6));
        String refused = tool(h, player, tool, new BlockPos(5, 4, 6));
        h.assertTrue(micro.screens().size() == 1 && refused.contains("1"), "A second LCD is refused without a simple GPU: " + refused);
        var gpu = new ItemStack(CTItems.SIMPLE_GPU.get());
        player.setItemInHand(InteractionHand.MAIN_HAND, gpu);
        player.gameMode.useItemOn(player, h.getLevel(), gpu, InteractionHand.MAIN_HAND,
            new BlockHitResult(Vec3.atCenterOf(micro.getBlockPos()), Direction.UP, micro.getBlockPos(), false));
        h.assertTrue(gpu.isEmpty() && micro.hasSimpleGpu() && micro.ohms() == 120 * 120 / 30.0, "The simple GPU goes in and adds 20 W");
        tool(h, player, tool, new BlockPos(6, 4, 6));
        tool(h, player, tool, new BlockPos(5, 4, 6));
        h.assertTrue(micro.screens().size() == 2, "With the simple GPU the second LCD is registered");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.gameMode.useItemOn(player, h.getLevel(), ItemStack.EMPTY, InteractionHand.MAIN_HAND,
            new BlockHitResult(Vec3.atCenterOf(micro.getBlockPos()), Direction.UP, micro.getBlockPos(), false));
        h.assertTrue(MicroApps.INFO.equals(micro.app()), "An empty-handed right-click chooses the first app");
        micro.chooseApp(ComputerApp.IMAGE.key());
        var saved = micro.saveWithFullMetadata(h.getLevel().registryAccess());
        micro.loadWithComponents(saved, h.getLevel().registryAccess());
        h.assertTrue(ComputerApp.IMAGE.key().equals(micro.app()) && micro.hasSimpleGpu() && micro.screens().size() == 2,
            "The chosen app, the GPU and the screens survive reloading");
        power(micro, first, second);
        h.assertTrue(first.microcomputer() && second.microcomputer() && first.mode() != DisplayBoardBlockEntity.SCREEN_STANDBY
            && second.mode() != DisplayBoardBlockEntity.SCREEN_STANDBY, "Both screens show the microcomputer");
        player.setShiftKeyDown(true);
        player.gameMode.useItemOn(player, h.getLevel(), ItemStack.EMPTY, InteractionHand.MAIN_HAND,
            new BlockHitResult(Vec3.atCenterOf(micro.getBlockPos()), Direction.UP, micro.getBlockPos(), false));
        player.setShiftKeyDown(false);
        power(micro, first, second);
        h.assertTrue(!micro.hasSimpleGpu() && player.getInventory().countItem(CTItems.SIMPLE_GPU.get()) == 1
                && micro.screens().size() == 2 && second.mode() == DisplayBoardBlockEntity.SCREEN_STANDBY
                && first.mode() != DisplayBoardBlockEntity.SCREEN_STANDBY,
            "Taking the GPU out keeps the registration and darkens only the second screen");
        h.succeed();
    }

    @GameTest(template = "test_computer")
    public static void simpleGpuFitsOnlyTheMicrocomputer(GameTestHelper h) {
        var player = player(h, "GpuFitter");
        var gpu = new ItemStack(CTItems.SIMPLE_GPU.get(), 2);
        player.setItemInHand(InteractionHand.MAIN_HAND, gpu);
        var rack = ComputerFixtures.rack(h, new BlockPos(3, 2, 2), Direction.SOUTH, player);
        player.gameMode.useItemOn(player, h.getLevel(), gpu, InteractionHand.MAIN_HAND,
            new BlockHitResult(Vec3.atCenterOf(rack.getBlockPos()), Direction.UP, rack.getBlockPos(), false));
        h.assertTrue(gpu.getCount() == 2, "The server rack takes no simple GPU");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void toolRefusesPartialRangesTakenScreensAndFullComputers(GameTestHelper h) {
        var micro = micro(h, MICRO);
        var other = micro(h, MICRO.east(2));
        var big = board(h, new BlockPos(7, 2, 6), 3, 2);
        var small = board(h, new BlockPos(7, 5, 6), 2, 1);
        var player = player(h, "RangeChooser");
        var tool = new ItemStack(CTItems.INFO_LINK_TOOL.get());
        tool(h, player, tool, MICRO);
        tool(h, player, tool, new BlockPos(7, 2, 6));
        String partial = tool(h, player, tool, new BlockPos(6, 3, 6));
        h.assertTrue(micro.screens().isEmpty() && partial.equals(key("incomplete")), "A range missing a column is refused: " + partial);
        tool(h, player, tool, new BlockPos(5, 3, 6));
        tool(h, player, tool, new BlockPos(7, 2, 6));
        h.assertTrue(micro.screens().equals(List.of(big.getBlockPos())), "The whole 3 × 2 LCD is one screen");
        var second = new ItemStack(CTItems.INFO_LINK_TOOL.get());
        tool(h, player, second, MICRO.east(2));
        tool(h, player, second, new BlockPos(7, 2, 6));
        String taken = tool(h, player, second, new BlockPos(5, 3, 6));
        h.assertTrue(other.screens().isEmpty() && taken.equals(key("taken")), "An LCD registered to another computer is refused: " + taken);
        tool(h, player, tool, new BlockPos(7, 5, 6));
        tool(h, player, tool, new BlockPos(6, 5, 6));
        h.assertTrue(micro.screens().size() == 1 && !small.microcomputer(), "A second LCD over the slots is refused");
        player.setShiftKeyDown(true);
        tool(h, player, tool, new BlockPos(6, 3, 6));
        player.setShiftKeyDown(false);
        h.assertTrue(micro.screens().isEmpty() && big.registeredComputer() == null, "Sneak-right-click removes the registration");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void toolReachIsThirtyTwoBlocksForMicrocomputersAndTwoHundredFiftySixForRacks(GameTestHelper h) {
        var micro = micro(h, MICRO);
        var far = MICRO.south(33);
        var near = MICRO.south(32);
        h.assertTrue(InfoLinkToolItem.within(micro, h.absolutePos(near)) && !InfoLinkToolItem.within(micro, h.absolutePos(far)),
            "A microcomputer reaches 32 blocks and no further");
        var player = player(h, "FarLinker");
        var tool = new ItemStack(CTItems.INFO_LINK_TOOL.get());
        h.setBlock(far, Blocks.TARGET);
        tool(h, player, tool, MICRO);
        String refused = tool(h, player, tool, far);
        h.assertTrue(micro.inputs().isEmpty() && refused.contains("32"), "An input 33 blocks away is refused: " + refused);
        var rack = ComputerFixtures.rack(h, new BlockPos(6, 2, 2), Direction.SOUTH, player);
        var origin = rack.getBlockPos();
        h.assertTrue(rack.linkReach() == 256 && InfoLinkToolItem.within(rack, origin.east(256))
            && !InfoLinkToolItem.within(rack, origin.east(257)), "A server rack reaches 256 blocks and no further");
        h.succeed();
    }

    @GameTest(template = "test_empty", timeoutTicks = 120)
    public static void registeredInputsFeedTheInformationDisplayAndAFifthIsRefused(GameTestHelper h) {
        var micro = micro(h, MICRO);
        var board = board(h, new BlockPos(7, 2, 6), 2, 2);
        var player = player(h, "InputLinker");
        var tool = new ItemStack(CTItems.INFO_LINK_TOOL.get());
        var sensor = new BlockPos(4, 2, 2);
        h.setBlock(sensor, AllBlocks.SPEEDOMETER.get());
        ((KineticBlockEntity) h.getBlockEntity(sensor)).setSpeed(64);
        tool(h, player, tool, MICRO);
        tool(h, player, tool, new BlockPos(7, 2, 6));
        tool(h, player, tool, new BlockPos(6, 3, 6));
        tool(h, player, tool, sensor);
        micro.chooseApp(MicroApps.INFO);
        micro.setVoltageSquared(14400);
        micro.readInputs();
        power(micro, board);
        h.assertTrue(board.mode() == DisplayBoardBlockEntity.MICRO && board.microView() != null
                && board.microView().canvas() != null, "One speedometer becomes a dashboard on the microcomputer's LCD");
        for (int i = 0; i < 4; i++) {
            h.setBlock(new BlockPos(1 + i, 2, 4), Blocks.TARGET);
        }
        player.setShiftKeyDown(true);
        tool(h, player, tool, sensor);
        player.setShiftKeyDown(false);
        tool(h, player, tool, new BlockPos(1, 2, 4));
        micro.setVoltageSquared(14400);
        micro.readInputs();
        power(micro, board);
        for (int i = 1; i < 4; i++) {
            tool(h, player, tool, new BlockPos(1 + i, 2, 4));
        }
        tool(h, player, tool, sensor);
        String refused = tool(h, player, tool, sensor);
        h.assertTrue(micro.inputs().size() == 4 && refused.contains("4"), "A fifth input is refused: " + refused);
        micro.setVoltageSquared(14400);
        micro.readInputs();
        power(micro, board);
        h.assertTrue(board.microView().canvas() == null && !board.microView().lines().isEmpty(), "Several inputs use the text layout");
        h.succeed();
    }

    /** A micro power board registers its own screen with its built-in microcomputer and powers the plain boards around it. */
    @GameTest(template = "test_empty")
    public static void microPowerBoardRunsItsOwnScreen(GameTestHelper h) {
        var origin = new BlockPos(6, 2, 6);
        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 2; y++) {
                h.setBlock(origin.west(x).above(y), (x == 2 && y == 0 ? CTBlocks.MICRO_POWER_BOARD : CTBlocks.DISPLAY_BOARD).get().defaultBlockState()
                    .setValue(DisplayBoardBlock.FACING, Direction.NORTH));
            }
        }
        BoardStructure.rebuild(h.getLevel(), h.absolutePos(origin));
        var screen = (DisplayBoardBlockEntity) h.getBlockEntity(origin);
        var host = (DisplayBoardBlockEntity) h.getBlockEntity(origin.west(2));
        var micro = host.builtInComputer();
        h.assertTrue(micro != null && screen.isController() && screen.width() == 3 && screen.height() == 2,
            "The micro power board has a built-in microcomputer and joins the rectangle");
        h.assertTrue(host.getBlockState().getValue(DisplayBoardBlock.TERMINALS) && !screen.getBlockState().getValue(DisplayBoardBlock.TERMINALS),
            "Only the micro power board keeps the CEE terminals");
        h.assertTrue(micro.holdsScreen(screen.getBlockPos()) && host.getBlockPos().equals(screen.registeredComputer()),
            "The screen is registered with the built-in microcomputer without the info link tool");
        h.assertTrue(Math.abs(host.ohms() - 14400 / (20.0 * 6 + 10)) < .001, "The load is 20 W a panel plus the microcomputer's 10 W");
        host.setVoltageSquared(14400);
        host.tick();
        screen.tick();
        screen.refreshComputer();
        h.assertTrue(screen.powered() && micro.powered(), "One supply lights the screen and runs the microcomputer");
        micro.chooseApp(MicroApps.INFO);
        var saved = host.saveWithFullMetadata(h.getLevel().registryAccess());
        host.loadWithComponents(saved, h.getLevel().registryAccess());
        h.assertTrue(MicroApps.INFO.equals(host.builtInComputer().app()) && host.builtInComputer().holdsScreen(screen.getBlockPos()),
            "The built-in microcomputer's app and screen survive reloading");
        screen.unregister();
        h.assertTrue(micro.holdsScreen(screen.getBlockPos()), "The own screen of a micro power board cannot be unregistered");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void microcomputerOffersNoAppThatNeedsTheControlComputer(GameTestHelper h) {
        var choices = MicroApps.choices();
        h.assertTrue(choices.containsAll(List.of(MicroApps.INFO, ComputerApp.IMAGE.key(), ComputerApp.VIDEO.key())),
            "The information display and the media apps run on a microcomputer: " + choices);
        for (var app : ComputerApp.values()) {
            var addon = net.createtraincontrol.computer.DesktopApps.get(app);
            if (addon != null && !addon.standalone()) {
                h.assertTrue(!choices.contains(app.key()) && !MicroApps.valid(app.key()), "A control computer app is not offered: " + app.key());
            }
        }
        h.succeed();
    }
}
