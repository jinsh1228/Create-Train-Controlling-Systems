package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.util.Map;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.decoration.copycat.CopycatBlockEntity;
import net.createfrontier.CreateFrontier;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.TrainMass;
import net.createtraincontrol.train.TractionConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class TrainDecorationGameTests {
    private static double measured(GameTestHelper h, BlockPos relative) {
        var pos = h.absolutePos(relative);
        var be = h.getLevel().getBlockEntity(pos);
        var info = new StructureBlockInfo(pos, h.getBlockState(relative), be == null ? null : be.saveWithFullMetadata(h.getLevel().registryAccess()));
        return TrainMass.block(new TrainMass.View(h.getLevel(), Map.of(pos, info)), info);
    }

    private static double material(GameTestHelper h, BlockState state) {
        return TrainMass.rawKilograms(h.getLevel(), h.absolutePos(BlockPos.ZERO), state);
    }

    /** Body blocks weigh their solid material scaled to the configured hull plate. */
    private static double plate(GameTestHelper h, BlockState state) {
        return material(h, state) * TractionConfig.HULL_PLATE_METERS.get();
    }

    @GameTest(template = "test_empty")
    public static void createCopycatUsesItsMaterialButOnlyTheUnderfloorTopChangesMass(GameTestHelper h) {
        BlockPos panel = new BlockPos(2, 2, 2);
        h.setBlock(panel, AllBlocks.COPYCAT_PANEL.getDefaultState());
        var be = (CopycatBlockEntity)h.getBlockEntity(panel);
        be.setConsumedItem(Blocks.OAK_PLANKS.asItem().getDefaultInstance());
        be.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
        double wood = measured(h, panel);
        be.setConsumedItem(Blocks.IRON_BLOCK.asItem().getDefaultInstance());
        be.setMaterial(Blocks.IRON_BLOCK.defaultBlockState());
        double iron = measured(h, panel);
        h.assertTrue(iron > wood && Math.abs(wood - plate(h, Blocks.OAK_PLANKS.defaultBlockState()) * 3 / 16) < .001,
            "Create's real 3px panel NBT contributes its actual copied material mass: oak=" + wood + ", iron=" + iron + ", full oak=" + material(h, Blocks.OAK_PLANKS.defaultBlockState()));
        BlockPos engine = new BlockPos(5, 2, 2);
        h.setBlock(engine, CTBlocks.UNDERFLOOR_DIESEL.get());
        var floor = (CopycatBlockEntity)h.getBlockEntity(engine);
        floor.setConsumedItem(Blocks.OAK_PLANKS.asItem().getDefaultInstance());
        floor.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
        double oakEngine = measured(h, engine);
        floor.setConsumedItem(Blocks.IRON_BLOCK.asItem().getDefaultInstance());
        floor.setMaterial(Blocks.IRON_BLOCK.defaultBlockState());
        double ironEngine = measured(h, engine);
        double expectedDifference = (plate(h, Blocks.IRON_BLOCK.defaultBlockState()) - plate(h, Blocks.OAK_PLANKS.defaultBlockState())) / 8;
        h.assertTrue(oakEngine > wood && Math.abs(ironEngine - oakEngine - expectedDifference) < .001,
            "Changing an engine's floor material does not replace the weight of its machinery");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void bodyBlocksArePlateButMachinesAndBogeysKeepTheirMass(GameTestHelper h) {
        BlockPos wall = new BlockPos(1, 2, 1);
        h.setBlock(wall, Blocks.IRON_BLOCK);
        double hull = TractionConfig.HULL_PLATE_METERS.get();
        h.assertTrue(ModList.get().isLoaded("sable") || Math.abs(measured(h, wall) - 7_870 * hull) < .001 && Math.abs(material(h, Blocks.GLASS.defaultBlockState()) - 2_500) < .001,
            "A one-block iron wall weighs a real iron plate of the configured thickness: " + measured(h, wall) + " kg");
        BlockPos bogey = new BlockPos(3, 2, 1);
        h.setBlock(bogey, AllBlocks.SMALL_BOGEY.getDefaultState());
        h.assertTrue(measured(h, bogey) == TrainMass.BOGEY_KG, "A bogey keeps its frame and wheelset mass instead of a plate");
        BlockPos inverter = new BlockPos(5, 2, 1);
        h.setBlock(inverter, CTBlocks.UNDERFLOOR_SIC.get());
        double top = measured(h, inverter) - net.createtraincontrol.train.UnderfloorKind.SIC.kilograms;
        h.assertTrue(top > 0 && top < 1_000 * hull, "An inverter keeps its machine mass and only its top plate is scaled: " + top + " kg");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void framedBlocksRestoreAndWeighBothCamos(GameTestHelper h) {
        if (ModList.get().isLoaded("framedblocks")) {
            Framed.check(h);
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void copycatsRestoreSeparateSlabAndBoardMaterials(GameTestHelper h) {
        if (ModList.get().isLoaded("copycats")) {
            Copycats.check(h);
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void sablePropertiesAreReadFromTheInstalledApi(GameTestHelper h) {
        if (ModList.get().isLoaded("sable")) {
            Sable.check(h);
        }
        h.succeed();
    }

    private static final class Framed {
        static void check(GameTestHelper h) {
            var pos = new BlockPos(3, 2, 3);
            var block = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("framedblocks", "framed_double_slab"));
            h.assertTrue(!block.defaultBlockState().isAir(), "FramedBlocks is actually installed");
            h.setBlock(pos, block);
            var be = (xfacthd.framedblocks.common.blockentity.doubled.FramedDoubleBlockEntity)h.getBlockEntity(pos);
            var factory = xfacthd.framedblocks.common.FBContent.FACTORY_BLOCK.get();
            be.setCamo(new xfacthd.framedblocks.api.camo.block.SimpleBlockCamoContainer(Blocks.OAK_PLANKS.defaultBlockState(), factory), false);
            be.setCamo(new xfacthd.framedblocks.api.camo.block.SimpleBlockCamoContainer(Blocks.IRON_BLOCK.defaultBlockState(), factory), true);
            double mass = measured(h, pos);
            double expected = (plate(h, Blocks.OAK_PLANKS.defaultBlockState()) + plate(h, Blocks.IRON_BLOCK.defaultBlockState())) / 2;
            h.assertTrue(Math.abs(mass - expected) < .001, "Both real FramedBlocks camo containers survive assembly NBT and contribute their half volumes");
            org.slf4j.LoggerFactory.getLogger(TrainDecorationGameTests.class).info("FRAMED MASS: mixed double slab {} kg", mass);
        }
    }

    private static final class Copycats {
        static void check(GameTestHelper h) {
            var pos = new BlockPos(3, 2, 3);
            var slab = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("copycats", "copycat_slab"));
            h.assertTrue(!slab.defaultBlockState().isAir(), "Copycats+ is actually installed");
            h.setBlock(pos, slab.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SLAB_TYPE,
                net.minecraft.world.level.block.state.properties.SlabType.DOUBLE));
            var be = (com.copycatsplus.copycats.foundation.copycat.multistate.IMultiStateCopycatBlockEntity)h.getBlockEntity(pos);
            apply(be, "bottom", Blocks.OAK_PLANKS.defaultBlockState());
            apply(be, "top", Blocks.IRON_BLOCK.defaultBlockState());
            double mass = measured(h, pos);
            double expected = (plate(h, Blocks.OAK_PLANKS.defaultBlockState()) + plate(h, Blocks.IRON_BLOCK.defaultBlockState())) / 2;
            h.assertTrue(Math.abs(mass - expected) < .001, "Real Copycats multi-material double slabs retain both materials and occupied volumes");
            var boardPos = new BlockPos(5, 2, 3);
            var board = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("copycats", "copycat_board"));
            var state = board.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.UP, true)
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.DOWN, true);
            h.setBlock(boardPos, state);
            var boards = (com.copycatsplus.copycats.foundation.copycat.multistate.IMultiStateCopycatBlockEntity)h.getBlockEntity(boardPos);
            apply(boards, "up", Blocks.OAK_PLANKS.defaultBlockState());
            apply(boards, "down", Blocks.IRON_BLOCK.defaultBlockState());
            double boardMass = measured(h, boardPos);
            double volume = TrainMass.volume(state.getShape(h.getLevel(), h.absolutePos(boardPos)));
            h.assertTrue(Math.abs(boardMass - expected * volume) < .001, "Overlapping Copycats board cells use the actual two thin panels, not two full blocks");
            org.slf4j.LoggerFactory.getLogger(TrainDecorationGameTests.class).info("COPYCATS MASS: mixed slab {} kg, two boards {} kg", mass, boardMass);
        }

        static void apply(com.copycatsplus.copycats.foundation.copycat.multistate.IMultiStateCopycatBlockEntity be, String property, BlockState material) {
            be.setConsumedItem(property, material.getBlock().asItem().getDefaultInstance());
            be.setMaterial(property, material);
        }
    }

    private static final class Sable {
        static void check(GameTestHelper h) {
            var state = Blocks.IRON_BLOCK.defaultBlockState();
            var pos = h.absolutePos(BlockPos.ZERO);
            double old = dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper.getMass(h.getLevel(), pos, state);
            org.slf4j.LoggerFactory.getLogger(TrainDecorationGameTests.class).info("SABLE MASS: iron {} oak {} glass {} kpg", old,
                dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper.getMass(h.getLevel(), pos, Blocks.OAK_PLANKS.defaultBlockState()),
                dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper.getMass(h.getLevel(), pos, Blocks.GLASS.defaultBlockState()));
            double custom = old + 3.25;
            try {
                change(custom);
                h.assertTrue(Math.abs(material(h, state) - custom * TractionConfig.MASS_UNIT_KG.get()) < .001,
                    "Changing Sable's real registered mass is reflected by CFS; the fallback constants are not being used");
            } finally {
                change(old);
            }
        }

        static void change(double mass) {
            var json = com.google.gson.JsonParser.parseString("{\"selector\":\"minecraft:iron_block\",\"properties\":{\"sable:mass\":" + mass + "}}");
            var definition = dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertiesDefinition.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, json).getOrThrow();
            dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertiesDefinitionLoader.applyToBlocks(definition);
        }
    }
}
