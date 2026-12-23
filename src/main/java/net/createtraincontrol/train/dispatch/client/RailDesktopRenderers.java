package net.createtraincontrol.train.dispatch.client;

import com.mojang.blaze3d.vertex.PoseStack;

import net.createtraincontrol.computer.client.DesktopAppRenderers;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.createtraincontrol.train.dispatch.DispatchDestinationPayload;
import net.createtraincontrol.train.dispatch.RailDesktopApps;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Icons and drawing of the line monitor and the control panel. */
public final class RailDesktopRenderers {
    private RailDesktopRenderers() { }

    public static void register() {
        DesktopAppRenderers.register(RailDesktopApps.MONITOR.id(), new Rail(true));
        DesktopAppRenderers.register(RailDesktopApps.CONTROL.id(), new Rail(false));
    }

    private record Rail(boolean monitor) implements DesktopAppRenderers.Renderer {
        @Override
        public void render(DisplayBoardBlockEntity board, CompoundTag data, PoseStack pose, MultiBufferSource buffers) {
            DispatchBoardRenderer.render(board, data, pose, buffers);
        }

        @Override
        public int iconTop() {
            return monitor ? 0xff38c27a : 0xfff5a640;
        }

        @Override
        public int iconBottom() {
            return monitor ? 0xff16804a : 0xffcf5f12;
        }

        @Override
        public void glyph(DesktopAppRenderers.Icon icon) {
            float cx = icon.cx(), cy = icon.cy(), r = icon.r(), t = icon.t();
            int white = icon.white();
            if (monitor) {
                icon.rect(cx - r * .62f, cy - t / 2, cx + r * .62f, cy + t / 2, false, white);
                for (float at : new float[] {-.45f, 0, .45f}) {
                    icon.rect(cx + r * at - t * .8f, cy - r * .2f, cx + r * at + t * .8f, cy + r * .2f, false, white);
                }
                icon.rect(cx - r * .3f, cy + r * .2f, cx + r * .2f, cy + r * .48f, true, icon.dim() ? 0xffb8bec6 : 0xffff5a4f);
                icon.rect(cx - r * .1f, cy - r * .48f, cx + r * .4f, cy - r * .2f, true, icon.dim() ? 0xffb8bec6 : 0xff7cf08c);
                return;
            }
            float[] knobs = {.3f, -.25f, .1f};
            for (int i = 0; i < 3; i++) {
                float x = cx + (i - 1) * r * .48f;
                icon.rect(x - t / 2, cy - r * .58f, x + t / 2, cy + r * .58f, false, white);
                float k = cy + knobs[i] * r;
                icon.rect(x - t * 1.8f, k - t * 1.3f, x + t * 1.8f, k + t * 1.3f, true, white);
            }
        }

        @Override
        public CustomPacketPayload clientClick(DisplayBoardBlockEntity board, CompoundTag data, BlockPos panel, float x, float y,
                                               boolean sneaking) {
            return sneaking ? null : RailDesktopApps.destinationAt(board, panel, x, y);
        }
    }
}
