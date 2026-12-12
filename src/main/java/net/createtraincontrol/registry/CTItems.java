package net.createtraincontrol.registry;

import net.createtraincontrol.CreateTrainControl;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class CTItems {
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CreateTrainControl.MOD_ID);
    /** Railway feeder wire; catenaries, substations and monorail feeds are strung with it. */
    public static final DeferredItem<Item> HIGH_CAPACITY_WIRE = item("high_capacity_wire");
    public static final DeferredItem<net.createtraincontrol.item.HighCapacitySpoolItem> HIGH_CAPACITY_SPOOL =
        ITEMS.registerItem("high_capacity_wire_spool", net.createtraincontrol.item.HighCapacitySpoolItem::new);
    public static final DeferredItem<Item> TRAIN_LCD_SCREEN = item("train_lcd_screen");

    static {
        LegacyIds.moved(ITEMS, "high_capacity_wire_spool");
    }

    private CTItems() { }

    private static DeferredItem<Item> item(String name) {
        LegacyIds.moved(ITEMS, name);
        return ITEMS.registerSimpleItem(name);
    }

    public static Iterable<? extends net.neoforged.neoforge.registries.DeferredHolder<Item, ? extends Item>> all() {
        return ITEMS.getEntries();
    }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
    }
}
