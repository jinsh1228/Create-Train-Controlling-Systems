package net.createtraincontrol.announce.client;

import net.createtraincontrol.announce.TrainSignals;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** One text box and Done: the channel of a train detector or receiver. */
public final class ChannelScreen extends Screen {
    private final String initial;
    private final BlockPos pos;
    private EditBox box;

    public static void open(String initial, BlockPos pos) {
        open(initial, pos, "create_train_controlling_systems.screen.channel");
    }

    /** One text box titled {@code titleKey}: the channel of a detector or receiver, or the name of a platform. */
    public static void open(String initial, BlockPos pos, String titleKey) {
        Minecraft.getInstance().setScreen(new ChannelScreen(initial, pos, titleKey));
    }

    private ChannelScreen(String initial, BlockPos pos, String titleKey) {
        super(Component.translatable(titleKey));
        this.initial = initial;
        this.pos = pos;
    }

    @Override
    protected void init() {
        box = new EditBox(font, width / 2 - 150, height / 2 - 10, 300, 20, title);
        box.setMaxLength(TrainSignals.MAX_CHANNEL_LENGTH);
        box.setValue(initial);
        addRenderableWidget(box);
        setInitialFocus(box);
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> {
            PacketDistributor.sendToServer(new TrainSignals.SetChannel(pos, box.getValue()));
            onClose();
        }).bounds(width / 2 - 50, height / 2 + 20, 100, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, height / 2 - 30, 0xFFFFFF);
    }
}
