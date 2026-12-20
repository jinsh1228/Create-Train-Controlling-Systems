package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTItems;

import net.createtraincontrol.lcd.DisplayPanel;

import net.createfrontier.screen.DisplayContent;

import net.createtraincontrol.lcd.*;

import net.createfrontier.registry.FSItems;
import net.createfrontier.registry.FSBlocks;
import net.createfrontier.CreateFrontier;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.content.contraptions.bearing.BearingContraption;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.decoration.slidingDoor.DoorControl;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.createtraincontrol.lcd.block.LcdBlock;
import net.createtraincontrol.lcd.block.LcdBlockEntity;
import net.createtraincontrol.lcd.network.TrainDataPayload;
import net.createtraincontrol.lcd.train.StationDoors;
import net.createtraincontrol.lcd.train.StationNames;
import net.createtraincontrol.lcd.train.TrainJourney;
import net.createtraincontrol.lcd.train.TrainSnapshot;

import java.util.List;
import java.util.UUID;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TrainLcdGameTests {
    @GameTest(template = "test_empty")
    public static void wrenchRemovesCasingAndAllowsReplacementWithoutLosingDisplaySettings(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "LCDWrenchTest"));
        player.setGameMode(GameType.SURVIVAL);
        for (LcdBlock block : List.of(CTBlocks.TRAIN_LCD.get(), CTBlocks.TRAIN_LCD_BASE.get())) {
            player.getInventory().clearContent();
            BlockPos local = new BlockPos(3, 3, 3);
            BlockPos pos = helper.absolutePos(local);
            var state = block.defaultBlockState().setValue(LcdBlock.FACING, Direction.NORTH);
            helper.setBlock(local, state);
            var lcd = (LcdBlockEntity) helper.getBlockEntity(local);
            var panels = List.of(DisplayPanel.DEFAULT.withContent(new DisplayContent("create_train_controlling_systems:clock", "{}")));
            lcd.setPanels(panels);
            lcd.setBrightness(40);
            player.setPos(Vec3.atCenterOf(pos).add(0, 0, -2));
            var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
            var oak = new ItemStack(Blocks.OAK_PLANKS);
            player.setItemInHand(InteractionHand.MAIN_HAND, oak);
            helper.assertTrue(state.useItemOn(oak, level, player, InteractionHand.MAIN_HAND, hit) == ItemInteractionResult.SUCCESS
                    && oak.isEmpty(), "Applying casing must consume one block in survival");
            var wrench = AllItems.WRENCH.asStack();
            player.setItemInHand(InteractionHand.MAIN_HAND, wrench);
            helper.assertTrue(player.gameMode.useItemOn(player, level, wrench, InteractionHand.MAIN_HAND, hit).consumesAction(),
                    "Normal wrench click must be handled");
            helper.assertTrue(!lcd.hasCustomMaterial() && lcd.getConsumedItem().isEmpty(), "Normal wrench click must remove casing");
            helper.assertTrue(player.getInventory().countItem(Blocks.OAK_PLANKS.asItem()) == 1, "Return exactly one casing block");
            helper.assertTrue(level.getBlockState(pos).equals(state), "Removing casing must not rotate or remove the LCD");
            var copper = new ItemStack(Blocks.COPPER_BLOCK);
            player.setItemInHand(InteractionHand.MAIN_HAND, copper);
            helper.assertTrue(state.useItemOn(copper, level, player, InteractionHand.MAIN_HAND, hit) == ItemInteractionResult.SUCCESS
                    && copper.isEmpty() && lcd.getMaterial().is(Blocks.COPPER_BLOCK), "A different casing must now be accepted");
            player.setItemInHand(InteractionHand.MAIN_HAND, wrench);
            var front = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
            player.gameMode.useItemOn(player, level, wrench, InteractionHand.MAIN_HAND, front);
            helper.assertTrue(!lcd.hasCustomMaterial() && player.getInventory().countItem(Blocks.COPPER_BLOCK.asItem()) == 1,
                    "A wrench click on the front, where the value boxes were, must also return casing exactly once");
            helper.assertTrue(lcd.brightness() == 40 && lcd.panels().equals(panels), "Casing replacement must preserve brightness and panels");
            player.gameMode.useItemOn(player, level, wrench, InteractionHand.MAIN_HAND, hit);
            helper.assertTrue(!level.getBlockState(pos).equals(state) && level.getBlockEntity(pos) == lcd,
                    "A bare LCD must still rotate without replacing its block entity");
            helper.assertTrue(player.getInventory().countItem(Blocks.COPPER_BLOCK.asItem()) == 1, "Further clicks must not duplicate casing");
            player.setShiftKeyDown(true);
            player.gameMode.useItemOn(player, level, wrench, InteractionHand.MAIN_HAND, hit);
            helper.assertTrue(level.isEmptyBlock(pos), "Sneak wrench must still recover a bare LCD");
            player.setShiftKeyDown(false);
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void navigatorClockIsOptional(GameTestHelper helper) {
        if (!net.neoforged.fml.ModList.get().isLoaded("createrailwaysnavigator")) {
            helper.assertTrue(net.createtraincontrol.lcd.compat.RailwaysNavigator.clock() == null, "Missing Navigator must select PC time without loading optional classes");
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty", timeoutTicks = 120)
    public static void readsCreateStationDoorSettingsAndRefreshesChanges(GameTestHelper helper) {
        for (int x = 1; x <= 5; x++) {
            helper.setBlock(new BlockPos(x, 2, 4), AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO));
        }
        BlockPos pos = new BlockPos(3, 3, 2);
        helper.setBlock(pos, AllBlocks.TRACK_STATION.getDefaultState());
        StationBlockEntity block = (StationBlockEntity) helper.getBlockEntity(pos);
        var tag = block.saveWithoutMetadata(helper.getLevel().registryAccess());
        tag.put("TargetTrack", NbtUtils.writeBlockPos(new BlockPos(0, -1, 2)));
        tag.putBoolean("TargetDirection", false);
        block.loadWithComponents(tag, helper.getLevel().registryAccess());
        block.doorControls.set(DoorControl.NORTH);
        helper.succeedWhen(() -> {
            var station = block.edgePoint.getEdgePoint();
            helper.assertTrue(station != null, "Create station must attach to its track graph");
            var graph = Create.RAILWAYS.trackNetworks.values().stream()
                    .filter(candidate -> candidate.getPoint(EdgePointType.STATION, station.id) != null).findFirst().orElseThrow();
            var doors = StationDoors.get(helper.getLevel().getServer());
            doors.refresh(helper.getLevel().getServer());
            var data = TrainSnapshot.station(station, graph, doors).getAsJsonObject("doors");
            helper.assertTrue(data.get("mode").getAsString().equals("north"), "API must read Create's configured direction");
            helper.assertTrue(data.get("side").getAsString().equals("left"), "North opens left for an eastbound arrival");
            helper.assertTrue(data.get("source").getAsString().equals("live"), "Loaded station must report live settings");
            var train = new Train(UUID.randomUUID(), UUID.randomUUID(), graph, List.of(), List.of(), true, 0);
            var schedule = new Schedule();
            var entry = new ScheduleEntry();
            var destination = new DestinationInstruction();
            destination.getData().putString("Text", station.name);
            entry.instruction = destination;
            schedule.entries.add(entry);
            train.runtime.setSchedule(schedule, false);
            train.runtime.paused = true;
            var journey = new TrainJourney();
            var names = new StationNames();
            names.set(station.name, new StationNames.Spellings("中央", "ちゅうおう", ""));
            var planned = TrainSnapshot.create(train, journey, 0, doors, names);
            var spelled = planned.getAsJsonObject("stationNames").getAsJsonObject(station.name);
            helper.assertTrue(spelled.get("kanji").getAsString().equals("中央") && spelled.get("kana").getAsString().equals("ちゅうおう")
                    && spelled.get("en").isJsonNull(), "Spellings of a scheduled station must reach the train API; a blank one stays null");
            // Every filter below matches this one station, so each becomes its own entry of the longest spellings.
            names.set(station.name, new StationNames.Spellings("駅".repeat(64), "え".repeat(64), "S".repeat(64)));
            var longSchedule = new Schedule();
            for (int index = 0; index < 80; index++) {
                var stop = new DestinationInstruction();
                stop.getData().putString("Text", station.name + "*".repeat(index));
                var scheduled = new ScheduleEntry();
                scheduled.instruction = stop;
                longSchedule.entries.add(scheduled);
            }
            var longTrain = new Train(UUID.randomUUID(), UUID.randomUUID(), graph, List.of(), List.of(), true, 0);
            longTrain.runtime.setSchedule(longSchedule, false);
            longTrain.runtime.paused = true;
            var bounded = TrainSnapshot.create(longTrain, new TrainJourney(), 0, doors, names);
            int listed = bounded.getAsJsonObject("stationNames").size();
            helper.assertTrue(listed > 0 && listed < 80 && bounded.toString().length() <= TrainDataPayload.MAX_LENGTH - 1024,
                    "Spellings must stop where the train payload would outgrow its limit, got " + listed + " in " + bounded.toString().length());
            names.set(station.name, StationNames.Spellings.NONE);
            helper.assertTrue(TrainSnapshot.create(train, journey, 0, doors, names).getAsJsonObject("stationNames").size() == 0,
                    "A station without spellings must not be listed");
            helper.assertTrue(planned.getAsJsonObject("nextStation").get("doors").equals(data), "Planned next station must include door settings");
            helper.assertTrue(planned.getAsJsonObject("schedule").getAsJsonArray("stops").get(0).getAsJsonObject().get("doors").equals(data), "Schedule stops must include door settings");
            helper.assertTrue(planned.getAsJsonObject("schedule").getAsJsonArray("stops").get(0).getAsJsonObject().get("outgoingColor").isJsonNull(),
                    "A schedule without configured section colours leaves the colour unknown");
            train.navigation.destination = station;
            train.currentStation = station.id;
            train.currentlyBackwards = true;
            journey.observe(null, 0);
            journey.observe(TrainSnapshot.station(station, graph, doors), 1);
            var arrived = TrainSnapshot.create(train, journey, 1, doors, names);
            helper.assertTrue(arrived.getAsJsonObject("nextStation").get("doors").equals(data), "Resolved next station must include door settings");
            helper.assertTrue(arrived.getAsJsonObject("currentStation").get("doors").equals(data), "Arrival-relative side must not flip when reversing");
            helper.assertTrue(arrived.getAsJsonObject("lastArrival").getAsJsonObject("station").get("doors").equals(data), "Arrival history must retain observed door settings");
            block.doorControls.set(DoorControl.SOUTH);
            doors.refresh(helper.getLevel().getServer());
            helper.assertTrue(doors.at(station, graph).get("side").getAsString().equals("right"), "Station setting edits must replace cached values");
            block.doorControls.set(DoorControl.NONE);
            doors.refresh(helper.getLevel().getServer());
            helper.assertTrue(doors.at(station, graph).get("side").getAsString().equals("none"), "Disabled doors must not be reported as unknown");
        });
    }

    @GameTest(template = "test_empty")
    public static void preservesScreenAndCasingThroughCreateAssembly(GameTestHelper helper) {
        BlockPos local = new BlockPos(3, 3, 3);
        helper.setBlock(local, CTBlocks.TRAIN_LCD.get().defaultBlockState().setValue(LcdBlock.FACING, Direction.NORTH));
        LcdBlockEntity lcd = (LcdBlockEntity) helper.getBlockEntity(local);
        var content = new DisplayContent("create_train_controlling_systems:clock", "{\"nextStation\":\"Foundry\"}");
        var legacy = new CompoundTag();
        legacy.putString("Screen", content.screen());
        legacy.putString("Data", content.data());
        lcd.loadWithComponents(legacy, helper.getLevel().registryAccess());
        helper.assertTrue(lcd.brightness() == 100, "Legacy LCDs must retain full brightness");
        lcd.setBrightness(-1);
        helper.assertTrue(lcd.brightness() == 0, "Brightness must not go below zero");
        lcd.setBrightness(101);
        helper.assertTrue(lcd.brightness() == 100, "Brightness must not exceed 100 percent");
        var layout = List.of(DisplayPanel.DEFAULT.withContent(content));
        helper.assertTrue(lcd.panels().equals(layout), "Legacy screen and JSON must migrate to the original geometry");
        var oldState = NbtUtils.writeBlockState(lcd.getBlockState());
        oldState.getCompound("Properties").remove("thickness");
        oldState.getCompound("Properties").remove("top_thickness");
        helper.assertTrue(NbtUtils.readBlockState(helper.getLevel().holderLookup(Registries.BLOCK), oldState)
                .getValue(LcdBlock.THICKNESS) == 4, "Legacy block states must keep their original thickness");
        oldState.getCompound("Properties").putString("thickness", "7");
        var restoredState = NbtUtils.readBlockState(helper.getLevel().holderLookup(Registries.BLOCK), oldState);
        var oldMount = new LcdBlockEntity(helper.absolutePos(local), restoredState);
        helper.assertTrue(oldMount.baseThickness() == 7 && oldMount.topThickness() == 7,
                "Previously edited mounts must retain the same depth at both ends");
        var oldLayout = lcd.saveWithoutMetadata(helper.getLevel().registryAccess());
        var oldPanel = oldLayout.getList("Panels", Tag.TAG_COMPOUND).getCompound(0);
        oldPanel.remove("Thickness");
        oldPanel.remove("Depth");
        lcd.loadWithComponents(oldLayout, helper.getLevel().registryAccess());
        helper.assertTrue(lcd.panels().equals(layout), "Saved panels without depth fields must keep their original geometry");
        lcd.setPanels(List.of(layout.getFirst(), DisplayPanel.DEFAULT));
        var drops = Block.getDrops(lcd.getBlockState(), helper.getLevel(), helper.absolutePos(local), lcd);
        helper.assertTrue(drops.stream().filter(stack -> stack.is(CTItems.TRAIN_LCD_SCREEN.get()))
                .mapToInt(ItemStack::getCount).sum() == 1, "Only extra displays should drop from a legacy LCD");
        lcd.setPanels(layout);
        var player = FakePlayerFactory.getMinecraft(helper.getLevel());
        player.setPos(Vec3.atCenterOf(helper.absolutePos(local)).add(0, 0, -2));
        lcd.setBrightness(40);
        var safe = new CompoundTag();
        lcd.writeSafe(safe, helper.getLevel().registryAccess());
        helper.assertTrue(safe.getInt("Brightness") == 40, "Safe NBT must retain brightness");
        lcd.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
        lcd.setConsumedItem(new ItemStack(Blocks.OAK_PLANKS));
        var contraption = new BearingContraption(false, Direction.NORTH);
        try {
            helper.assertTrue(contraption.assemble(helper.getLevel(), helper.absolutePos(local).south()), "LCD must assemble");
        } catch (Exception exception) {
            throw new AssertionError("LCD assembly failed", exception);
        }
        contraption.getStorage().initialize();
        var restored = new BearingContraption();
        restored.readNBT(helper.getLevel(), contraption.writeNBT(helper.getLevel().registryAccess(), false), false);
        var block = restored.getBlocks().get(BlockPos.ZERO);
        helper.assertTrue(block != null, "LCD must survive contraption serialization");
        var saved = new LcdBlockEntity(helper.absolutePos(local), block.state());
        saved.setLevel(helper.getLevel());
        saved.loadWithComponents(block.nbt(), helper.getLevel().registryAccess());
        helper.assertTrue(saved.panels().equals(layout), "Display layout and contents must survive assembly");
        helper.assertTrue(saved.getMaterial().is(Blocks.OAK_PLANKS), "Casing must survive assembly");
        helper.assertTrue(saved.brightness() == 40, "Brightness must survive assembly and serialization");
        restored.addBlocksToWorld(helper.getLevel(), new StructureTransform(helper.absolutePos(local.east()), 0, 0, 0));
        helper.assertTrue(helper.getBlockEntity(local.east()) instanceof LcdBlockEntity placed && placed.brightness() == 40,
                "Brightness must survive disassembly");
        var invalid = new CompoundTag();
        invalid.putInt("ScrollValue", -400);
        saved.loadWithComponents(invalid, helper.getLevel().registryAccess());
        helper.assertTrue(saved.brightness() == 0, "Invalid saved brightness must be clamped");
        invalid.putInt("ScrollValue", 400);
        saved.loadWithComponents(invalid, helper.getLevel().registryAccess());
        helper.assertTrue(saved.brightness() == 100, "Invalid saved brightness must not overexpose the display");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void preservesMultipleDisplaysThroughCreateAssembly(GameTestHelper helper) {
        BlockPos local = new BlockPos(3, 3, 3);
        helper.setBlock(local, CTBlocks.TRAIN_LCD_BASE.get().defaultBlockState().setValue(LcdBlock.FACING, Direction.NORTH));
        LcdBlockEntity lcd = (LcdBlockEntity) helper.getBlockEntity(local);
        var panels = List.of(
                new DisplayPanel(new DisplayContent("create_train_controlling_systems:clock", "{}"), 3, 8, 5, 6, 0, 15, 0, 3.5f, 5),
                new DisplayPanel(new DisplayContent("create_train_controlling_systems:welcome", "{\"service\":\"LOCAL\"}"), 12, 9, 10, 5, 20, 0, -10, 4, -2.5f));
        lcd.setPanels(panels);
        BlockPos absolute = helper.absolutePos(local);
        helper.assertTrue(lcd.baseThickness() == 4, "LCD base must default to its legacy thickness");
        for (Direction direction : Direction.values()) {
            var state = CTBlocks.TRAIN_LCD_BASE.get().defaultBlockState().setValue(LcdBlock.FACING, direction).setValue(LcdBlock.THICKNESS, 10);
            var bounds = state.getShape(helper.getLevel(), absolute).bounds();
            double depth = switch (direction.getAxis()) {
                case X -> bounds.getXsize();
                case Y -> bounds.getYsize();
                case Z -> bounds.getZsize();
            };
            helper.assertTrue(Math.abs(depth - 10.0 / 16) < 0.0001, "Base collision thickness must follow its facing");
        }
        var topTip = CTBlocks.TRAIN_LCD_BASE.get().defaultBlockState().setValue(LcdBlock.FACING, Direction.NORTH)
                .setValue(LcdBlock.THICKNESS, 12).setValue(LcdBlock.TOP_THICKNESS, 1);
        var bottomTip = CTBlocks.TRAIN_LCD_BASE.get().defaultBlockState().setValue(LcdBlock.FACING, Direction.NORTH)
                .setValue(LcdBlock.THICKNESS, 0).setValue(LcdBlock.TOP_THICKNESS, 13);
        helper.assertTrue(topTip.getShape(helper.getLevel(), absolute).toAabbs().stream()
                .anyMatch(box -> box.contains(0.5, 12.5 / 16, 15.7 / 16)), "The thin upper end must have collision");
        helper.assertTrue(bottomTip.getShape(helper.getLevel(), absolute).toAabbs().stream()
                .anyMatch(box -> box.contains(0.5, 3.5 / 16, 15.7 / 16)), "The thin lower end must have collision");
        helper.getLevel().getServer().getCommands().performPrefixedCommand(
                helper.getLevel().getServer().createCommandSourceStack().withLevel(helper.getLevel()).withPermission(2),
                "cfslcd panel_data " + absolute.getX() + " " + absolute.getY() + " " + absolute.getZ()
                        + " 2 {\"service\":\"EXPRESS\"}");
        panels = List.of(panels.getFirst(), panels.get(1).withContent(new DisplayContent("create_train_controlling_systems:welcome", "{\"service\":\"EXPRESS\"}")));
        helper.assertTrue(lcd.panels().equals(panels), "Command must update only the selected display");
        var drops = Block.getDrops(lcd.getBlockState(), helper.getLevel(), helper.absolutePos(local), lcd);
        helper.assertTrue(drops.stream().filter(stack -> stack.is(CTItems.TRAIN_LCD_SCREEN.get()))
                .mapToInt(ItemStack::getCount).sum() == 2, "All displays should drop from a base");
        assertTriangularMountRoundTrip(helper, local, lcd, panels, 10, 0);
        helper.setBlock(local.east(), Blocks.AIR);
        assertTriangularMountRoundTrip(helper, local, lcd, panels, 0, 10);
        helper.succeed();
    }

    private static void assertTriangularMountRoundTrip(GameTestHelper helper, BlockPos local, LcdBlockEntity lcd,
                                                       List<DisplayPanel> panels, int bottom, int top) {
        helper.getLevel().setBlockAndUpdate(helper.absolutePos(local), lcd.getBlockState()
                .setValue(LcdBlock.THICKNESS, bottom).setValue(LcdBlock.TOP_THICKNESS, top + 1));
        helper.assertTrue(helper.getBlockEntity(local) == lcd && lcd.panels().equals(panels),
                "Changing the base thickness must keep the block entity and its panels");
        var contraption = new BearingContraption(false, Direction.NORTH);
        try {
            helper.assertTrue(contraption.assemble(helper.getLevel(), helper.absolutePos(local).south()), "LCD base must assemble");
        } catch (Exception exception) {
            throw new AssertionError("LCD base assembly failed", exception);
        }
        contraption.getStorage().initialize();
        var restored = new BearingContraption();
        restored.readNBT(helper.getLevel(), contraption.writeNBT(helper.getLevel().registryAccess(), false), false);
        var block = restored.getBlocks().get(BlockPos.ZERO);
        helper.assertTrue(block != null, "LCD base must survive contraption serialization");
        var saved = new LcdBlockEntity(helper.absolutePos(local), block.state());
        saved.setLevel(helper.getLevel());
        saved.loadWithComponents(block.nbt(), helper.getLevel().registryAccess());
        helper.assertTrue(saved.panels().equals(panels), "All display contents and geometry must survive assembly");
        helper.assertTrue(saved.baseThickness() == bottom && saved.topThickness() == top,
                "Both mount depths must survive assembly");
        BlockPos target = local.east();
        restored.addBlocksToWorld(helper.getLevel(), new StructureTransform(helper.absolutePos(target), 0, 0, 0));
        helper.assertTrue(helper.getBlockEntity(target) instanceof LcdBlockEntity placed
                        && placed.baseThickness() == bottom && placed.topThickness() == top && placed.panels().equals(panels),
                "Base thickness and panel geometry must survive disassembly");
    }
}
