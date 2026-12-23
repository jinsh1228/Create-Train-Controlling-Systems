package net.createtraincontrol.computer.client;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.blaze3d.vertex.PoseStack;

import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client side of {@link net.createtraincontrol.computer.DesktopApps}. Since API 6. */
public final class DesktopAppRenderers {
    private static final Map<ResourceLocation, Renderer> RENDERERS = new ConcurrentHashMap<>();

    private DesktopAppRenderers() { }

    /** Register in client setup with the ID of the desktop app. */
    public static void register(ResourceLocation id, Renderer renderer) {
        Objects.requireNonNull(renderer);
        if (RENDERERS.putIfAbsent(Objects.requireNonNull(id), renderer) != null) {
            throw new IllegalArgumentException("Duplicate desktop app renderer: " + id);
        }
    }

    public static Renderer get(ResourceLocation id) {
        return id == null ? null : RENDERERS.get(id);
    }

    public interface Renderer {
        /**
         * Draws the app area. The pose has its origin at the bottom-left corner of a board of {@code board.width()} by
         * {@code board.height()} blocks with Y up, already scaled into the app window; z goes toward the viewer as it gets more
         * negative. {@code data} is the last snapshot, the same object until the next one arrives at {@code board.desktopAppTick()}.
         */
        void render(DisplayBoardBlockEntity board, CompoundTag data, PoseStack pose, MultiBufferSource buffers);

        /** Top and bottom colours of the rounded icon. */
        int iconTop();

        int iconBottom();

        /** Draws the white symbol on the icon. */
        default void glyph(Icon icon) { }

        /**
         * Client: a right-click at a point in blocks, as in {@code DesktopApps.Click}. A payload returned here goes to the server; the
         * server receives the click as well.
         */
        default CustomPacketPayload clientClick(DisplayBoardBlockEntity board, CompoundTag data, BlockPos panel, float x, float y,
                                                boolean sneaking) {
            return null;
        }
    }

    /**
     * An icon centred on ({@code cx}, {@code cy}) with half-size {@code r} and stroke {@code t}, in a pose with Y up. {@code dim}
     * is set while the app is unavailable.
     */
    public interface Icon {
        float cx();

        float cy();

        float r();

        float t();

        boolean dim();

        /** White when available, light grey when dim. */
        int white();

        /** A rectangle above the icon; {@code detail} puts it above the other strokes. */
        void rect(float x0, float y0, float x1, float y1, boolean detail, int argb);
    }
}
