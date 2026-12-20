package net.createtraincontrol.lcd.block;

import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTItems;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.simibubi.create.content.decoration.copycat.CopycatBlockEntity;
import com.simibubi.create.content.equipment.clipboard.ClipboardCloneable;

import net.createfrontier.screen.DisplayContent;
import net.createtraincontrol.lcd.DisplayPanel;
import net.createtraincontrol.lcd.LcdMountBounds;
import net.createtraincontrol.lcd.ScreenSettings;
import net.createtraincontrol.lcd.train.StationTarget;
import net.createfrontier.registry.FSBlocks;
import net.createfrontier.registry.FSItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

public final class LcdBlockEntity extends CopycatBlockEntity implements ClipboardCloneable, net.createtraincontrol.collision.WideCollision.Collider {
    public static final ModelProperty<LcdMountBounds> MOUNT_BOUNDS = new ModelProperty<>();
    private List<DisplayPanel> panels;
    private LcdMountBounds mountBounds = LcdMountBounds.DEFAULT;
    /** The mount's extent as a player set it in the designer; null while it follows the displays. */
    private LcdMountBounds frame;
    private int brightness = 100;
    private int selected;

    public LcdBlockEntity(BlockPos pos, BlockState state) {
        super(CTBlocks.TRAIN_LCD_ENTITY.get(), pos, state);
        panels = defaultPanels();
        mountBounds = bounds();
    }

    // The mount's solid boxes in world coordinates, for the extent and block state they were made for.
    private List<net.minecraft.world.phys.AABB> wideBoxes = List.of();
    private net.minecraft.world.phys.AABB wideBounds;
    private Object wideKey;

    @Override
    public void onLoad() {
        super.onLoad();
        trackWide();
    }

    // Also when the extent changes, since a block entity placed during a tick is loaded only at the next one.
    private void trackWide() {
        if (!isRemoved()) net.createtraincontrol.collision.WideCollision.add(level, this);
    }

    @Override
    public void invalidate() {
        super.invalidate();
        net.createtraincontrol.collision.WideCollision.remove(level, this);
    }

    /** The whole stretched mount is solid, also where it reaches further than one block from this one. */
    @Override
    public net.minecraft.world.phys.AABB wideBounds() {
        refreshWide();
        return wideBounds;
    }

    @Override
    public List<net.minecraft.world.phys.AABB> boxes() {
        refreshWide();
        return wideBoxes;
    }

    private void refreshWide() {
        var state = getBlockState();
        var key = List.of(mountBounds, state);
        if (key.equals(wideKey)) return;
        if (!(state.getBlock() instanceof LcdBlock) || mountBounds.equals(LcdMountBounds.DEFAULT)) {
            wideBoxes = List.of();
            wideBounds = null;
        } else {
            var shape = LcdBlock.wideShape(mountBounds, LcdBlock.topThickness(state), state.getValue(LcdBlock.THICKNESS))
                    .get(state.getValue(LcdBlock.FACING));
            wideBoxes = shape.toAabbs().stream().map(box -> box.move(worldPosition)).toList();
            wideBounds = shape.bounds().move(worldPosition);
        }
        wideKey = key;
    }

    /** Brightness of every display on this mount in percent. */
    public int brightness() {
        return brightness;
    }

    public void setBrightness(int percent) {
        int value = Math.clamp(percent, 0, 100);
        if (value != brightness) {
            brightness = value;
            notifyUpdate();
        }
    }

    @Override
    public String getClipboardKey() {
        return "TrainLcd";
    }

    @Override
    public boolean writeToClipboard(HolderLookup.Provider registries, CompoundTag tag, Direction side) {
        if (panels.isEmpty() || isVirtual()) {
            return false;
        }
        writePanels(tag);
        tag.putInt("Top", topThickness());
        tag.putInt("Bottom", baseThickness());
        return true;
    }

    @Override
    public boolean readFromClipboard(HolderLookup.Provider registries, CompoundTag tag, Player player, Direction side, boolean simulate) {
        if (!tag.contains("Panels") || isVirtual()) {
            return false;
        }
        List<DisplayPanel> copied = readPanels(tag, List.of());
        // Settings an ordinary player may not write stay with operators, as for the commands.
        boolean restricted = copied.stream().anyMatch(panel -> !panel.content().data().equals("{}")
            && !ScreenSettings.valid(panel.content()) && !panels.contains(panel));
        if (restricted && !player.hasPermissions(2) || !pay(player, copied, true)) {
            return false;
        }
        if (!simulate) {
            pay(player, copied, false);
            setPanels(copied);
            // A clipboard copied before the brightness was part of the copy leaves it as it is.
            if (tag.contains("Brightness", Tag.TAG_ANY_NUMERIC)) {
                setBrightness(readBrightness(tag));
            }
            setMount(tag.getInt("Top"), tag.getInt("Bottom"));
            // A copy without a frame comes from a mount that follows its displays.
            setFrame(readFrame(tag));
        }
        return true;
    }

    /** Saves made while the brightness was a wrench value box keep it under Create's scroll value key. */
    private static int readBrightness(CompoundTag tag) {
        String key = tag.contains("Brightness", Tag.TAG_ANY_NUMERIC) ? "Brightness" : "ScrollValue";
        return tag.contains(key, Tag.TAG_ANY_NUMERIC) ? Math.clamp(tag.getInt(key), 0, 100) : 100;
    }

    public DisplayContent content() {
        return panels.isEmpty() ? DisplayPanel.DEFAULT_CONTENT : panels.getFirst().content();
    }

    public void setContent(DisplayContent content) {
        if (panels.isEmpty())
            throw new IllegalArgumentException("Add a display before setting its data");
        var updated = new ArrayList<>(panels);
        updated.set(0, updated.getFirst().withContent(content));
        setPanels(updated);
    }

    public List<DisplayPanel> panels() {
        return panels;
    }

    /** The extent the mount is drawn with: the frame set by hand, or else the one that fits the displays. */
    public LcdMountBounds mountBounds() {
        return mountBounds;
    }

    public LcdMountBounds frame() {
        return frame;
    }

    /** Sets the mount's extent by hand; null lets it follow the displays again. Throws IllegalArgumentException out of range. */
    public void setFrame(LcdMountBounds frame) {
        if (frame != null && !frame.valid()) {
            throw new IllegalArgumentException("Mount frame is out of range");
        }
        if (!Objects.equals(this.frame, frame)) {
            this.frame = frame;
            mountBounds = bounds();
            trackWide();
            notifyUpdate();
        }
    }

    private LcdMountBounds bounds() {
        return frame != null ? frame : LcdMountBounds.of(panels);
    }

    @Override
    public ModelData getModelData() {
        return super.getModelData().derive().with(MOUNT_BOUNDS, mountBounds).build();
    }

    public int baseThickness() {
        return getBlockState().getValue(LcdBlock.THICKNESS);
    }

    public int topThickness() {
        return LcdBlock.topThickness(getBlockState());
    }

    public int includedDisplays() {
        return getBlockState().is(CTBlocks.TRAIN_LCD.get()) ? 1 : 0;
    }

    /** LCD display items held beyond the one a train LCD includes; printed displays hold none. */
    public int extraDisplayCount() {
        return extraDisplays(panels);
    }

    /** The LCD display items {@code panels} would hold on this mount. */
    public int extraDisplays(List<DisplayPanel> panels) {
        return Math.max(0, DisplayPanel.screens(panels) - includedDisplays());
    }

    public void setPanels(List<DisplayPanel> panels) {
        if (this.panels.equals(panels)) return;
        this.panels = List.copyOf(panels);
        mountBounds = bounds();
        trackWide();
        notifyUpdate();
    }

    /**
     * The display last stuck on or last selected in the designer, or -1 without displays. Pulling a display off by
     * hand and /cfslcd screen act on it.
     */
    public int selected() {
        return panels.isEmpty() ? -1 : Math.clamp(selected, 0, panels.size() - 1);
    }

    public void select(int index) {
        if (index >= 0 && index < panels.size() && index != selected) {
            selected = index;
            notifyUpdate();
        }
    }

    /** Changes what the selected display shows and keeps its settings. Throws IllegalArgumentException for an invalid ID. */
    public void setScreen(String screen) {
        if (selected() >= 0) {
            DisplayPanel panel = panels.get(selected());
            replace(selected(), panel.withContent(new DisplayContent(screen, panel.content().data())));
        }
    }

    /** Binds a display to a Create station, as a Display Link from that station does. */
    public void setStation(int index, String name) {
        if (index < 0 || index >= panels.size() || name == null || name.isBlank() || name.length() > StationTarget.MAX_NAME) {
            return;
        }
        DisplayPanel panel = panels.get(index);
        var target = StationTarget.read(panel.content().data());
        if (target != null && target.kind().equals("name") && target.value().equals(name)) {
            return; // Preserve the platform entered on the linked display.
        }
        JsonObject data = JsonParser.parseString(panel.content().data()).getAsJsonObject();
        JsonObject station = new JsonObject();
        station.addProperty("kind", "name");
        station.addProperty("value", name);
        if (!station.equals(data.get("station"))) {
            data.add("station", station);
            try {
                replace(index, panel.withContent(new DisplayContent(panel.content().screen(), data.toString())));
            } catch (IllegalArgumentException exception) {
                LogUtils.getLogger()
                        .warn(
                                "Cannot bind the CFS LCD at {} to station {}: {}",
                                worldPosition,
                                name,
                                exception.getMessage());
            }
        }
    }

    private void replace(int index, DisplayPanel panel) {
        var updated = new ArrayList<>(panels);
        updated.set(index, panel);
        setPanels(updated);
    }

    /** Depth of the mount at its top and bottom edge in sixteenths; both cannot be zero. */
    public void setMount(int top, int bottom) {
        if (top < 0 || top > 12 || bottom < 0 || bottom > 12 || top + bottom == 0 || level == null) {
            return;
        }
        if (top != topThickness() || bottom != baseThickness()) {
            level.setBlockAndUpdate(worldPosition, getBlockState().setValue(LcdBlock.THICKNESS, bottom)
                .setValue(LcdBlock.TOP_THICKNESS, top == bottom ? 0 : top + 1));
        }
    }

    /**
     * Takes or returns the LCD display items a change to the displays {@code panels} costs. A train LCD includes one
     * display, and printed displays take none. Returns false, with a message to the player, when the items are missing;
     * nothing moves while simulating.
     */
    public boolean pay(Player player, List<DisplayPanel> panels, boolean simulate) {
        int delta = extraDisplays(panels) - extraDisplayCount();
        if (player.isCreative() || delta == 0) {
            return true;
        }
        var inventory = player.getInventory();
        var item = CTItems.TRAIN_LCD_SCREEN.get();
        var stacks = Stream.concat(inventory.items.stream(), inventory.offhand.stream()).filter(stack -> stack.is(item)).toList();
        if (delta > 0 && stacks.stream().mapToInt(ItemStack::getCount).sum() < delta) {
            player.displayClientMessage(
                    Component.translatable(
                            "create_train_controlling_systems.lcd.display_items_required", delta),
                    true);
            return false;
        }
        if (simulate) {
            return true;
        }
        if (delta < 0) {
            inventory.placeItemBackInInventory(new ItemStack(item, -delta));
        }
        for (ItemStack stack : stacks) {
            if (delta <= 0) {
                break;
            }
            int used = Math.min(delta, stack.getCount());
            stack.shrink(used);
            delta -= used;
        }
        inventory.setChanged();
        return true;
    }

    /** Sticks one more display onto the mount, centred where the player clicked, and selects it. */
    public boolean attach(Player player, Vec3 hit) {
        if (panels.size() >= DisplayPanel.MAX_PANELS) {
            player.displayClientMessage(
                    Component.translatable(
                            "create_train_controlling_systems.lcd.full", DisplayPanel.MAX_PANELS),
                    true);
            return false;
        }
        Direction facing = getBlockState().getValue(LcdBlock.FACING);
        Direction up = facing == Direction.UP ? Direction.SOUTH : facing == Direction.DOWN ? Direction.NORTH : Direction.UP;
        Direction right = facing.getAxis().isHorizontal() ? facing.getCounterClockWise() : Direction.WEST;
        Vec3 local = hit.subtract(Vec3.atCenterOf(worldPosition));
        float x = Math.round((8 + local.dot(Vec3.atLowerCornerOf(right.getNormal())) * 16) * 2) / 2f;
        float y = Math.round((8 + local.dot(Vec3.atLowerCornerOf(up.getNormal())) * 16) * 2) / 2f;
        var updated = new ArrayList<>(panels);
        updated.add(new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, Math.clamp(x, 0, 16), Math.clamp(y, 0, 16), 14, 7, 0, 0, 0));
        if (!pay(player, updated, false)) {
            return false;
        }
        selected = updated.size() - 1;
        setPanels(updated);
        return true;
    }

    /** Takes the selected display off the mount and returns its item. */
    public boolean detach(Player player) {
        if (panels.isEmpty()) {
            return false;
        }
        var updated = new ArrayList<>(panels);
        updated.remove(selected());
        // A printed display returns no item.
        pay(player, updated, false);
        selected = Math.max(0, selected() - 1);
        setPanels(updated);
        return true;
    }

    private List<DisplayPanel> defaultPanels() {
        if (getBlockState().is(CTBlocks.STATION_SIGN.get())) {
            return List.of(net.createtraincontrol.lcd.StationSign.PANEL);
        }
        return includedDisplays() == 0 ? List.of() : List.of(DisplayPanel.DEFAULT);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        panels = readPanels(tag, defaultPanels());
        selected = tag.getInt("Selected");
        brightness = readBrightness(tag);
        frame = readFrame(tag);
        var previousBounds = mountBounds;
        mountBounds = bounds();
        if (clientPacket && !previousBounds.equals(mountBounds) && level != null && !isVirtual()) {
            requestModelDataUpdate();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 16);
        }
    }

    public static List<DisplayPanel> readPanels(CompoundTag tag, List<DisplayPanel> fallback) {
        if (tag.contains("Panels", Tag.TAG_LIST)) {
            var saved = tag.getList("Panels", Tag.TAG_COMPOUND);
            var loaded = new ArrayList<DisplayPanel>();
            for (int i = 0; i < Math.min(saved.size(), DisplayPanel.MAX_PANELS); i++) {
                var panel = saved.getCompound(i);
                try {
                    loaded.add(
                            new DisplayPanel(
                                    readContent(panel),
                                    panel.getFloat("X"),
                                    panel.getFloat("Y"),
                                    panel.getFloat("Width"),
                                    panel.getFloat("Height"),
                                    panel.getFloat("Yaw"),
                                    panel.getFloat("Pitch"),
                                    panel.getFloat("Roll"),
                                    panel.getFloat("Thickness"),
                                    panel.getFloat("Depth"),
                                    panel.getBoolean("Printed")));
                } catch (IllegalArgumentException exception) {
                    LogUtils.getLogger()
                            .warn("Invalid CFS LCD display: {}", exception.getMessage());
                }
            }
            return List.copyOf(loaded);
        }
        if (!tag.contains("Screen", Tag.TAG_STRING)) return fallback;
        try {
            return List.of(DisplayPanel.DEFAULT.withContent(readContent(tag)));
        } catch (IllegalArgumentException exception) {
            LogUtils.getLogger().warn("Invalid CFS LCD content: {}", exception.getMessage());
            return fallback;
        }
    }

    private static LcdMountBounds readFrame(CompoundTag tag) {
        if (!tag.contains("Frame", Tag.TAG_COMPOUND)) {
            return null;
        }
        var saved = tag.getCompound("Frame");
        var frame = new LcdMountBounds(saved.getFloat("MinX"), saved.getFloat("MaxX"), saved.getFloat("MinY"), saved.getFloat("MaxY"));
        if (!frame.valid()) {
            LogUtils.getLogger().warn("Invalid CFS LCD mount frame: {}", frame);
            return null;
        }
        return frame;
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        writePanels(tag);
    }

    @Override
    public void writeSafe(CompoundTag tag, HolderLookup.Provider registries) {
        super.writeSafe(tag, registries);
        writePanels(tag);
    }

    private static DisplayContent readContent(CompoundTag tag) {
        return new DisplayContent(
                net.createtraincontrol.lcd.TrainScreens.current(tag.getString("Screen")),
                tag.contains("Data", Tag.TAG_STRING) ? tag.getString("Data") : "{}");
    }

    public void writePanels(CompoundTag tag) {
        tag.putInt("Selected", selected);
        tag.putInt("Brightness", brightness);
        if (frame != null) {
            var extent = new CompoundTag();
            extent.putFloat("MinX", frame.minX());
            extent.putFloat("MaxX", frame.maxX());
            extent.putFloat("MinY", frame.minY());
            extent.putFloat("MaxY", frame.maxY());
            tag.put("Frame", extent);
        }
        var saved = new ListTag();
        for (DisplayPanel panel : panels) {
            var entry = new CompoundTag();
            entry.putString("Screen", panel.content().screen());
            entry.putString("Data", panel.content().data());
            entry.putFloat("X", panel.x());
            entry.putFloat("Y", panel.y());
            entry.putFloat("Width", panel.width());
            entry.putFloat("Height", panel.height());
            entry.putFloat("Yaw", panel.yaw());
            entry.putFloat("Pitch", panel.pitch());
            entry.putFloat("Roll", panel.roll());
            entry.putFloat("Thickness", panel.thickness());
            entry.putFloat("Depth", panel.depth());
            if (panel.printed()) entry.putBoolean("Printed", true);
            saved.add(entry);
        }
        tag.put("Panels", saved);
    }
}
