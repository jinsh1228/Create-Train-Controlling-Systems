package net.createtraincontrol.lcd.network;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTItems;

import com.simibubi.create.AllBlocks;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.createfrontier.screen.DisplayContent;
import net.createtraincontrol.lcd.DisplayPanel;
import net.createtraincontrol.lcd.LcdMountBounds;
import net.createtraincontrol.lcd.ScreenSettings;
import net.createfrontier.CreateFrontier;
import net.createfrontier.registry.FSItems;
import net.createtraincontrol.lcd.block.LcdBlock;
import net.createtraincontrol.lcd.block.LcdBlockEntity;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

public record SetLayoutPayload(BlockPos pos, int requestId, int previous, int previousBaseThickness, int baseThickness,
                               int previousTopThickness, int topThickness,
                               BlockState previousMaterial, BlockState material, String materialItem,
                               int brightness, int selected, LcdMountBounds frame,
                               List<Entry> entries) implements CustomPacketPayload {
    public static final Type<SetLayoutPayload> TYPE = new Type<>(CreateTrainControl.location("set_layout"));
    private static final StreamCodec<ByteBuf, String> SCREEN_CODEC = ByteBufCodecs.stringUtf8(DisplayContent.MAX_ID);
    private static final StreamCodec<ByteBuf, String> DATA_CODEC = ByteBufCodecs.byteArray(DisplayContent.MAX_DATA)
            .map(bytes -> new String(bytes, StandardCharsets.UTF_8), data -> data.getBytes(StandardCharsets.UTF_8));
    private static final StreamCodec<ByteBuf, String> ITEM_CODEC = ByteBufCodecs.stringUtf8(256);
    private static final int EMPTY_DATA = -1;
    private static final int NEW_DATA = -2;
    private static final int SETTINGS_DATA = -3;
    public static final StreamCodec<ByteBuf, SetLayoutPayload> CODEC = StreamCodec.of(
            SetLayoutPayload::write, SetLayoutPayload::read);

    public SetLayoutPayload {
        if (entries.size() > DisplayPanel.MAX_PANELS) throw new IllegalArgumentException("Too many displays");
        if (!validThickness(previousBaseThickness, previousTopThickness) || !validThickness(baseThickness, topThickness)) {
            throw new IllegalArgumentException("Base thickness is out of range");
        }
        if ((previousMaterial == null) != (material == null)
                || (material == null || AllBlocks.COPYCAT_BASE.has(material)) != (materialItem == null)) {
            throw new IllegalArgumentException("Invalid material");
        }
        if (brightness < 0 || brightness > 100) throw new IllegalArgumentException("Brightness is out of range");
        if (frame != null && !frame.valid()) throw new IllegalArgumentException("Mount frame is out of range");
        entries = List.copyOf(entries);
    }

    public static SetLayoutPayload create(BlockPos pos, List<DisplayPanel> original, List<DisplayPanel> edited,
                                          int originalBaseThickness, int baseThickness,
                                          int originalTopThickness, int topThickness) {
        return create(pos, original, edited, originalBaseThickness, baseThickness, originalTopThickness, topThickness, null, null, null,
                100, 0, null, 0);
    }

    public static SetLayoutPayload create(BlockPos pos, List<DisplayPanel> original, List<DisplayPanel> edited,
                                          int originalBaseThickness, int baseThickness,
                                          int originalTopThickness, int topThickness,
                                          BlockState originalMaterial, BlockState material, String materialItem,
                                          int brightness, int selected, LcdMountBounds frame, int requestId) {
        var data = original.stream().map(panel -> panel.content().data()).toList();
        var entries = new ArrayList<Entry>();
        for (DisplayPanel panel : edited) {
            String json = panel.content().data();
            int source = data.indexOf(json);
            if (json.equals("{}")) source = EMPTY_DATA;
            else if (source == -1) source = ScreenSettings.valid(panel.content()) ? SETTINGS_DATA : NEW_DATA;
            entries.add(new Entry(panel.content().screen(), source, source == NEW_DATA || source == SETTINGS_DATA ? json : null, panel.x(), panel.y(),
                    panel.width(), panel.height(), panel.yaw(), panel.pitch(), panel.roll(), panel.thickness(), panel.depth(),
                    panel.printed()));
        }
        return new SetLayoutPayload(pos, requestId, original.hashCode(), originalBaseThickness, baseThickness,
                originalTopThickness, topThickness, originalMaterial, material, materialItem, brightness, selected, frame, entries);
    }

    private static boolean validThickness(int bottom, int top) {
        return bottom >= 0 && bottom <= 12 && top >= 0 && top <= 12 && (bottom > 0 || top > 0);
    }

    private static SetLayoutPayload read(ByteBuf buffer) {
        BlockPos pos = BlockPos.STREAM_CODEC.decode(buffer);
        int requestId = ByteBufCodecs.VAR_INT.decode(buffer);
        int previous = buffer.readInt();
        int previousBaseThickness = buffer.readUnsignedByte();
        int baseThickness = buffer.readUnsignedByte();
        int previousTopThickness = buffer.readUnsignedByte();
        int topThickness = buffer.readUnsignedByte();
        BlockState previousMaterial = readMaterial(buffer);
        BlockState material = readMaterial(buffer);
        String materialItem = material != null && !AllBlocks.COPYCAT_BASE.has(material) ? ITEM_CODEC.decode(buffer) : null;
        int brightness = buffer.readUnsignedByte();
        int selected = buffer.readByte();
        LcdMountBounds frame = buffer.readBoolean()
                ? new LcdMountBounds(buffer.readFloat(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat()) : null;
        int count = buffer.readUnsignedByte();
        if (count > DisplayPanel.MAX_PANELS) throw new DecoderException("Too many displays");
        var entries = new ArrayList<Entry>(count);
        for (int i = 0; i < count; i++) {
            String screen = SCREEN_CODEC.decode(buffer);
            int source = buffer.readByte();
            entries.add(new Entry(screen, source, source == NEW_DATA || source == SETTINGS_DATA ? DATA_CODEC.decode(buffer) : null,
                    buffer.readFloat(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
                    buffer.readFloat(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
                    buffer.readBoolean()));
        }
        return new SetLayoutPayload(pos, requestId, previous, previousBaseThickness, baseThickness, previousTopThickness, topThickness,
                previousMaterial, material, materialItem, brightness, selected, frame, entries);
    }

    private static BlockState readMaterial(ByteBuf buffer) {
        int id = ByteBufCodecs.VAR_INT.decode(buffer);
        if (id == 0) return null;
        BlockState state = Block.BLOCK_STATE_REGISTRY.byId(id - 1);
        if (state == null) throw new DecoderException("Invalid material ID");
        return state;
    }

    private static void writeMaterial(ByteBuf buffer, BlockState state) {
        ByteBufCodecs.VAR_INT.encode(buffer, state == null ? 0 : Block.getId(state) + 1);
    }

    private static void write(ByteBuf buffer, SetLayoutPayload payload) {
        BlockPos.STREAM_CODEC.encode(buffer, payload.pos);
        ByteBufCodecs.VAR_INT.encode(buffer, payload.requestId);
        buffer.writeInt(payload.previous);
        buffer.writeByte(payload.previousBaseThickness);
        buffer.writeByte(payload.baseThickness);
        buffer.writeByte(payload.previousTopThickness);
        buffer.writeByte(payload.topThickness);
        writeMaterial(buffer, payload.previousMaterial);
        writeMaterial(buffer, payload.material);
        if (payload.materialItem != null) ITEM_CODEC.encode(buffer, payload.materialItem);
        buffer.writeByte(payload.brightness);
        buffer.writeByte(payload.selected);
        buffer.writeBoolean(payload.frame != null);
        if (payload.frame != null) {
            buffer.writeFloat(payload.frame.minX()).writeFloat(payload.frame.maxX())
                    .writeFloat(payload.frame.minY()).writeFloat(payload.frame.maxY());
        }
        buffer.writeByte(payload.entries.size());
        for (Entry entry : payload.entries) {
            SCREEN_CODEC.encode(buffer, entry.screen);
            buffer.writeByte(entry.source);
            if (entry.source == NEW_DATA || entry.source == SETTINGS_DATA) DATA_CODEC.encode(buffer, entry.newData);
            buffer.writeFloat(entry.x).writeFloat(entry.y).writeFloat(entry.width).writeFloat(entry.height)
                    .writeFloat(entry.yaw).writeFloat(entry.pitch).writeFloat(entry.roll)
                    .writeFloat(entry.thickness).writeFloat(entry.depth);
            buffer.writeBoolean(entry.printed);
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("9")
                .playToClient(SetLayoutResultPayload.TYPE, SetLayoutResultPayload.CODEC,
                        (payload, context) -> SetLayoutResultPayload.receiver.accept(payload))
                .playToServer(TYPE, CODEC, (payload, context) -> context.reply(
                        new SetLayoutResultPayload(payload.pos, payload.requestId, Optional.ofNullable(payload.apply(context.player())))));
    }

    public Component apply(Player player) {
        var level = player.level();
        if (!player.mayBuild() || player.isSpectator()) return Component.translatable("create_train_controlling_systems.lcd.layout_permission");
        if (!level.hasChunkAt(pos) || !player.canInteractWithBlock(pos, 1.0)
                || !(level.getBlockEntity(pos) instanceof LcdBlockEntity lcd)) {
            return Component.translatable("create_train_controlling_systems.lcd.layout_unavailable");
        }
        if (!level.mayInteract(player, pos)) return Component.translatable("create_train_controlling_systems.lcd.layout_permission");
        if (lcd.panels().hashCode() != previous || lcd.baseThickness() != previousBaseThickness
                || lcd.topThickness() != previousTopThickness
                || previousMaterial != null && lcd.getMaterial() != previousMaterial) {
            return Component.translatable("create_train_controlling_systems.lcd.layout_changed");
        }
        if (!player.hasPermissions(2) && entries.stream().anyMatch(entry -> entry.source == NEW_DATA)) {
            return Component.translatable("create_train_controlling_systems.lcd.preset.data_permission");
        }
        var panels = new ArrayList<DisplayPanel>();
        try {
            for (Entry entry : entries) {
                if (entry.source < SETTINGS_DATA || entry.source >= lcd.panels().size()) {
                    return Component.translatable("create_train_controlling_systems.lcd.invalid_screen");
                }
                String data = switch (entry.source) {
                    case EMPTY_DATA -> "{}";
                    case NEW_DATA, SETTINGS_DATA -> entry.newData;
                    default -> lcd.panels().get(entry.source).content().data();
                };
                var content = new DisplayContent(entry.screen, data);
                if (entry.source == SETTINGS_DATA && !ScreenSettings.valid(content)) return Component.translatable("create_train_controlling_systems.lcd.invalid_screen");
                panels.add(new DisplayPanel(content, entry.x, entry.y,
                        entry.width, entry.height, entry.yaw, entry.pitch, entry.roll, entry.thickness, entry.depth, entry.printed));
            }
        } catch (IllegalArgumentException exception) {
            return Component.translatable("create_train_controlling_systems.lcd.invalid_screen");
        }
        var inventory = player.getInventory();
        var displayItem = CTItems.TRAIN_LCD_SCREEN.get();
        var displayStacks = Stream.concat(inventory.items.stream(), inventory.offhand.stream())
                .filter(stack -> stack.is(displayItem)).toList();
        // Printed displays take no LCD display item.
        int delta = lcd.extraDisplays(panels) - lcd.extraDisplayCount();
        if (!player.isCreative() && delta > 0
                && displayStacks.stream().mapToInt(ItemStack::getCount).sum() < delta) {
            return Component.translatable("create_train_controlling_systems.lcd.display_items_required", delta);
        }
        ItemStack oldMaterialItem = lcd.getConsumedItem();
        ItemStack newMaterialItem = oldMaterialItem;
        boolean changeMaterial = material != null && material != lcd.getMaterial();
        if (changeMaterial && !lcd.getMaterial().is(material.getBlock())) {
            if (materialItem == null) {
                newMaterialItem = ItemStack.EMPTY;
            } else {
                ResourceLocation itemId = ResourceLocation.tryParse(materialItem);
                Item item = itemId == null ? null : BuiltInRegistries.ITEM.getOptional(itemId).orElse(null);
                var block = (LcdBlock) lcd.getBlockState().getBlock();
                var accepted = item == null ? null : block.getAcceptedBlockState(level, pos, new ItemStack(item), null);
                if (accepted == null || !material.is(accepted.getBlock())) {
                    return Component.translatable("create_train_controlling_systems.lcd.preset.invalid_material");
                }
                newMaterialItem = player.isCreative() ? new ItemStack(item)
                        : Stream.concat(inventory.items.stream(), inventory.offhand.stream())
                                .filter(stack -> stack.is(item)).findFirst().orElse(ItemStack.EMPTY);
                if (newMaterialItem.isEmpty()) {
                    return Component.translatable("create_train_controlling_systems.lcd.preset.material_required", item.getDescription());
                }
            }
        }
        if (lcd.baseThickness() != baseThickness || lcd.topThickness() != topThickness) {
            if (!level.setBlockAndUpdate(pos, lcd.getBlockState()
                    .setValue(LcdBlock.THICKNESS, baseThickness)
                    .setValue(LcdBlock.TOP_THICKNESS, topThickness == baseThickness ? 0 : topThickness + 1))) {
                return Component.translatable("create_train_controlling_systems.lcd.layout_changed");
            }
        }
        if (changeMaterial) {
            if (newMaterialItem != oldMaterialItem) {
                lcd.setConsumedItem(newMaterialItem);
                if (!player.isCreative() && !newMaterialItem.isEmpty()) newMaterialItem.shrink(1);
            }
            lcd.setMaterial(material);
            // Create can inherit a neighboring copycat's properties on the first material change.
            if (lcd.getMaterial() != material) lcd.setMaterial(material);
        }
        lcd.setPanels(panels);
        lcd.setBrightness(brightness);
        lcd.setFrame(frame);
        // What /cfslcd screen and pulling a display off by hand act on afterwards.
        lcd.select(selected);
        if (!player.isCreative()) {
            if (delta > 0) removeDisplayItems(displayStacks, delta);
            if (delta < 0) inventory.placeItemBackInInventory(new ItemStack(displayItem, -delta));
            if (newMaterialItem != oldMaterialItem && !oldMaterialItem.isEmpty()) {
                inventory.placeItemBackInInventory(oldMaterialItem);
            }
            inventory.setChanged();
        }
        return null;
    }

    private static void removeDisplayItems(List<ItemStack> stacks, int delta) {
        for (ItemStack stack : stacks) {
            int used = Math.min(delta, stack.getCount());
            stack.shrink(used);
            delta -= used;
            if (delta == 0) break;
        }
    }

    @Override
    public Type<SetLayoutPayload> type() {
        return TYPE;
    }

    public record Entry(String screen, int source, String newData, float x, float y, float width, float height,
                        float yaw, float pitch, float roll, float thickness, float depth, boolean printed) {}
}
