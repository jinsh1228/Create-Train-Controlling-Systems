package net.createtraincontrol.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.simibubi.create.content.trains.track.ITrackBlock;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour.RenderedTrackOverlayType;
import com.simibubi.create.foundation.blockEntity.renderer.SmartBlockEntityRenderer;
import net.createtraincontrol.block.SpeedLimitSignBlock;
import net.createtraincontrol.block.entity.SpeedLimitSignBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/**
 * Writes the limit on the plate and marks the point of track the sign is aimed at, the way Create marks a signal's.
 * A sign that lifts the limit shows its pattern instead of a figure.
 */
public class SpeedLimitSignRenderer extends SmartBlockEntityRenderer<SpeedLimitSignBlockEntity> {
    public SpeedLimitSignRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    protected void renderSafe(SpeedLimitSignBlockEntity be, float partialTicks, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        super.renderSafe(be, partialTicks, pose, buffers, light, overlay);
        if (be.limit() > 0) {
            Font font = Minecraft.getInstance().font;
            String text = Integer.toString(be.limit());
            int width = font.width(text);
            // The plate is 12 pixels square with a black edge; the figures fill it and keep a pixel clear of the edge.
            float scale = Math.min(7f / 16 / 8, 9f / 16 / Math.max(1, width));
            pose.pushPose();
            pose.translate(.5, 10d / 16, .5);
            pose.mulPose(Axis.YP.rotationDegrees(-be.getBlockState().getValue(SpeedLimitSignBlock.FACING).toYRot()));
            pose.translate(0, 0, 2.02 / 16);
            pose.scale(scale, -scale, scale);
            font.drawInBatch(text, -width / 2f, -3.5f, 0xff16181a, false, pose.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0, light);
            pose.popPose();
        }
        var target = be.edgePoint;
        var track = target.getGlobalPosition();
        if (be.getLevel().getBlockState(track).getBlock() instanceof ITrackBlock) {
            pose.pushPose();
            var offset = track.subtract(be.getBlockPos());
            pose.translate(offset.getX(), offset.getY(), offset.getZ());
            TrackTargetingBehaviour.render(be.getLevel(), track, target.getTargetDirection(), target.getTargetBezier(), pose, buffers,
                light, overlay, RenderedTrackOverlayType.SIGNAL, 1);
            pose.popPose();
        }
    }
}
