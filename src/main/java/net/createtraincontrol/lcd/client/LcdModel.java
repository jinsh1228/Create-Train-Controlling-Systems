package net.createtraincontrol.lcd.client;

import net.createtraincontrol.CreateTrainControl;

import net.createfrontier.CreateFrontier;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.decoration.copycat.CopycatModel;
import com.simibubi.create.foundation.model.BakedModelHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.createtraincontrol.lcd.LcdMountBounds;
import net.createtraincontrol.lcd.block.LcdBlock;
import net.createtraincontrol.lcd.block.LcdBlockEntity;

import java.util.ArrayList;
import java.util.List;

public final class LcdModel extends BakedModelWrapper<BakedModel> {
    private static final ResourceLocation CASING = CreateTrainControl.location("block/train_lcd_casing");
    private static final ResourceLocation SIGN_FRAME = CreateTrainControl.location("block/station_sign_frame");
    private static final ResourceLocation BRASS = CreateTrainControl.location("block/train_lcd_brass");
    private static final ResourceLocation SCREW = CreateTrainControl.location("block/train_lcd_screw");
    private static final ResourceLocation BEZEL = CreateTrainControl.location("block/train_lcd_bezel");
    private static final ResourceLocation SCREEN = CreateTrainControl.location("block/train_lcd_screen");

    public LcdModel(BakedModel original) {
        super(original);
    }

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random, ModelData data, RenderType layer) {
        List<BakedQuad> quads = originalModel.getQuads(state, side, random, data, layer);
        BlockState material = data.get(CopycatModel.MATERIAL_PROPERTY);
        LcdMountBounds bounds = data.get(LcdBlockEntity.MOUNT_BOUNDS);
        BakedModel model = material == null || AllBlocks.COPYCAT_BASE.has(material) ? null
                : Minecraft.getInstance().getBlockRenderer().getBlockModel(material);
        List<BakedQuad> result = new ArrayList<>(quads.size());
        for (BakedQuad quad : quads) {
            ResourceLocation spriteName = quad.getSprite().contents().name();
            if (state != null && (spriteName.equals(BEZEL) || spriteName.equals(SCREEN)
                    || spriteName.equals(BRASS) || spriteName.equals(SCREW))) continue;
            if (state != null) quad = reshape(quad, state, spriteName, bounds);
            if (model == null || !(spriteName.equals(CASING) || spriteName.equals(SIGN_FRAME))) {
                result.add(quad);
                continue;
            }
            List<BakedQuad> faces = model.getQuads(material, quad.getDirection(), random, ModelData.EMPTY, null);
            var sprite = faces.isEmpty() ? model.getParticleIcon(ModelData.EMPTY) : faces.getFirst().getSprite();
            int tint = faces.isEmpty() ? -1 : faces.getFirst().getTintIndex();
            BakedQuad changed = BakedModelHelper.swapSprites(List.of(quad), old -> sprite).getFirst();
            result.add(new BakedQuad(changed.getVertices(), tint, quad.getDirection(), sprite, quad.isShade(), quad.hasAmbientOcclusion()));
        }
        return result;
    }

    private static BakedQuad reshape(BakedQuad quad, BlockState state, ResourceLocation spriteName, LcdMountBounds bounds) {
        int bottom = state.getValue(LcdBlock.THICKNESS);
        int top = LcdBlock.topThickness(state);
        boolean casing = spriteName.equals(CASING) || spriteName.equals(SIGN_FRAME);
        // The casing is stretched to the mount's extent, which ends where a sloped front reaches the wall.
        LcdMountBounds extent = (bounds == null ? LcdMountBounds.DEFAULT : bounds).clip(top, bottom);
        boolean wide = casing && !extent.equals(LcdMountBounds.DEFAULT);
        // The baked model spans z 4..8; every state is moved from there to LcdBlock's front and back.
        Direction facing = state.getValue(LcdBlock.FACING);
        Direction back = facing.getOpposite();
        Direction up = facing == Direction.UP ? Direction.SOUTH : facing == Direction.DOWN ? Direction.NORTH : Direction.UP;
        Direction horizontal = facing.getAxis().isHorizontal() ? facing.getClockWise() : Direction.EAST;
        float backOffset = LcdBlock.backZ(top, bottom) / 16 - 0.5f;
        int[] vertices = quad.getVertices().clone();
        int stride = vertices.length / 4;
        int axis = back.getAxis().ordinal();
        int backSign = back.getAxisDirection().getStep();
        int upAxis = up.getAxis().ordinal();
        int upSign = up.getAxisDirection().getStep();
        int horizontalAxis = horizontal.getAxis().ordinal();
        int horizontalSign = horizontal.getAxisDirection().getStep();
        float minX = (16 - extent.maxX()) / 16;
        float maxX = (16 - extent.minX()) / 16;
        for (int i = 0; i < vertices.length; i += stride) {
            float z = Float.intBitsToFloat(vertices[i + axis]);
            float y = Float.intBitsToFloat(vertices[i + upAxis]);
            float localY = (0.5f + (y - 0.5f) * upSign) * 16;
            if (wide) {
                // The model's casing spans y 3..13. The front below is taken at the height the vertex ends up at.
                localY = extent.minY() + (extent.maxY() - extent.minY()) * (localY - 3) / 10;
                vertices[i + upAxis] = Float.floatToRawIntBits(0.5f + (localY / 16 - 0.5f) * upSign);
            }
            float offset = casing && Math.abs(z - 0.5f) < 0.0001f ? backOffset
                    : (LcdBlock.frontZ(localY, top, bottom) - 4) / 16;
            vertices[i + axis] = Float.floatToRawIntBits(z + offset * backSign);
            if (wide) {
                float x = Float.intBitsToFloat(vertices[i + horizontalAxis]);
                float localX = 0.5f + (x - 0.5f) * horizontalSign;
                float expandedX = minX + (maxX - minX) * localX;
                vertices[i + horizontalAxis] = Float.floatToRawIntBits(0.5f + (expandedX - 0.5f) * horizontalSign);
            }
        }
        return new BakedQuad(vertices, quad.getTintIndex(), quad.getDirection(), quad.getSprite(), quad.isShade(), quad.hasAmbientOcclusion());
    }
}
