package net.createtraincontrol.lcd.client;

import net.createtraincontrol.screen.client.ScreenContext;
import net.createtraincontrol.screen.client.ScreenClient;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.NeoForgeRenderTypes;
import net.createtraincontrol.lcd.DisplayPanel;
import net.createtraincontrol.lcd.block.LcdBlock;
import net.createtraincontrol.lcd.block.LcdBlockEntity;
import net.createtraincontrol.screen.client.ScreenCache;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;
import java.util.function.Function;

public final class LcdRenderer implements BlockEntityRenderer<LcdBlockEntity> {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final float BEZEL_DEPTH = 0.05f;
    // Keep the screen and mount from fighting in the depth buffer.
    private static final float MOUNT_EPSILON = 0.001f;

    public LcdRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(LcdBlockEntity lcd, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (lcd.panels().isEmpty()) return;
        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        pose.mulPose(facingRotation(lcd.getBlockState().getValue(LcdBlock.FACING)));
        pose.translate(-0.5, -0.5, -0.5);
        renderPanels(lcd.panels(), LcdBlock.topThickness(lcd.getBlockState()), lcd.baseThickness(), lcd.brightness(),
                TrainDataClient.powered(lcd), light, panel -> TrainDataClient.context(lcd, panel), pose, buffers);
        pose.popPose();
    }

    /** Turns the mount's own frame, in which it faces north, to the way the block faces. */
    public static Quaternionf facingRotation(Direction facing) {
        return facing == Direction.UP || facing == Direction.DOWN ? Axis.XP.rotationDegrees(facing == Direction.UP ? 90 : -90)
                : Axis.YP.rotationDegrees(180 - facing.toYRot());
    }

    /**
     * Draws displays in the mount's own frame (one block is one unit); the designer draws its draft with this too.
     * {@code light} is the world light at the mount, which printed displays are lit by.
     */
    public static void renderPanels(List<DisplayPanel> panels, float top, float bottom, int percent, boolean powered, int light,
                                    Function<DisplayPanel, ScreenContext> contexts, PoseStack pose, MultiBufferSource buffers) {
        Quaternionf mount = mountRotation(top, bottom);
        float brightness = percent / 100f;
        int[] layers = layers(panels);
        for (int i = 0; i < panels.size(); i++) {
            DisplayPanel panel = panels.get(i);
            float halfWidth = panel.width() / 2;
            float halfHeight = panel.height() / 2;
            Quaternionf rotation = rotation(panel);
            Vector3f center = mountOrigin(panel, top, bottom, rotation, layers[i]);
            pose.pushPose();
            pose.translate(center.x / 16, center.y / 16, center.z / 16);
            pose.mulPose(mount);
            pose.mulPose(rotation);
            double density = view(pose, halfWidth, halfHeight, panel.thickness());
            if (density == OUTSIDE) {
                pose.popPose();
                continue;
            }
            if (panel.printed()) {
                printed(panel, LedGlyphs.context(panel.content(), contexts.apply(panel)), density, light, pose, buffers);
                pose.popPose();
                continue;
            }
            VertexConsumer bezel = buffers.getBuffer(NeoForgeRenderTypes.getUnlitTranslucent(WHITE, false));
            solid(bezel, pose, halfWidth + 0.5f, halfHeight + 0.5f, BEZEL_DEPTH, 0xff292e33);
            if (panel.thickness() > 0) {
                housing(bezel, pose, halfWidth + 0.5f, halfHeight + 0.5f, panel.thickness());
            }
            if (density == BACK_FACING) {
                pose.popPose();
                continue;
            }
            if (!powered) {
                // No auxiliary power: a dark panel, and the screen is not requested so the renderer stops updating it.
                solid(bezel, pose, halfWidth, halfHeight, 0.025f, screenBackground(0));
                pose.popPose();
                continue;
            }
            var context = LedGlyphs.context(panel.content(), contexts.apply(panel));
            var viewport = ScreenClient.SCREENS.viewport(panel.content(), context, panel.width(), panel.height());
            // Flexible screens are laid out for this panel's shape; fixed 512x256 screens are letterboxed.
            float aspect = (float) viewport.width() / viewport.height();
            float imageHeight = viewport.flexible() ? halfHeight : Math.min(halfHeight, halfWidth / aspect);
            float imageWidth = viewport.flexible() ? halfWidth : imageHeight * aspect;
            int scale = ScreenCache.scaleFor(imageHeight * 2 * density, viewport.height());
            ResourceLocation texture = ScreenClient.SCREENS.texture(panel.content(), context, panel.width(), panel.height(), scale);
            if (texture == null || imageWidth < halfWidth || imageHeight < halfHeight) {
                solid(bezel, pose, halfWidth, halfHeight, 0.025f, screenBackground(percent));
            }
            if (texture != null) {
                quad(buffers.getBuffer(NeoForgeRenderTypes.getUnlitTranslucent(texture, false)), pose, imageWidth, imageHeight, 0,
                        LightTexture.FULL_BRIGHT, brightness);
            }
            pose.popPose();
        }
    }

    /**
     * A printed display: only what the screen draws, over the mount, lit like the blocks around it. It has no bezel,
     * glass or backlight, ignores the brightness setting and shows without power. The screen is stretched over the
     * whole panel, so a screen meant for printing should be flexible.
     */
    private static void printed(DisplayPanel panel, ScreenContext context, double density, int light,
                                PoseStack pose, MultiBufferSource buffers) {
        if (density == BACK_FACING) return;
        var viewport = ScreenClient.SCREENS.viewport(panel.content(), context, panel.width(), panel.height(), true);
        int scale = ScreenCache.scaleFor(panel.height() * density, viewport.height());
        ResourceLocation texture = ScreenClient.SCREENS.texture(panel.content(), context, panel.width(), panel.height(), scale, true);
        if (texture == null) return;
        // Lit with a normal, unlike the always-lit LCDs, so the print darkens with the world and on faces turned away.
        quad(buffers.getBuffer(RenderType.entityTranslucent(texture)), pose, panel.width() / 2, panel.height() / 2, 0, light, 1);
    }

    private static final double OUTSIDE = -1;
    private static final double BACK_FACING = 0;

    /**
     * Returns OUTSIDE, BACK_FACING or how many window pixels one panel unit (1/16 block) covers on screen.
     * World poses are camera-relative (also for Create contraptions), so the camera is the origin.
     */
    private static double view(PoseStack pose, float halfWidth, float halfHeight, float thickness) {
        Matrix4f projection = RenderSystem.getProjectionMatrix();
        if (projection.m23() == 0) return Double.POSITIVE_INFINITY; // orthographic GUI or Ponder scene: full detail
        Minecraft minecraft = Minecraft.getInstance();
        Vector3f center = pose.last().pose().transformPosition(new Vector3f());
        double radius = Math.hypot(Math.hypot(halfWidth + 0.5, halfHeight + 0.5), thickness) / 16;
        AABB bounds = new AABB(center.x - radius, center.y - radius, center.z - radius,
                center.x + radius, center.y + radius, center.z + radius)
                .move(minecraft.gameRenderer.getMainCamera().getPosition());
        if (!minecraft.levelRenderer.getFrustum().isVisible(bounds)) return OUTSIDE;
        Vector3f normal = pose.last().normal().transform(new Vector3f(0, 0, -1));
        if (normal.dot(center) >= 0) return BACK_FACING;
        return 1.0 / 16 / Math.max(center.length(), 0.05) * projection.m11() * minecraft.getWindow().getHeight() / 2;
    }

    public static Quaternionf rotation(DisplayPanel panel) {
        return new Quaternionf().rotationYXZ((float) Math.toRadians(panel.yaw()),
                (float) Math.toRadians(panel.pitch()), (float) Math.toRadians(panel.roll()));
    }

    public static int screenBackground(int brightness) {
        float factor = (int) (brightness / 100f * 255) / 255f;
        return 0xff000000 | Math.round(0x10 * factor) << 16 | Math.round(0x20 * factor) << 8 | Math.round(0x29 * factor);
    }

    public static Vec3 panelOffset(DisplayPanel panel, Direction facing, float top, float bottom) {
        // Used for the side of the carriage: the depth is measured from the mount's front, so a sideways LCD in the
        // centre column counts as on the side it faces whatever the mount depth.
        Vector3f offset = mountOrigin(panel, top, bottom, rotation(panel)).sub(8, 8, 4 + LcdBlock.frontZ(panel.y(), top, bottom)).div(16);
        if (facing == Direction.UP || facing == Direction.DOWN) {
            offset.rotateX((float) Math.toRadians(facing == Direction.UP ? 90 : -90));
        } else {
            offset.rotateY((float) Math.toRadians(180 - facing.toYRot()));
        }
        return new Vec3(offset.x, offset.y, offset.z);
    }

    public static Quaternionf mountRotation(float top, float bottom) {
        return new Quaternionf().rotationX((float) Math.atan((bottom - top) / 10));
    }

    public static int[] layers(List<DisplayPanel> panels) {
        int[] layers = new int[panels.size()];
        for (int i = 1; i < panels.size(); i++) {
            var panel = panels.get(i);
            for (int j = 0; j < i; j++) {
                var other = panels.get(j);
                if (panel.yaw() == other.yaw() && panel.pitch() == other.pitch() && panel.roll() == other.roll()
                        && Math.abs(frontZ(panel, rotation(panel)) - frontZ(other, rotation(other))) < MOUNT_EPSILON
                        && overlaps(panel, other)) {
                    layers[i] = Math.max(layers[i], layers[j] + 1);
                }
            }
        }
        return layers;
    }

    private static boolean overlaps(DisplayPanel panel, DisplayPanel other) {
        var rotation = rotation(panel);
        var right = rotation.transform(new Vector3f(1, 0, 0));
        var up = rotation.transform(new Vector3f(0, 1, 0));
        float width = (panel.width() + other.width()) / 2 + 1;
        float height = (panel.height() + other.height()) / 2 + 1;
        return Math.abs(panel.x() - other.x()) < Math.abs(right.x) * width + Math.abs(up.x) * height
                && Math.abs(panel.y() - other.y()) < Math.abs(right.y) * width + Math.abs(up.y) * height;
    }

    public static Vector3f mountOrigin(DisplayPanel panel, float top, float bottom, Quaternionf localRotation) {
        return mountOrigin(panel, top, bottom, localRotation, 0);
    }

    public static Vector3f mountOrigin(DisplayPanel panel, float top, float bottom, Quaternionf localRotation, int layer) {
        return mountRotation(top, bottom).transform(new Vector3f(0, 0, frontZ(panel, localRotation) - 4 - layer * 0.04f))
                .add(16 - panel.x(), panel.y(), LcdBlock.frontZ(panel.y(), top, bottom));
    }

    public static float frontZ(DisplayPanel panel, Quaternionf rotation) {
        float extension = Math.abs(rotation.transform(new Vector3f(panel.width() / 2 + 0.5f, 0, 0)).z)
                + Math.abs(rotation.transform(new Vector3f(0, panel.height() / 2 + 0.5f, 0)).z)
                + Math.max(0, rotation.transform(new Vector3f(0, 0, Math.max(panel.thickness(), BEZEL_DEPTH))).z);
        return 4 - MOUNT_EPSILON - extension - panel.depth();
    }

    private static void housing(VertexConsumer vertices, PoseStack pose, float x, float y, float depth) {
        float halfDepth = depth / 2;
        pose.pushPose();
        pose.translate(0, 0, depth / 16);
        pose.mulPose(Axis.YP.rotationDegrees(180));
        solid(vertices, pose, x, y, 0, 0xff626d74);
        pose.popPose();
        for (int sign : new int[] {-1, 1}) {
            pose.pushPose();
            pose.translate(sign * x / 16, 0, halfDepth / 16);
            pose.mulPose(Axis.YP.rotationDegrees(-sign * 90));
            solid(vertices, pose, halfDepth, y, 0, 0xff414a51);
            pose.popPose();
            pose.pushPose();
            pose.translate(0, sign * y / 16, halfDepth / 16);
            pose.mulPose(Axis.XP.rotationDegrees(sign * 90));
            solid(vertices, pose, x, halfDepth, 0, 0xff536069);
            pose.popPose();
        }
    }

    private static void solid(VertexConsumer vertices, PoseStack pose, float x, float y, float z, int color) {
        solidVertex(vertices, pose, x, y, z, 0, 0, color);
        solidVertex(vertices, pose, x, -y, z, 0, 1, color);
        solidVertex(vertices, pose, -x, -y, z, 1, 1, color);
        solidVertex(vertices, pose, -x, y, z, 1, 0, color);
    }

    private static void solidVertex(VertexConsumer vertices, PoseStack pose, float x, float y, float z, float u, float v, int color) {
        vertices.addVertex(pose.last(), x / 16, y / 16, z / 16).setColor(color)
                .setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose.last(), 0, 0, -1);
    }

    private static void quad(VertexConsumer vertices, PoseStack pose, float x, float y, float z, int light, float brightness) {
        vertex(vertices, pose, x, y, z, 0, 0, light, brightness);
        vertex(vertices, pose, x, -y, z, 0, 1, light, brightness);
        vertex(vertices, pose, -x, -y, z, 1, 1, light, brightness);
        vertex(vertices, pose, -x, y, z, 1, 0, light, brightness);
    }

    private static void vertex(VertexConsumer vertices, PoseStack pose, float x, float y, float z, float u, float v, int light, float brightness) {
        vertices.addVertex(pose.last(), x / 16, y / 16, z / 16).setColor(brightness, brightness, brightness, 1)
                .setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                .setNormal(pose.last(), 0, 0, -1);
    }

    @Override
    public AABB getRenderBoundingBox(LcdBlockEntity lcd) {
        double radius = 0.5;
        for (DisplayPanel panel : lcd.panels()) {
            Vector3f center = mountOrigin(panel, LcdBlock.topThickness(lcd.getBlockState()), lcd.baseThickness(), rotation(panel));
            double extent = Math.hypot(Math.hypot(panel.width() / 2 + 0.5, panel.height() / 2 + 0.5), panel.thickness());
            double offset = Math.max(Math.max(Math.abs(center.x - 8), Math.abs(center.y - 8)), Math.abs(center.z - 8));
            radius = Math.max(radius, (extent + offset + 0.32) / 16);
        }
        return new AABB(lcd.getBlockPos()).inflate(radius - 0.5);
    }

    @Override
    public boolean shouldRender(LcdBlockEntity lcd, Vec3 camera) {
        return lcd.isVirtual() || BlockEntityRenderer.super.shouldRender(lcd, camera);
    }

    @Override
    public int getViewDistance() {
        return 64;
    }
}
