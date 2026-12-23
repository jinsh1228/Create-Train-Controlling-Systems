package net.createtraincontrol.mixin;

import com.simibubi.create.content.trains.track.BezierConnection;
import net.createtraincontrol.client.TrackCant;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Iterator;

@Mixin(value = {BezierConnection.SegmentAngles.class, BezierConnection.GirderAngles.class}, remap = false)
public abstract class TrackCantMixin {
    @Redirect(method = "<init>", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/trains/track/BezierConnection;iterator()Ljava/util/Iterator;"))
    private Iterator<BezierConnection.Segment> ctcs$bankTrack(BezierConnection curve) {
        return TrackCant.forRendering(curve);
    }
}
