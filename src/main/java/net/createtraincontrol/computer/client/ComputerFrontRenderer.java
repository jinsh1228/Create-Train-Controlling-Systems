package net.createtraincontrol.computer.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.createtraincontrol.computer.RackStructure;
import net.createtraincontrol.computer.ComputerFront;
import net.createtraincontrol.computer.ControlComputerBlock;
import net.createtraincontrol.computer.ControlComputerEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;

/**
 * The lamps on the front of each cluster in a server rack, drawn over the front texture where it shows them unlit. The positions are
 * those of the texture (art/claude-process-workspace/control-rack/work/build_rack_art.py), in model pixels from the left and bottom
 * edges of a front cell: four drive trays with an access lamp each, and on the right-hand column the network and health lamps and
 * the power button.
 */
public final class ComputerFrontRenderer implements BlockEntityRenderer<ControlComputerEntity> {
    /** Left edges of the access lamps (a ring one pixel wide) per column: index 0 is the right-hand column (part 0). */
    private static final float[][] RING_LEFT = {{3.75f, 10.5f}, {5.5f, 12.25f}};
    private static final float RING_BOTTOM = 1;
    /** The ring is 4 x 4 texels of a quarter pixel: its 12 outer texels clockwise from the top left, as column and row from the top. */
    private static final int[][] RING = {{0, 0}, {1, 0}, {2, 0}, {3, 0}, {3, 1}, {3, 2}, {3, 3}, {2, 3}, {1, 3}, {0, 3}, {0, 2}, {0, 1}};
    private static final int[] RING_COLORS = {0xffb4ffc4, 0xff7fe89a, 0xff4fb96c, 0xff357f4b};
    private static final float NETWORK_LEFT = 11.5f, HEALTH_LEFT = 12, LAMP_BOTTOM = 2.75f, LAMP_TOP = 3.25f;
    private static final int GREEN = 0xffa0ffb1;

    public ComputerFrontRenderer(BlockEntityRendererProvider.Context context) { }

    @Override
    public AABB getRenderBoundingBox(ControlComputerEntity computer) {
        var state = computer.getBlockState();
        if (!RackStructure.isRack(state)) {
            return new AABB(computer.getBlockPos());
        }
        var base = RackStructure.anchor(computer.getBlockPos(), state);
        var opposite = RackStructure.cell(base, state.getValue(ControlComputerBlock.FACING), RackStructure.TIERS - 1, 5);
        return AABB.encapsulatingFullBlocks(base, opposite);
    }

    @Override
    public void render(ControlComputerEntity computer, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var level = computer.getLevel();
        if (level == null) {
            return;
        }
        var state = computer.getBlockState();
        var front = state.getValue(ControlComputerBlock.FACING);
        var position = computer.getBlockPos();
        double time = level.getGameTime() + partial;
        if (!RackStructure.isRack(state)) {
            var face = new Face(front, pose, buffers, light, 1);
            face.led(8, 2, 9, 4, computer.frontRunning() && flash(time, position.hashCode()));
            return;
        }

        var base = RackStructure.anchor(position, state);
        boolean cabinet = state.getValue(RackStructure.CABINET);
        for (int tier = 0; tier < RackStructure.TIERS; tier++) {
            for (int part = 0; part < 2; part++) {
                BlockPos cell = RackStructure.cell(base, front, tier, part);
                if (!level.hasChunkAt(cell)) {
                    continue;
                }
                var tile = level.getBlockState(cell);
                if (!RackStructure.isRack(tile) || !RackStructure.anchor(cell, tile).equals(base)
                        || tile.getValue(RackStructure.CABINET) != cabinet) continue;
                int count = tile.getValue(RackStructure.LAYERS);
                if (count == 0) {
                    continue;
                }
                pose.pushPose();
                pose.translate(cell.getX() - position.getX(), cell.getY() - position.getY(), cell.getZ() - position.getZ());
                var face = new Face(front, pose, buffers, light, 0);
                for (int tray = 0; tray < count && computer.frontRunning(); tray++) {
                    int seed = 31 * cell.hashCode() + tray;
                    float y = 4 * tray;
                    // Starting up, only the power button blinks; the drives and lamps come on once the rack runs.
                    boolean running = !computer.frontBooting();
                    if (part == 0 && (running || Math.floorMod((long) time, 20) < 10)) {
                        float left = ComputerFront.RACK_BUTTON_LEFT + .25f, bottom = y + ComputerFront.RACK_BUTTON_BOTTOM + .25f;
                        face.lit(left, bottom, left + .5f, bottom + .5f, GREEN);
                    }
                    if (!running) {
                        continue;
                    }
                    if (part == 0) {
                        face.lit(HEALTH_LEFT, y + LAMP_BOTTOM, HEALTH_LEFT + .25f, y + LAMP_TOP, GREEN);
                        if (flash(time, seed)) {
                            face.lit(NETWORK_LEFT, y + LAMP_BOTTOM, NETWORK_LEFT + .25f, y + LAMP_TOP, GREEN);
                        }
                    }
                    for (int bay = 0; bay < 2; bay++) {
                        face.ring(RING_LEFT[part][bay], y + RING_BOTTOM, accessStep(time, 2 * seed + bay, computer.usage()));
                    }
                }
                pose.popPose();
            }
        }
    }

    /** One short pulse at a varying offset in each small time window. Each lamp has its own sequence. */
    private static boolean flash(double time, int seed) {
        double shifted = time + Math.floorMod(seed, 37) / 4.0;
        long period = (long) Math.floor(shifted / 5);
        long hash = (period + 109L * seed) * 0x9E3779B97F4A7C15L;
        hash = (hash ^ hash >>> 30) * 0xBF58476D1CE4E5B9L;
        double offset = (hash >>> 42 & 255) * (3.5 / 255);
        double duration = .7 + (hash >>> 50 & 31) * (.65 / 31);
        double phase = shifted - period * 5 - offset;
        return phase >= 0 && phase < duration;
    }

    /**
     * Where the lit arc of a drive's access lamp is, 0 to 11, or -1 while the drive is idle. A busy drive's arc goes round once in
     * 12 ticks; each drive is busy or idle for two turns at a time, and busy more often the higher the rack's CPU usage is.
     */
    private static int accessStep(double time, int seed, double usage) {
        long window = (long) Math.floor((time + Math.floorMod(seed, 23)) / (2 * RING.length));
        long hash = (window + 131L * seed) * 0x9E3779B97F4A7C15L;
        hash = (hash ^ hash >>> 30) * 0xBF58476D1CE4E5B9L;
        double roll = (hash >>> 40 & 1023) / 1023.0;
        return roll < .25 + .75 * usage ? (int) Math.floorMod((long) time + seed, (long) RING.length) : -1;
    }

    private static final class Face {
        private final PoseStack pose;
        private final VertexConsumer vertices;
        private final Direction front, right;
        private final int light;
        private final float depth;

        private Face(Direction front, PoseStack pose, MultiBufferSource buffers, int light, float depth) {
            this.front = front;
            this.right = front.getCounterClockWise();
            this.pose = pose;
            this.vertices = buffers.getBuffer(RenderType.textBackground());
            this.light = light;
            this.depth = .5f - depth / 16f;
        }

        private void led(float left, float bottom, float right, float top, boolean on) {
            rect(left, bottom, right, top, .001f, on ? GREEN : 0xff18251e, on ? LightTexture.FULL_BRIGHT : light);
        }

        private void lit(float left, float bottom, float right, float top, int color) {
            rect(left, bottom, right, top, .001f, color, LightTexture.FULL_BRIGHT);
        }

        /** A drive's access lamp: the middle shows the drive is online, and the arc goes round while the drive is busy. */
        private void ring(float left, float bottom, int step) {
            lit(left + .25f, bottom + .25f, left + .75f, bottom + .75f, RING_COLORS[2]);
            for (int tail = 0; step >= 0 && tail < RING_COLORS.length; tail++) {
                int[] texel = RING[Math.floorMod(step - tail, RING.length)];
                float x = left + texel[0] * .25f, y = bottom + .75f - texel[1] * .25f;
                lit(x, y, x + .25f, y + .25f, RING_COLORS[tail]);
            }
        }

        private void rect(float left, float bottom, float right, float top, float offset, int color, int light) {
            point(left, bottom, offset, color, light);
            point(right, bottom, offset, color, light);
            point(right, top, offset, color, light);
            point(left, top, offset, color, light);
        }

        private void point(float u, float y, float offset, int color, int light) {
            float x = u / 16 - .5f;
            vertices.addVertex(pose.last().pose(),
                .5f + right.getStepX() * x + front.getStepX() * (depth + offset), y / 16,
                .5f + right.getStepZ() * x + front.getStepZ() * (depth + offset)).setColor(color).setLight(light);
        }
    }
}
