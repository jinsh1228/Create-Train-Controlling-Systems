package net.createtraincontrol.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * A screen laid out for at least {@link #minHeight()} GUI pixels. On a shorter window (a large GUI scale) it is laid out
 * at that height and the mouse wheel scrolls it, so nothing ends up off screen. {@link #height} is the laid out height.
 * Subclasses lay out in {@link #layout()}, draw their text in {@link #renderLabels} and any panel behind the widgets in
 * {@link #renderPanel}, all in laid out coordinates. The widgets are moved rather than drawn shifted, so their clipping
 * (scrolling boxes) stays right.
 */
public abstract class ScrollFitScreen extends Screen {
    private static final int STEP = 16;
    private int visible;
    private int scroll;

    protected ScrollFitScreen(Component title) {
        super(title);
    }

    /** The height the layout needs. */
    protected abstract int minHeight();

    protected abstract void layout();

    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) { }

    protected void renderPanel(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) { }

    @Override
    protected final void init() {
        // a rebuild keeps the laid out height, so the window says how much is visible
        visible = minecraft.getWindow().getGuiScaledHeight();
        height = Math.max(visible, minHeight());
        scroll = Math.max(0, Math.min(scroll, height - visible));
        layout();
        // a layout may find it needs another height (text that wraps): scroll over what it really takes
        height = Math.max(visible, minHeight());
        scroll = Math.max(0, Math.min(scroll, height - visible));
        shift(-scroll);
    }

    private void shift(int dy) {
        for (GuiEventListener child : children()) {
            if (child instanceof AbstractWidget widget) {
                widget.setY(widget.getY() + dy);
            }
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        // the wheel scrolls the screen over a cycle button, rather than changing its value unseen
        boolean cycle = getChildAt(mouseX, mouseY).filter(child -> child instanceof net.minecraft.client.gui.components.CycleButton<?>).isPresent();
        if (!cycle && super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)) {
            return true;
        }
        int next = Math.max(0, Math.min(height - visible, scroll - (int) Math.round(scrollY * STEP)));
        if (next == scroll) {
            return false;
        }
        shift(scroll - next);
        scroll = next;
        return true;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.pose().pushPose();
        graphics.pose().translate(0, -scroll, 0);
        renderPanel(graphics, mouseX, mouseY + scroll, partialTick);
        graphics.pose().popPose();
    }

    @Override
    public final void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.pose().pushPose();
        graphics.pose().translate(0, -scroll, 0);
        renderLabels(graphics, mouseX, mouseY + scroll, partialTick);
        graphics.pose().popPose();
        if (height > visible) {
            // where the view is in the laid out screen
            int bar = Math.max(12, visible * visible / height);
            int at = (visible - bar) * scroll / (height - visible);
            graphics.fill(width - 3, 0, width, visible, 0x40000000);
            graphics.fill(width - 3, at, width, at + bar, 0xC0FFFFFF);
        }
    }

    /** How far the screen is scrolled, for drawing outside {@link #renderLabels}. */
    protected int scroll() {
        return scroll;
    }
}
