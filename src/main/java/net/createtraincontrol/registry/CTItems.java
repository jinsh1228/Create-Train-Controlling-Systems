package net.createtraincontrol.registry;

import java.util.List;
import java.util.stream.Stream;

import com.simibubi.create.content.processing.sequenced.SequencedAssemblyItem;

import net.createtraincontrol.item.GpuCardItem;
import net.createtraincontrol.item.InfoLinkToolItem;
import net.createtraincontrol.item.RackClusterItem;
import net.neoforged.neoforge.registries.DeferredHolder;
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

    // Silicon and what is made of it, with Create's processes and the crafting table only.
    public static final DeferredItem<Item> RAW_SILICON = ITEMS.registerSimpleItem("raw_silicon");
    public static final DeferredItem<Item> SILICON = ported("silicon", "metallurgical_silicon", "polysilicon_chunk");
    public static final DeferredItem<Item> SILICON_WAFER = ported("silicon_wafer", "silicon_wafer_low", "silicon_wafer_medium", "silicon_wafer_high");
    public static final DeferredItem<Item> BASIC_IC = ported("basic_ic", "basic_ic");
    public static final DeferredItem<Item> MICROPROCESSOR = ported("microprocessor", "microprocessor");
    public static final DeferredItem<Item> RAM_MODULE = ported("ram_module", "ram_module");
    public static final DeferredItem<Item> ELECTRONIC_CONTROL_BOARD = ported("electronic_control_board", "electronic_control_board");
    public static final DeferredItem<Item> MICROCONTROLLER = ported("microcontroller", "microcontroller");
    public static final DeferredItem<Item> LCD_MODULE = ported("lcd_module", "lcd_module");
    public static final DeferredItem<Item> GTO_POWER_MODULE = ported("gto_power_module", "gto_power_module");
    public static final DeferredItem<Item> IGBT_POWER_MODULE = ported("igbt_power_module", "igbt_power_module");
    public static final DeferredItem<Item> SIC_POWER_MODULE = ported("sic_power_module", "sic_power_module");

    /** Twelve of these fill a server rack. */
    public static final DeferredItem<RackClusterItem> CPU_CLUSTER = ITEMS.registerItem("cpu_cluster", RackClusterItem::new);
    public static final DeferredItem<GpuCardItem> GPU_CARD = ITEMS.registerItem("gpu_card", GpuCardItem::new, new Item.Properties().stacksTo(1));
    /** A second screen for a microcomputer. */
    public static final DeferredItem<Item> SIMPLE_GPU = ITEMS.registerSimpleItem("simple_gpu", new Item.Properties().stacksTo(16));
    public static final DeferredItem<InfoLinkToolItem> INFO_LINK_TOOL = ITEMS.registerItem("info_link_tool", InfoLinkToolItem::new,
        new Item.Properties().stacksTo(1));

    /** Work in progress on Create's sequenced assembly; not in the creative tab. */
    private static final List<DeferredItem<SequencedAssemblyItem>> INCOMPLETE = Stream.of("incomplete_basic_ic", "incomplete_microprocessor",
        "incomplete_lcd_module", "incomplete_power_module").map(name -> ITEMS.registerItem(name, SequencedAssemblyItem::new)).toList();

    static {
        LegacyIds.moved(ITEMS, "high_capacity_wire_spool");
        for (var name : List.of("cpu_cluster", "gpu_card", "simple_gpu", "info_link_tool")) {
            LegacyIds.ported(ITEMS, name, name);
        }
    }

    private CTItems() { }

    private static DeferredItem<Item> item(String name) {
        LegacyIds.moved(ITEMS, name);
        return ITEMS.registerSimpleItem(name);
    }

    /** A material Create: Frontier Science has under these names too. */
    private static DeferredItem<Item> ported(String name, String... old) {
        for (var path : old) {
            LegacyIds.ported(ITEMS, path, name);
        }
        return ITEMS.registerSimpleItem(name);
    }

    /** Every item a player is meant to hold, for the creative tab. */
    public static List<? extends DeferredHolder<Item, ? extends Item>> all() {
        return ITEMS.getEntries().stream().filter(item -> !INCOMPLETE.contains(item)).toList();
    }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
    }
}
