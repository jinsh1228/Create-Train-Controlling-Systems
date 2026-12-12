package net.createtraincontrol.train;

import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

public class TrainMonitorMovement implements MovementBehaviour {
    @Override
    public boolean disableBlockEntityRendering() {
        return true;
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public void renderInContraption(MovementContext context, com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld world,
        com.simibubi.create.content.contraptions.render.ContraptionMatrices matrices, net.minecraft.client.renderer.MultiBufferSource buffers) {
        if (context.position != null && net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceToSqr(context.position) > 32 * 32) {
            return;
        }
        if (context.contraption.entity instanceof CarriageContraptionEntity entity && entity.getCarriage() != null) {
            var view = TrainTraction.monitorView(entity.getCarriage().train.id);
            var pose = matrices.getModelViewProjection();
            pose.pushPose();
            pose.translate(context.localPos.getX(), context.localPos.getY(), context.localPos.getZ());
            net.createtraincontrol.client.TrainMonitorRenderer.draw(context.state, view, pose, buffers);
            pose.popPose();
        }
    }
}
