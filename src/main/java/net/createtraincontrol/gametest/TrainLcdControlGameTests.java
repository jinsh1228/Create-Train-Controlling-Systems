package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTDisplays;
import net.createtraincontrol.registry.CTItems;

import java.util.List;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.api.behaviour.display.DisplayTarget;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour;
import net.createfrontier.CreateFrontier;
import net.createfrontier.screen.DisplayContent;
import net.createtraincontrol.lcd.DisplayPanel;
import net.createtraincontrol.lcd.LcdMountBounds;
import net.createtraincontrol.lcd.block.LcdBlock;
import net.createtraincontrol.lcd.block.LcdBlockEntity;
import net.createfrontier.registry.FSBlocks;
import net.createfrontier.registry.FSDisplays;
import net.createfrontier.registry.FSItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** What the train LCD keeps outside its designer: displays are stuck on, pulled off, set by commands and links, and copied. */
@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TrainLcdControlGameTests {
    private static final BlockPos LOCAL = new BlockPos(3, 3, 3);

    private static Player survivor(GameTestHelper helper, String name, int displays) {
        var player = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), name));
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.setShiftKeyDown(false);
        player.setPos(Vec3.atCenterOf(helper.absolutePos(LOCAL)).add(0, 0, -2));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(CTItems.TRAIN_LCD_SCREEN.get(), displays));
        return player;
    }

    private static LcdBlockEntity place(GameTestHelper helper, Block block) {
        // Setting the same block again would keep the previous block entity.
        helper.setBlock(LOCAL, net.minecraft.world.level.block.Blocks.AIR);
        helper.setBlock(LOCAL, block.defaultBlockState().setValue(LcdBlock.FACING, Direction.NORTH));
        return (LcdBlockEntity) helper.getBlockEntity(LOCAL);
    }

    private static int displays(Player player) {
        return player.getInventory().countItem(CTItems.TRAIN_LCD_SCREEN.get());
    }

    @GameTest(template = "test_empty")
    public static void displaysAreStuckOnWithTheirItemAndPulledOffByHand(GameTestHelper helper) {
        var lcd = place(helper, CTBlocks.TRAIN_LCD_BASE.get());
        var player = survivor(helper, "LCDAttachTest", 2);
        BlockPos pos = helper.absolutePos(LOCAL);
        // The viewer's left quarter of the north face: world x is high there.
        var hit = new BlockHitResult(Vec3.atLowerCornerOf(pos).add(.75, .5, .25), Direction.NORTH, pos, false);
        var state = helper.getBlockState(LOCAL);
        helper.assertTrue(state.useItemOn(player.getMainHandItem(), helper.getLevel(), player, InteractionHand.MAIN_HAND, hit) == ItemInteractionResult.SUCCESS,
            "An LCD display item must stick onto the mount");
        helper.assertTrue(lcd.panels().size() == 1 && displays(player) == 1 && lcd.selected() == 0, "The first display must cost one item and be selected");
        helper.assertTrue(lcd.panels().getFirst().x() == 4 && lcd.panels().getFirst().y() == 8, "The display must sit where the mount was clicked: " + lcd.panels().getFirst());
        state.useItemOn(player.getMainHandItem(), helper.getLevel(), player, InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(lcd.panels().size() == 2 && displays(player) == 0 && lcd.selected() == 1, "The second display must cost the second item and be selected");

        player.setShiftKeyDown(true);
        state.useWithoutItem(helper.getLevel(), player, hit);
        helper.assertTrue(lcd.panels().size() == 1 && displays(player) == 1 && lcd.selected() == 0, "Sneaking with an empty hand must pull the selected display off and return it");
        player.setShiftKeyDown(false);
        state.useWithoutItem(helper.getLevel(), player, hit);
        helper.assertTrue(lcd.panels().size() == 1, "An empty hand without sneaking must leave the displays alone");

        // A complete train LCD includes its first display: taking it off returns nothing, putting it back costs nothing.
        var complete = place(helper, CTBlocks.TRAIN_LCD.get());
        var owner = survivor(helper, "LCDIncludedTest", 1);
        owner.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        owner.setShiftKeyDown(true);
        helper.getBlockState(LOCAL).useWithoutItem(helper.getLevel(), owner, hit);
        helper.assertTrue(complete.panels().isEmpty() && displays(owner) == 0, "The included display must not turn into an item");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void theMountHasNoWrenchValueBoxesAndKeepsItsSettings(GameTestHelper helper) {
        var lcd = place(helper, CTBlocks.TRAIN_LCD.get());
        var player = survivor(helper, "LCDValueTest", 1);
        lcd.attach(player, Vec3.atCenterOf(helper.absolutePos(LOCAL)));
        helper.assertTrue(lcd.panels().size() == 2 && lcd.selected() == 1, "Setup needs two displays with the second selected");
        helper.assertTrue(lcd.getAllBehaviours().stream().noneMatch(behaviour -> behaviour instanceof ValueSettingsBehaviour),
            "The designer is the only place for layout and brightness: the mount must not offer wrench value boxes");

        lcd.select(0);
        lcd.select(5);
        helper.assertTrue(lcd.selected() == 0, "Selecting a display that does not exist must be ignored");
        lcd.setScreen("create_train_controlling_systems:clock");
        helper.assertTrue(lcd.panels().getFirst().content().screen().equals("create_train_controlling_systems:clock")
            && lcd.panels().get(1).content().equals(DisplayPanel.DEFAULT_CONTENT), "Only the selected display must change its screen");

        lcd.setBrightness(40);
        var registries = helper.getLevel().registryAccess();
        var saved = lcd.saveWithoutMetadata(registries);
        helper.assertTrue(saved.getInt("Brightness") == 40, "The brightness must be saved");
        // A save from the time the brightness was a wrench value box.
        saved.remove("Brightness");
        saved.putInt("ScrollValue", 55);
        lcd.loadWithComponents(saved, registries);
        helper.assertTrue(lcd.brightness() == 55, "The brightness of an older save must be kept: " + lcd.brightness());
        helper.assertTrue(lcd.frame() == null && lcd.mountBounds().equals(LcdMountBounds.of(lcd.panels())),
            "A save without a frame must leave the mount following its displays");

        var frame = new LcdMountBounds(-4, 20, 1, 15);
        lcd.setFrame(frame);
        saved = lcd.saveWithoutMetadata(registries);
        lcd.setFrame(null);
        lcd.loadWithComponents(saved, registries);
        helper.assertTrue(frame.equals(lcd.frame()) && frame.equals(lcd.mountBounds()), "A frame set by hand must be saved and drawn: " + lcd.frame());
        try {
            lcd.setFrame(new LcdMountBounds(0, Float.NaN, 3, 13));
            helper.fail("A frame that is not a number must be refused");
        } catch (IllegalArgumentException expected) {
        }

        // A display larger than the mount stretches the mount behind all of it, and the mount is solid all over.
        lcd.setFrame(null);
        var before = lcd.panels();
        lcd.setPanels(List.of(new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 8, 8, 30, 20, 0, 0, 0)));
        var stretched = lcd.mountBounds();
        helper.assertTrue(stretched.minX() <= -7 && stretched.maxX() >= 23 && stretched.minY() <= -2 && stretched.maxY() >= 18,
            "The mount must reach behind a large display: " + stretched);
        var level = helper.getLevel();
        var pos = helper.absolutePos(LOCAL);
        var solid = helper.getBlockState(LOCAL).getCollisionShape(level, pos).bounds();
        var outline = helper.getBlockState(LOCAL).getShape(level, pos).bounds();
        helper.assertTrue(solid.equals(outline) && solid.getXsize() >= 30 / 16.0 && solid.getYsize() >= 20 / 16.0
            && solid.maxZ == 1 && solid.minZ < 1, "The mount must be solid where it is drawn: " + solid);
        // Far outside the block, where Minecraft looks for no block collision, the mount still stops a moving box.
        lcd.setFrame(new LcdMountBounds(-48, 16, 3, 13));
        var far = new net.minecraft.world.phys.AABB(pos.getX() + 3.4, pos.getY() + 0.4, pos.getZ() - 0.6,
            pos.getX() + 3.6, pos.getY() + 0.6, pos.getZ() - 0.4);
        var moved = net.minecraft.world.entity.Entity.collideBoundingBox(null, new net.minecraft.world.phys.Vec3(0, 0, 2), far, level, List.of());
        helper.assertTrue(moved.z < 1.9, "The mount must be solid three blocks beside its block: moved " + moved.z);
        lcd.setPanels(before);
        lcd.setFrame(frame);

        lcd.setMount(0, 9);
        lcd = (LcdBlockEntity) helper.getBlockEntity(LOCAL);
        helper.assertTrue(lcd.topThickness() == 0 && lcd.baseThickness() == 9 && lcd.panels().size() == 2 && lcd.brightness() == 55
            && frame.equals(lcd.frame()),
            "Reshaping the mount must keep the displays, the brightness and the frame");
        lcd.setMount(0, 0);
        helper.assertTrue(((LcdBlockEntity) helper.getBlockEntity(LOCAL)).baseThickness() == 9, "A mount without any depth must be refused");

        lcd.setStation(0, "Central");
        helper.assertTrue(lcd.panels().getFirst().content().data().equals("{\"station\":{\"kind\":\"name\",\"value\":\"Central\"}}"),
            "A station link must bind the display by station name: " + lcd.panels().getFirst().content().data());
        helper.assertTrue(DisplayTarget.get(helper.getLevel(), helper.absolutePos(LOCAL)) == CTDisplays.TRAIN_LCD.get(), "The LCD must be a Display Link target");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void clipboardCopiesALayoutAndChargesForItsDisplays(GameTestHelper helper) {
        var source = place(helper, CTBlocks.TRAIN_LCD_BASE.get());
        var wide = new DisplayPanel(new DisplayContent("create_train_controlling_systems:departures", "{\"station\":{\"kind\":\"name\",\"value\":\"Central\"}}"), 8, 8, 46, 11.5f, 0, 0, 0);
        var custom = DisplayPanel.DEFAULT.withContent(new DisplayContent("create_train_controlling_systems:welcome", "{\"destination\":\"Depot\"}"));
        source.setPanels(List.of(wide, DisplayPanel.DEFAULT));
        source.setMount(2, 6);
        source = (LcdBlockEntity) helper.getBlockEntity(LOCAL);
        source.setBrightness(60);
        var frame = new LcdMountBounds(-20, 36, 0, 16);
        source.setFrame(frame);
        var copy = new CompoundTag();
        var registries = helper.getLevel().registryAccess();
        helper.assertTrue(source.writeToClipboard(registries, copy, Direction.NORTH), "An LCD with displays must copy to a clipboard");
        source.setPanels(List.of(custom));
        var restricted = new CompoundTag();
        source.writeToClipboard(registries, restricted, Direction.NORTH);

        var target = place(helper, CTBlocks.TRAIN_LCD_BASE.get());
        var player = survivor(helper, "LCDClipboardTest", 1);
        helper.assertTrue(!target.writeToClipboard(registries, new CompoundTag(), Direction.NORTH), "A mount without displays must have nothing to copy");
        var paste = target;
        helper.assertTrue(!paste.readFromClipboard(registries, copy, player, Direction.NORTH, true) && target.panels().isEmpty(), "Pasting two displays with one item must be refused");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(CTItems.TRAIN_LCD_SCREEN.get(), 3));
        helper.assertTrue(paste.readFromClipboard(registries, copy, player, Direction.NORTH, true) && target.panels().isEmpty() && displays(player) == 3, "A simulated paste must not change anything");
        helper.assertTrue(paste.readFromClipboard(registries, copy, player, Direction.NORTH, false), "Pasting with enough items must succeed");
        target = (LcdBlockEntity) helper.getBlockEntity(LOCAL);
        helper.assertTrue(target.panels().equals(List.of(wide, DisplayPanel.DEFAULT)) && displays(player) == 1 && target.topThickness() == 2 && target.baseThickness() == 6
            && target.brightness() == 60 && frame.equals(target.frame()),
            "The paste must copy displays, a station binding, the mount with its frame and the brightness, and take two items");
        copy.remove("Brightness");
        copy.remove("Frame");
        target.setBrightness(30);
        helper.assertTrue(target.readFromClipboard(registries, copy, player, Direction.NORTH, false) && target.brightness() == 30,
            "A clipboard copied before the brightness was part of the copy must leave the brightness alone");
        helper.assertTrue(target.frame() == null, "A copy without a frame must return the mount to following its displays");
        helper.assertTrue(!target.readFromClipboard(registries, restricted, player, Direction.NORTH, true),
            "Display data only operators may write must not be pasted by an ordinary player");
        helper.succeed();
    }
}
