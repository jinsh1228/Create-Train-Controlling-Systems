package net.createtraincontrol.announce.client;

import net.createtraincontrol.announce.TrainDetectorBlock;

import net.createtraincontrol.registry.CTAnnounce;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.trains.observer.TrackObserver;
import com.simibubi.create.content.trains.track.ITrackBlock;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour.RenderedTrackOverlayType;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;
import com.simibubi.create.foundation.blockEntity.renderer.SmartBlockEntityRenderer;

import dev.engine_room.flywheel.lib.transform.TransformStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Draws the detector's marker on its track: Create's signal marker for a one-way detector (it faces the same way), the observer's for a two-way one. */
public final class TrainDetectorRenderer extends SmartBlockEntityRenderer<TrainDetectorBlock.Entity> {
    public static void register(IEventBus modBus) {
        modBus.addListener((EntityRenderersEvent.RegisterRenderers event) ->
                event.registerBlockEntityRenderer(CTAnnounce.TRAIN_DETECTOR_ENTITY.get(), TrainDetectorRenderer::new));
    }

    public TrainDetectorRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    protected void renderSafe(TrainDetectorBlock.Entity detector, float partialTicks, PoseStack poseStack,
                              MultiBufferSource buffer, int light, int overlay) {
        super.renderSafe(detector, partialTicks, poseStack, buffer, light, overlay);
        TrackTargetingBehaviour<TrackObserver> target = detector.edgePoint;
        BlockPos track = target.getGlobalPosition();
        if (!(detector.getLevel().getBlockState(track).getBlock() instanceof ITrackBlock)) {
            return;
        }
        poseStack.pushPose();
        TransformStack.of(poseStack).translate(track.subtract(detector.getBlockPos()));
        TrackTargetingBehaviour.render(detector.getLevel(), track, target.getTargetDirection(), target.getTargetBezier(),
                poseStack, buffer, light, overlay, detector.oneWay() ? RenderedTrackOverlayType.SIGNAL : RenderedTrackOverlayType.OBSERVER, 1);
        poseStack.popPose();
    }
}
