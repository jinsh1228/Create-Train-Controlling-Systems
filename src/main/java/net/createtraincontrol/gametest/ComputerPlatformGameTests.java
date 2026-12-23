package net.createtraincontrol.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.computer.ComputerPower;
import net.createtraincontrol.computer.ComputerSlots;
import net.createtraincontrol.computer.ControlComputerEntity;
import net.createtraincontrol.displayboard.BoardMedia;
import net.createtraincontrol.displayboard.BoardStructure;
import net.createtraincontrol.displayboard.ComputerApp;
import net.createtraincontrol.displayboard.DisplayBoardBlock;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.createtraincontrol.item.GpuCardItem;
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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * App slots, the start menu, shutdown and restart, outages, and racks linked by optical fiber.
 */
@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ComputerPlatformGameTests {
    private static final BlockPos TERMINAL = new BlockPos(16, 2, 14);
    private static final BlockPos SECOND = new BlockPos(12, 2, 14);
    private static final List<String> HEARD = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static boolean listening;

    /** Screens one GPU card drives. */
    private static final int SLOTS = 4;

    private ComputerPlatformGameTests() { }

    private static void listen() {
        if (!listening) {
            listening = true;
            ComputerPower.addListener(new ComputerPower.Listener() {
                @Override
                public void stopped(net.minecraft.world.level.Level level, BlockPos computer, UUID identity, ComputerPower.Stop reason) {
                    HEARD.add(identity + ":" + reason);
                }

                @Override
                public void started(net.minecraft.world.level.Level level, BlockPos computer, UUID identity) {
                    HEARD.add(identity + ":STARTED");
                }
            });
        }
    }

    /** {@code count} separate 1×1 screens in two rows, facing north, two blocks apart so that none join. */
    private static List<DisplayBoardBlockEntity> boards(GameTestHelper h, int count) {
        var boards = new ArrayList<DisplayBoardBlockEntity>();
        for (int i = 0; i < count; i++) {
            var pos = new BlockPos(i % 7 * 2, 2 + i / 7 * 2, 1);
            h.setBlock(pos, CTBlocks.POWER_BOARD.get().defaultBlockState().setValue(DisplayBoardBlock.FACING, Direction.NORTH));
            BoardStructure.rebuild(h.getLevel(), h.absolutePos(pos));
            boards.add((DisplayBoardBlockEntity) h.getBlockEntity(pos));
        }
        return boards;
    }

    private static ServerPlayer player(GameTestHelper h, String name) {
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(h.getLevel(),
            new com.mojang.authlib.GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        return player;
    }

    private static String register(GameTestHelper h, ServerPlayer player, ItemStack tool, BlockPos terminal, DisplayBoardBlockEntity board) {
        InfoLinkToolItem.use(h.getLevel(), player, tool, h.absolutePos(terminal));
        InfoLinkToolItem.use(h.getLevel(), player, tool, board.getBlockPos());
        return InfoLinkToolItem.use(h.getLevel(), player, tool, board.getBlockPos()).getString();
    }

    private static void refresh(List<ControlComputerEntity> racks, List<DisplayBoardBlockEntity> boards) {
        racks.forEach(rack -> rack.setVoltageSquared(14400));
        for (var board : boards) {
            board.setVoltageSquared(14400);
            board.tick();
            board.refreshComputer();
        }
    }

    /** Right-clicks a north-facing board at a normalized point measured from its top-left corner. */
    private static void click(DisplayBoardBlockEntity board, ServerPlayer player, double x, double y) {
        var origin = board.getBlockPos();
        var hit = new Vec3(origin.getX() + 1 - x * board.width(), origin.getY() + (1 - y) * board.height(), origin.getZ() + .75);
        player.setPos(Vec3.atCenterOf(origin).add(0, 0, -3));
        player.gameMode.useItemOn(player, player.level(), ItemStack.EMPTY, InteractionHand.MAIN_HAND,
            new BlockHitResult(hit, Direction.NORTH, BlockPos.containing(hit), false));
    }

    private static void click(DisplayBoardBlockEntity board, ServerPlayer player, float[] rect) {
        click(board, player, ComputerApp.centerX(rect), ComputerApp.centerY(rect));
    }

    /** An app these tests can open: the image app needs Create: Media Systems, the rail monitor Create Railways Navigator. */
    private static ComputerApp app() {
        return BoardMedia.available() ? ComputerApp.IMAGE : ComputerApp.byKey("rail_monitor");
    }

    private static void openApp(DisplayBoardBlockEntity board, ServerPlayer player) {
        click(board, player, app().desktopCell(1, 1));
    }

    private static void startMenu(DisplayBoardBlockEntity board, ServerPlayer player, int entry) {
        click(board, player, ComputerApp.HOME.taskbarSlot(1, 1));
        click(board, player, ComputerApp.startMenuEntry(1, 1, entry));
    }

    @GameTest(template = "test_computer", timeoutTicks = ControlComputerEntity.BOOT_TICKS + 140)
    public static void onlyTheOwnerShutsDownAndAShutdownStopsEverythingAtOnce(GameTestHelper h) {
        listen();
        var owner = player(h, "PowerOwner");
        var stranger = player(h, "PowerStranger");
        var computer = ComputerFixtures.rack(h, TERMINAL, Direction.SOUTH, owner);
        var racks = List.of(computer);
        var boards = boards(h, 2);
        ComputerFixtures.battery(h, new BlockPos(18, 2, 12), 25, computer.getBlockPos());
        var tool = new ItemStack(CTItems.INFO_LINK_TOOL.get());
        for (var board : boards) register(h, owner, tool, TERMINAL, board);
        refresh(racks, boards);
        openApp(boards.get(0), owner);
        refresh(racks, boards);

        startMenu(boards.get(0), stranger, 4);
        refresh(racks, boards);
        h.assertTrue(computer.powerRequested() && boards.get(0).startPage() == DisplayBoardBlockEntity.PAGE_NONE
            && !computer.restart(stranger) && !computer.changePower(stranger, false), "Another player cannot shut down or restart");

        startMenu(boards.get(0), owner, 4);
        refresh(racks, boards);
        h.assertTrue(boards.get(0).startPage() == DisplayBoardBlockEntity.PAGE_SHUTDOWN
            && boards.get(0).startRows().size() == 3, "Shut down shows the confirmation with what stops");
        click(boards.get(0), owner, ComputerApp.startPageAction(1, 1));
        h.assertTrue(!computer.powerRequested() && !computer.powered() && computer.ohms() == 0
                && boards.stream().allMatch(board -> board.mode() == DisplayBoardBlockEntity.COMPUTER_OFF),
            "The screens go dark at once and the rack draws nothing");
        h.assertTrue(HEARD.contains(computer.identity() + ":SHUTDOWN"), "Add-ons hear the shutdown: " + HEARD);
        click(boards.get(0), owner, app().desktopCell(1, 1));
        refresh(racks, boards);
        h.assertTrue(boards.get(0).mode() == DisplayBoardBlockEntity.COMPUTER_OFF && ComputerSlots.appsUsed(computer) == 0,
            "Nothing on the screen responds while the computer is off");

        computer.bootNow();
        refresh(racks, boards);
        startMenu(boards.get(0), owner, 5);
        click(boards.get(0), owner, ComputerApp.startPageAction(1, 1));
        h.assertTrue(computer.powerRequested() && !computer.powered() && HEARD.contains(computer.identity() + ":RESTART"),
            "Restart stops the computer and starts its boot again");
        h.runAfterDelay(90, () -> h.assertTrue(!computer.powered(), "A restart takes five seconds"));
        h.runAfterDelay(ControlComputerEntity.BOOT_TICKS + 47, () -> {
            h.assertTrue(computer.powered() && HEARD.contains(computer.identity() + ":STARTED"), "The restart boots to the desktop: on="
                + computer.powerRequested() + " powered=" + computer.powered() + " heard=" + HEARD);
            h.succeed();
        });
    }

    @GameTest(template = "test_computer", timeoutTicks = 260)
    public static void anOutageNeverStartsTheComputerAgainByItself(GameTestHelper h) {
        listen();
        var owner = player(h, "OutageOwner");
        var computer = ComputerFixtures.rack(h, TERMINAL, Direction.SOUTH, owner);
        var lookup = h.getLevel().registryAccess();
        var running = computer.saveWithFullMetadata(lookup);
        computer.loadWithComponents(running, lookup);
        h.assertTrue(computer.powerRequested(), "A running computer stays on across a reload");
        var legacy = running.copy();
        legacy.remove("Running");
        legacy.putBoolean("PowerRequested", true);
        computer.loadWithComponents(legacy, lookup);
        h.assertTrue(!computer.powerRequested(), "A computer saved without its running state starts off");
        computer.loadWithComponents(running, lookup);
        // Nothing feeds the rack: after the load grace and a second without supply it stops. The battery is wired only afterwards.
        int stopped = ControlComputerEntity.LOAD_GRACE_TICKS + ControlComputerEntity.OUTAGE_TICKS + 10;
        ComputerFixtures.battery(h, new BlockPos(18, 2, 12), stopped + 5, computer.getBlockPos());
        h.runAfterDelay(stopped, () -> h.assertTrue(!computer.powerRequested() && HEARD.contains(computer.identity() + ":OUTAGE"),
            "Without supply the computer stops"));
        h.runAfterDelay(stopped + 60, () -> {
            h.assertTrue(!computer.powerRequested() && !computer.powered() && !computer.frontRunning(),
                "Supply coming back does not start it");
            computer.loadWithComponents(computer.saveWithFullMetadata(lookup), lookup);
            h.assertTrue(!computer.powerRequested() && !computer.powered(), "Nor does reloading");
            ComputerFixtures.pressRackButton(owner, ComputerFixtures.rackFront(computer.getBlockPos(), Direction.SOUTH), Direction.SOUTH);
            h.assertTrue(computer.powerRequested(), "Only the front button starts it");
            h.succeed();
        });
    }

    @GameTest(template = "test_computer", timeoutTicks = 100)
    public static void heatRefusesNewAppsWithoutClosingOpenOnesAndAnOverheatStopsTheRack(GameTestHelper h) {
        listen();
        var owner = player(h, "SlotOwner");
        var computer = ComputerFixtures.rack(h, TERMINAL, Direction.SOUTH, owner);
        var racks = List.of(computer);
        var boards = boards(h, SLOTS + 1);
        var tool = new ItemStack(CTItems.INFO_LINK_TOOL.get());
        for (var board : boards) {
            register(h, owner, tool, TERMINAL, board);
        }
        refresh(racks, boards);
        h.assertTrue(computer.screens().size() == SLOTS && boards.get(SLOTS).registeredComputer() == null,
            "One GPU card drives four screens and a fifth is refused: " + computer.screens().size());
        h.assertTrue(ComputerSlots.processingSlots(computer) == 16 && ComputerSlots.appSlots(computer) == 4,
            "One rack has 16 processing slots and floor(16 / 4) = 4 app slots");
        if (app() != ComputerApp.HOME) {
            for (int i = 0; i < 3; i++) {
                openApp(boards.get(i), owner);
            }
            refresh(racks, boards);
            h.assertTrue(ComputerSlots.appsUsed(computer) == 3, "Three screens open three apps: used " + ComputerSlots.appsUsed(computer));
            computer.cooling().setCelsius(77);
            h.assertTrue(computer.computeLanes() == 12 && computer.ratedLanes() == 16 && ComputerSlots.appSlots(computer) == 3,
                "At 77 °C the rack runs at 80 %: 12 processing slots, 3 app slots: " + computer.computeLanes());
            openApp(boards.get(3), owner);
            refresh(racks, boards);
            h.assertTrue(ComputerSlots.appsUsed(computer) == 3 && boards.get(3).mode() == DisplayBoardBlockEntity.COMPUTER_HOME,
                "A hot rack refuses a new app and closes none: used " + ComputerSlots.appsUsed(computer));
            startMenu(boards.get(3), owner, 3);
            refresh(racks, boards);
            h.assertTrue(boards.get(3).startPage() == DisplayBoardBlockEntity.PAGE_SYSTEM
                && boards.get(3).startRows().stream().anyMatch(row -> row.text().getString().contains("80%")), "System information names the slowdown");
            click(boards.get(3), owner, ComputerApp.startPageBack(1, 1));
            click(boards.get(3), owner, ComputerApp.startMenuEntry(1, 1, 2));
            refresh(racks, boards);
            h.assertTrue(boards.get(3).startPage() == DisplayBoardBlockEntity.PAGE_RUNNING && boards.get(3).startRows().size() == 4,
                "Running apps lists a count and the three open apps: " + boards.get(3).startRows().size());
            click(boards.get(3), owner, ComputerApp.startPageButton(1, 1, 1));
            refresh(racks, boards);
            h.assertTrue(boards.get(0).mode() == DisplayBoardBlockEntity.COMPUTER_HOME && ComputerSlots.appsUsed(computer) == 2,
                "Closing the oldest app from the running list frees its slot");
            click(boards.get(3), owner, 0.5, 0.995);
            openApp(boards.get(3), owner);
            refresh(racks, boards);
            h.assertTrue(ComputerSlots.appsUsed(computer) == 3, "With a free slot the app opens");
            var usage = ComputerPower.usage(h.getLevel(), computer.getBlockPos());
            h.assertTrue(usage != null && usage.appsUsed() == 3 && usage.appSlots() == 3 && usage.screensUsed() == SLOTS
                && usage.displaySlots() == SLOTS, "Add-ons read the slots: " + usage);
        }
        computer.cooling().setCelsius(95);
        h.runAfterDelay(3, () -> {
            h.assertTrue(!computer.powerRequested() && computer.cooling().locked()
                && HEARD.contains(computer.identity() + ":OVERHEAT"), "At 90 °C the rack stops and add-ons hear OVERHEAT: " + HEARD);
            h.assertTrue(computer.changePower(owner, true) && !computer.powerRequested(),
                "The front button does not start a rack that has not cooled below 60 °C");
            computer.cooling().setCelsius(55);
            h.assertTrue(computer.changePower(owner, true) && computer.powerRequested(), "Once cooled it starts again");
            h.succeed();
        });
    }

    @GameTest(template = "test_computer", timeoutTicks = 220)
    public static void opticalFiberJoinsRacksOfDifferentOwnersIntoOneComputer(GameTestHelper h) {
        var first = player(h, "FiberOwnerA");
        var second = player(h, "FiberOwnerB");
        var a = ComputerFixtures.rack(h, TERMINAL, Direction.SOUTH, first);
        var b = ComputerFixtures.rack(h, SECOND, Direction.SOUTH, second);
        // Only the first rack is wired: the second stops after the load grace and an outage, and its slots leave the sum.
        ComputerFixtures.battery(h, new BlockPos(18, 2, 12), 25, a.getBlockPos());
        a.relink();
        h.assertTrue(a.linkedComputers().size() == 1 && ComputerSlots.appSlots(a) == 4, "Racks side by side without fiber stay apart");
        h.setBlock(new BlockPos(13, 2, 15), CTBlocks.OPTICAL_FIBER.get());
        h.setBlock(new BlockPos(14, 2, 15), CTBlocks.OPTICAL_FIBER.get());
        a.relink();
        b.relink();
        var racks = List.of(a, b);
        refresh(racks, List.of());
        h.assertTrue(a.linkedComputers().size() == 2 && b.linkedComputers().size() == 2, "Fiber joins racks placed by different players");
        h.assertTrue(ComputerSlots.processingSlots(a) == 32 && ComputerSlots.appSlots(a) == 8
            && ComputerSlots.displaySlots(a) == 2 * SLOTS, "The linked racks add up their slots");
        h.assertTrue(b.removeGpuCard().getCount() == 1 && ComputerSlots.capacity(a) == SLOTS
            && b.installGpuCard(new ItemStack(CTItems.GPU_CARD.get())) && ComputerSlots.capacity(a) == 2 * SLOTS,
            "A rack without a GPU card adds no screens; a card in either rack adds to the display slots");
        var boards = boards(h, 6);
        var tool = new ItemStack(CTItems.INFO_LINK_TOOL.get());
        for (int i = 0; i < boards.size(); i++) {
            register(h, first, tool, i < SLOTS ? TERMINAL : SECOND, boards.get(i));
        }
        refresh(racks, boards);
        boolean apps = app() != ComputerApp.HOME;
        if (apps) {
            for (var board : boards) {
                openApp(board, first);
            }
            refresh(racks, boards);
            h.assertTrue(ComputerSlots.appsUsed(a) == 6, "Six apps fit in the eight slots of two racks: " + ComputerSlots.appsUsed(a));
        }
        h.runAfterDelay(ControlComputerEntity.LOAD_GRACE_TICKS + ControlComputerEntity.OUTAGE_TICKS + 40, () -> {
            h.assertTrue(!b.powerRequested() && a.powered() && ComputerSlots.appSlots(a) == 4 && ComputerSlots.displaySlots(a) == SLOTS,
                "An outage of one rack takes away only its slots: b on=" + b.powerRequested() + " a=" + a.powered() + " apps="
                    + ComputerSlots.appSlots(a) + " display=" + ComputerSlots.displaySlots(a));
            h.assertTrue(ComputerSlots.appsUsed(a) == (apps ? 4 : 0), "The apps of the stopped rack's screens close: " + ComputerSlots.appsUsed(a));
            h.succeed();
        });
    }
}
