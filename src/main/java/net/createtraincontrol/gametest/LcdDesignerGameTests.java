package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTItems;

import java.util.List;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import net.createfrontier.CreateFrontier;
import net.createfrontier.screen.DisplayContent;
import net.createtraincontrol.lcd.DisplayPanel;
import net.createtraincontrol.lcd.LcdMountBounds;
import net.createtraincontrol.lcd.block.LcdBlock;
import net.createtraincontrol.lcd.block.LcdBlockEntity;
import net.createtraincontrol.lcd.network.SetLayoutPayload;
import net.createfrontier.registry.FSBlocks;
import net.createfrontier.registry.FSItems;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LcdDesignerGameTests {
    private static LcdBlockEntity lcd(GameTestHelper h) {
        BlockPos local = new BlockPos(3, 2, 3);
        h.setBlock(local, CTBlocks.TRAIN_LCD.get());
        return (LcdBlockEntity) h.getBlockEntity(local);
    }

    @GameTest(template = "test_empty")
    public static void appliesAndPersistsLayoutWhileRejectingAStaleEditor(GameTestHelper h) {
        var lcd = lcd(h);
        var player = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "LcdDesigner"));
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.setPos(Vec3.atCenterOf(lcd.getBlockPos()).add(0, 0, -2));
        player.getInventory().add(new ItemStack(CTItems.TRAIN_LCD_SCREEN.get()));
        var added = new DisplayPanel(new DisplayContent("create_train_controlling_systems:clock", "{}"), 24, 8, 20, 7, 12, 4, 2, 1, -1);
        var payload = SetLayoutPayload.create(lcd.getBlockPos(), lcd.panels(), List.of(DisplayPanel.DEFAULT, added), 4, 2, 4, 3);
        h.assertTrue(payload.apply(player) == null, "A valid designer draft must be acknowledged");
        h.assertTrue(player.getInventory().countItem(CTItems.TRAIN_LCD_SCREEN.get()) == 0, "Adding a display costs exactly one item");
        h.assertTrue(lcd.panels().getLast().equals(added) && lcd.topThickness() == 3 && lcd.baseThickness() == 2, "Geometry and mount depth apply together");
        h.assertTrue(payload.apply(player) != null && lcd.panels().size() == 2, "A stale editor cannot apply or consume items again");
        var tag = lcd.saveWithFullMetadata(h.getLevel().registryAccess());
        lcd.loadWithComponents(tag, h.getLevel().registryAccess());
        h.assertTrue(lcd.panels().equals(List.of(DisplayPanel.DEFAULT, added)), "Applied geometry survives saved-data reload");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void printedDisplaysCostNoItemAndKeepTheirSettings(GameTestHelper h) {
        var lcd = lcd(h);
        var player = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "LcdPrinter"));
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.setPos(Vec3.atCenterOf(lcd.getBlockPos()).add(0, 0, -2));
        var item = CTItems.TRAIN_LCD_SCREEN.get();
        // An ordinary player may print the JR West header with a font, and show the LED rows on the included display.
        var sign = new DisplayPanel(new DisplayContent("create_train_controlling_systems:jrw_led_departures",
                "{\"part\":\"sign\",\"fonts\":{\"headingEn\":\"mypack:serif\"}}"), 8, 13.25f, 46, 4.5f, 0, 0, 0, 0, 0, true);
        var led = new DisplayPanel(new DisplayContent("create_train_controlling_systems:jrw_led_departures", "{\"part\":\"led\"}"), 8, 5.5f, 46, 10, 0, 0, 0);
        var printed = SetLayoutPayload.create(lcd.getBlockPos(), lcd.panels(), List.of(sign, led), 4, 4, 4, 4);
        h.assertTrue(printed.apply(player) == null && lcd.panels().equals(List.of(sign, led)),
                "A printed display needs no LCD display item beside the one the train LCD includes");
        h.assertTrue(lcd.extraDisplayCount() == 0, "A printed display holds no item to drop");
        var tag = lcd.saveWithFullMetadata(h.getLevel().registryAccess());
        lcd.loadWithComponents(tag, h.getLevel().registryAccess());
        h.assertTrue(lcd.panels().getFirst().printed() && !lcd.panels().getLast().printed(), "Printing survives saved-data reload");
        // Making the printed header an LCD display costs one item, and printing it again returns that item.
        var screen = SetLayoutPayload.create(lcd.getBlockPos(), lcd.panels(), List.of(sign.withPrinted(false), led), 4, 4, 4, 4);
        h.assertTrue(screen.apply(player) != null && lcd.panels().getFirst().printed(), "An LCD display still needs its item");
        player.getInventory().add(new ItemStack(item));
        h.assertTrue(screen.apply(player) == null && player.getInventory().countItem(item) == 0 && lcd.extraDisplayCount() == 1,
                "Turning a printed display into an LCD display takes one item");
        var back = SetLayoutPayload.create(lcd.getBlockPos(), lcd.panels(), List.of(sign, led), 4, 4, 4, 4);
        h.assertTrue(back.apply(player) == null && player.getInventory().countItem(item) == 1 && lcd.extraDisplayCount() == 0,
                "Printing an LCD display returns its item");
        // Pulling a printed display off by hand returns nothing.
        lcd.select(0);
        lcd.detach(player);
        h.assertTrue(player.getInventory().countItem(item) == 1 && lcd.panels().equals(List.of(led)), "A printed display returns no item");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void anOrdinaryPlayerPrintsAPlatformNumberedHeader(GameTestHelper h) {
        var lcd = lcd(h);
        var player = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "LcdPlatform"));
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.setPos(Vec3.atCenterOf(lcd.getBlockPos()).add(0, 0, -2));
        String board = "create_train_controlling_systems:jre_led_platform_departures";
        var sign = new DisplayPanel(new DisplayContent(board, "{\"part\":\"sign\",\"platform\":\"10\",\"line\":{\"name\":\"東海道線\",\"letter\":\"JT\"}}"),
                8, 13.5f, 48, 6, 0, 0, 0, 0, 0, true);
        var led = new DisplayPanel(new DisplayContent(board, "{\"part\":\"led\"}"), 9.25f, 7.375f, 40, 6.25f, 0, 0, 0);
        var payload = SetLayoutPayload.create(lcd.getBlockPos(), lcd.panels(), List.of(sign, led), 4, 4, 4, 4);
        h.assertTrue(payload.apply(player) == null && lcd.panels().equals(List.of(sign, led)),
                "An ordinary player may print the platform number, line and direction of the JR East board");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void rejectsUnpaidRestrictedAndDistantDraftsWithoutMutation(GameTestHelper h) {
        var lcd = lcd(h);
        var player = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "LcdUnpaid"));
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.setPos(Vec3.atCenterOf(lcd.getBlockPos()).add(0, 0, -2));
        var original = lcd.panels();
        var unpaid = SetLayoutPayload.create(lcd.getBlockPos(), original, List.of(DisplayPanel.DEFAULT, DisplayPanel.DEFAULT), 4, 2, 4, 2);
        h.assertTrue(unpaid.apply(player) != null && lcd.panels().equals(original) && lcd.baseThickness() == 4, "Unpaid edits do not change the LCD");
        var manual = DisplayPanel.DEFAULT.withContent(new DisplayContent("create_train_controlling_systems:welcome", "{\"destination\":\"Override\"}"));
        h.assertTrue(!player.hasPermissions(2), "The test player is not an operator");
        h.assertTrue(SetLayoutPayload.create(lcd.getBlockPos(), original, List.of(manual), 4, 4, 4, 4).apply(player) != null
                && lcd.panels().equals(original), "UI restoration does not allow ordinary players to override Navigator data");
        var station = DisplayPanel.DEFAULT.withContent(new DisplayContent("create_train_controlling_systems:departures",
                "{\"station\":{\"kind\":\"name\",\"value\":\"Central\"}}"));
        var allowed = SetLayoutPayload.create(lcd.getBlockPos(), original, List.of(station), 4, 4, 4, 4);
        player.setPos(Vec3.atCenterOf(lcd.getBlockPos()).add(100, 0, 0));
        h.assertTrue(allowed.apply(player) != null && lcd.panels().equals(original), "Remote drafts cannot edit a loaded LCD");
        player.setPos(Vec3.atCenterOf(lcd.getBlockPos()).add(0, 0, -2));
        h.assertTrue(allowed.apply(player) == null && lcd.panels().getFirst().equals(station), "Ordinary players may bind a departure board to a station");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void materialAndDisplayCostsAreValidatedBeforeEitherIsConsumed(GameTestHelper h) {
        var lcd = lcd(h);
        var player = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "LcdMaterial"));
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.setPos(Vec3.atCenterOf(lcd.getBlockPos()).add(0, 0, -2));
        player.getInventory().add(new ItemStack(CTItems.TRAIN_LCD_SCREEN.get()));
        var material = Blocks.COPPER_BLOCK.defaultBlockState();
        var draft = List.of(DisplayPanel.DEFAULT, DisplayPanel.DEFAULT);
        var payload = SetLayoutPayload.create(lcd.getBlockPos(), lcd.panels(), draft, 4, 4, 4, 4,
                lcd.getMaterial(), material, "minecraft:copper_block", 40, 1, new LcdMountBounds(-2, 18, 0, 16), 1);
        h.assertTrue(payload.apply(player) != null && lcd.panels().size() == 1 && lcd.brightness() == 100 && lcd.frame() == null
                && player.getInventory().countItem(CTItems.TRAIN_LCD_SCREEN.get()) == 1, "Missing casing material leaves both design and display items untouched");
        player.getInventory().add(new ItemStack(Blocks.COPPER_BLOCK));
        h.assertTrue(payload.apply(player) == null && lcd.getMaterial().is(Blocks.COPPER_BLOCK) && lcd.panels().size() == 2,
                "A complete material and layout edit applies");
        h.assertTrue(lcd.brightness() == 40 && lcd.selected() == 1, "The designer's brightness and selected display are applied with the layout");
        h.assertTrue(new LcdMountBounds(-2, 18, 0, 16).equals(lcd.frame()) && lcd.frame().equals(lcd.mountBounds()),
                "The designer's frame is applied with the layout and the mount is drawn with it: " + lcd.frame());
        h.assertTrue(player.getInventory().countItem(CTItems.TRAIN_LCD_SCREEN.get()) == 0
                && player.getInventory().countItem(Blocks.COPPER_BLOCK.asItem()) == 0, "Both costs are paid exactly once");
        h.assertTrue(payload.apply(player) != null && lcd.getConsumedItem().getCount() == 1, "Replaying a draft cannot duplicate casing");
        h.succeed();
    }
}
