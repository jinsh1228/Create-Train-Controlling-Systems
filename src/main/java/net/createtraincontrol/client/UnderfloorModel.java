package net.createtraincontrol.client;

import java.util.ArrayList;
import java.util.List;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.decoration.copycat.CopycatPanelBlock;
import com.simibubi.create.content.decoration.copycat.CopycatPanelModel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;

public class UnderfloorModel extends CopycatPanelModel {
    private final BakedModel body;

    public UnderfloorModel(BakedModel body) {
        super(body);
        this.body = body;
    }

    @Override
    protected ModelData.Builder gatherModelData(ModelData.Builder builder, BlockAndTintGetter level, BlockPos pos,
        BlockState state, ModelData data) {
        // Ponder/Flywheel may supply empty data even though the virtual block entity is available.
        if (!data.has(MATERIAL_PROPERTY) && level.getBlockEntity(pos) instanceof net.createtraincontrol.block.entity.UnderfloorBlockEntity unit) {
            data = unit.getModelData();
        }
        return super.gatherModelData(builder, level, pos, state, data);
    }

    @Override
    public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
        var material = getMaterial(data);
        return ChunkRenderTypeSet.union(body.getRenderTypes(state, random, data), getModelOf(material).getRenderTypes(material, random, ModelData.EMPTY));
    }

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random, ModelData data, RenderType type) {
        if (type != null && !getRenderTypes(state, random, data).contains(type)) {
            return List.of();
        }
        return super.getQuads(state, side, random, data, type);
    }

    @Override
    protected List<BakedQuad> getCroppedQuads(BlockState state, Direction side, RandomSource random,
        BlockState material, ModelData data, RenderType renderType) {
        var result = new ArrayList<BakedQuad>();
        if (renderType == null || body.getRenderTypes(state, random, data).contains(renderType)) {
            result.addAll(body.getQuads(state, side, random, data, renderType));
        }
        var floorBounds = new net.minecraft.world.phys.AABB(0, 14 / 16d, 0, 1, 1, 1);
        for (var quad : super.getCroppedQuads(AllBlocks.COPYCAT_PANEL.getDefaultState().setValue(CopycatPanelBlock.FACING, Direction.DOWN),
            side, random, material, data, renderType)) {
            result.add(com.simibubi.create.foundation.model.BakedQuadHelper.cloneWithCustomGeometry(quad,
                com.simibubi.create.foundation.model.BakedModelHelper.cropAndMove(quad.getVertices(), quad.getSprite(), floorBounds, net.minecraft.world.phys.Vec3.ZERO)));
        }
        return result;
    }
}
