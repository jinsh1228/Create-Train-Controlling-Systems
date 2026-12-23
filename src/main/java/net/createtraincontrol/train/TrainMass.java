package net.createtraincontrol.train;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.george_vi.electroenergetics.CEETags;
import com.simibubi.create.content.decoration.copycat.CopycatBlockEntity;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import net.createtraincontrol.block.UnderfloorBlock;
import net.createtraincontrol.compat.train.CopycatsMass;
import net.createtraincontrol.compat.train.FramedMass;
import net.createtraincontrol.compat.train.SableMass;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.fml.ModList;

/** Assembly-only measurement. Stored material data is read without ticking or placing block entities. */
public final class TrainMass {
    /** One bogey frame with wheelsets, without traction motors. Game value. */
    public static final double BOGEY_KG = 6_000;
    /** Solid densities in kg/m3, checked in order. Blocks outside every class use fallbackBlockKilograms. */
    private static final List<Map.Entry<TagKey<net.minecraft.world.level.block.Block>, Double>> DENSITIES = List.of(
        Map.entry(tag("c", "storage_blocks/iron"), 7_870d),
        Map.entry(tag("c", "storage_blocks/steel"), 7_850d),
        Map.entry(tag("c", "storage_blocks/copper"), 8_960d),
        Map.entry(tag("c", "storage_blocks/gold"), 19_300d),
        Map.entry(tag("c", "storage_blocks/zinc"), 7_140d),
        Map.entry(tag("c", "storage_blocks/brass"), 8_500d),
        Map.entry(tag("c", "storage_blocks/aluminum"), 2_700d),
        Map.entry(tag("c", "storage_blocks/lead"), 11_340d),
        Map.entry(tag("create", "casing"), 7_850d),
        Map.entry(tag("c", "glass_blocks"), 2_500d),
        Map.entry(tag("c", "glass_panes"), 2_500d),
        Map.entry(BlockTags.BASE_STONE_OVERWORLD, 2_600d),
        Map.entry(BlockTags.STONE_BRICKS, 2_600d),
        Map.entry(BlockTags.WOOL, 200d),
        Map.entry(BlockTags.WOOL_CARPETS, 200d),
        Map.entry(BlockTags.PLANKS, 600d),
        Map.entry(BlockTags.LOGS, 600d),
        Map.entry(BlockTags.MINEABLE_WITH_AXE, 600d));
    private static boolean warnedSable;
    private static boolean warnedDecoration;

    private TrainMass() { }

    private static TagKey<net.minecraft.world.level.block.Block> tag(String namespace, String path) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(namespace, path));
    }

    /** Body blocks are thin plate scaled from their solid mass; machines and bogeys keep their own mass. */
    public static double block(View level, StructureBlockInfo info) {
        BlockState state = info.state();
        if (state.isAir()) {
            return 0;
        }
        double machine = equipment(state);
        if (machine > 0 && !(state.getBlock() instanceof UnderfloorBlock)) {
            return machine;
        }
        return bounded(machine + body(level, info) * TractionConfig.HULL_PLATE_METERS.get());
    }

    public static double equipment(BlockState state) {
        if (state.getBlock() instanceof UnderfloorBlock block) {
            return block.kind.kilograms;
        }
        if (state.getBlock() instanceof AbstractBogeyBlock<?>) {
            return BOGEY_KG;
        }
        if (state.is(CEETags.TRAIN_ELECTRIC_MOTOR)) {
            return UnderfloorKind.MOTOR.kilograms;
        }
        if (state.is(CEETags.TRAIN_ACCUMULATOR)) {
            return UnderfloorKind.BATTERY.kilograms;
        }
        if (BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals("createdieselgenerators:diesel_engine")) {
            return UnderfloorKind.DIESEL.kilograms;
        }
        return 0;
    }

    /** Solid mass of the body material before the hull plate scale. For underfloor machines, only the copycat top. */
    private static double body(View level, StructureBlockInfo info) {
        BlockPos pos = info.pos();
        BlockState state = info.state();
        boolean underfloor = state.getBlock() instanceof UnderfloorBlock;
        try {
            boolean copycats = ModList.get().isLoaded("copycats") && CopycatsMass.handles(state);
            boolean framed = ModList.get().isLoaded("framedblocks") && FramedMass.handles(state);
            if (!underfloor && !copycats && !framed && !(state.getBlock() instanceof com.simibubi.create.content.decoration.copycat.CopycatBlock)) {
                return rawKilograms(level, pos, state);
            }
            BlockEntity be = level.getBlockEntity(pos);
            if (underfloor) {
                var material = be instanceof CopycatBlockEntity copycat ? copycat.getMaterial() : com.simibubi.create.AllBlocks.COPYCAT_BASE.getDefaultState();
                return density(level, pos, material) / 8;
            }
            if (copycats) {
                return CopycatsMass.kilograms(level, pos, state, be);
            }
            if (framed) {
                return FramedMass.kilograms(level, pos, state, be);
            }
            if (be instanceof CopycatBlockEntity copycat) {
                double material = density(level, pos, copycat.getMaterial());
                return material * volume(state.getShape(level, pos));
            }
        } catch (RuntimeException | LinkageError failure) {
            if (!warnedDecoration) {
                org.slf4j.LoggerFactory.getLogger(TrainMass.class).warn("Unable to resolve an assembled decoration material; using its block mass", failure);
                warnedDecoration = true;
            }
        }
        return underfloor ? 0 : rawKilograms(level, pos, state);
    }

    private static double bounded(double value) {
        return Double.isFinite(value) && value >= 0 ? Math.min(value, 1e9) : TractionConfig.FALLBACK_BLOCK_KG.get();
    }

    public static double rawKilograms(BlockGetter level, BlockPos pos, BlockState state) {
        if (state.isAir()) {
            return 0;
        }
        if (ModList.get().isLoaded("sable")) {
            try {
                double units = SableMass.units(level, pos, state);
                if (Double.isFinite(units) && units >= 0) {
                    return units * TractionConfig.MASS_UNIT_KG.get();
                }
                throw new IllegalArgumentException("Non-finite or negative Sable block mass");
            } catch (RuntimeException | LinkageError failure) {
                if (!warnedSable) {
                    org.slf4j.LoggerFactory.getLogger(TrainMass.class).warn("Sable mass API unavailable; using CTCS assembly mass estimates", failure);
                    warnedSable = true;
                }
            }
        }
        double density = TractionConfig.FALLBACK_BLOCK_KG.get();
        for (var entry : DENSITIES) {
            if (state.is(entry.getKey())) {
                density = entry.getValue();
                break;
            }
        }
        return density * volume(state.getShape(level, pos));
    }

    public static String source() {
        return ModList.get().isLoaded("sable") ? warnedSable ? "sable_with_fallback" : "sable" : "cfs_estimate";
    }

    public static double density(BlockGetter level, BlockPos pos, BlockState material) {
        double volume = volume(material.getShape(level, pos));
        return volume > 1e-8 ? rawKilograms(level, pos, material) / volume : 0;
    }

    public static double volume(VoxelShape shape) {
        double total = 0;
        for (AABB box : shape.toAabbs()) {
            total += box.getXsize() * box.getYsize() * box.getZsize();
        }
        return Math.clamp(total, 0, 8);
    }

    public static final class View implements BlockGetter {
        private final ServerLevel level;
        private final Map<BlockPos, StructureBlockInfo> blocks;
        private final Map<BlockPos, BlockEntity> entities = new HashMap<>();

        public View(ServerLevel level, Map<BlockPos, StructureBlockInfo> blocks) {
            this.level = level;
            this.blocks = blocks;
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return entities.computeIfAbsent(pos.immutable(), key -> {
                StructureBlockInfo info = blocks.get(key);
                if (info == null || info.nbt() == null || !(info.state().getBlock() instanceof EntityBlock block)) {
                    return null;
                }
                BlockEntity be = block.newBlockEntity(key, info.state());
                if (be != null) {
                    be.setLevel(level);
                    CompoundTag data = info.nbt().copy();
                    be.loadWithComponents(data, level.registryAccess());
                }
                return be;
            });
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            var info = blocks.get(pos);
            return info == null ? Blocks.AIR.defaultBlockState() : info.state();
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return level.getHeight();
        }

        @Override
        public int getMinBuildHeight() {
            return level.getMinBuildHeight();
        }
    }
}
