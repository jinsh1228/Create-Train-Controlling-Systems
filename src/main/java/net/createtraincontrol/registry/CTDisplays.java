package net.createtraincontrol.registry;

import java.util.function.Supplier;

import com.simibubi.create.api.behaviour.display.DisplaySource;
import com.simibubi.create.api.behaviour.display.DisplayTarget;
import com.simibubi.create.api.registry.CreateRegistries;

import net.createfrontier.registry.FSDisplays;
import net.createtraincontrol.CreateTrainControl;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class CTDisplays {
    private static final DeferredRegister<DisplaySource> SOURCES = DeferredRegister.create(CreateRegistries.DISPLAY_SOURCE, CreateTrainControl.MOD_ID);
    public static final Supplier<DisplaySource> RAIL_DISPATCH = SOURCES.register("rail_dispatch", net.createtraincontrol.train.dispatch.DispatchDisplaySource::new);
    private static final DeferredRegister<DisplayTarget> TARGETS = DeferredRegister.create(CreateRegistries.DISPLAY_TARGET, CreateTrainControl.MOD_ID);
    public static final Supplier<DisplayTarget> TRAIN_LCD = TARGETS.register("train_lcd", net.createtraincontrol.lcd.block.LcdDisplayTarget::new);

    static {
        LegacyIds.moved(SOURCES, "rail_dispatch");
        LegacyIds.moved(TARGETS, "train_lcd");
    }

    private CTDisplays() { }

    public static void register(IEventBus bus) {
        SOURCES.register(bus);
        TARGETS.register(bus);
        bus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(() -> {
            DisplayTarget.BY_BLOCK.register(CTBlocks.TRAIN_LCD.get(), TRAIN_LCD.get());
            DisplayTarget.BY_BLOCK.register(CTBlocks.TRAIN_LCD_BASE.get(), TRAIN_LCD.get());
            DisplaySource.BY_BLOCK_ENTITY.add(CTBlocks.DISPATCH_ENTITY.get(), RAIL_DISPATCH.get());
            // the dispatch panel fills a whole display board; the microcomputer LCD does not offer it
            net.createfrontier.api.display.MicroDisplaySources.exclude(CreateTrainControl.location("rail_dispatch"));
            DisplaySource.BY_BLOCK_ENTITY.add(CTBlocks.TRAIN_MONITOR_ENTITY.get(), FSDisplays.MACHINE.get());
            DisplaySource.BY_BLOCK_ENTITY.add(CTBlocks.UNDERFLOOR_ENTITY.get(), FSDisplays.MACHINE.get());
        }));
    }
}
