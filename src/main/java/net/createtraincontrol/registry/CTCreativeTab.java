package net.createtraincontrol.registry;

import net.createtraincontrol.CreateTrainControl;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class CTCreativeTab {
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, CreateTrainControl.MOD_ID);

    static {
        TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup." + CreateTrainControl.MOD_ID))
            .icon(() -> CTBlocks.UNDERFLOOR_IGBT.get().asItem().getDefaultInstance())
            .withTabsBefore(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(LegacyIds.FRONTIER, "main"))
            .displayItems((parameters, output) -> {
                for (var item : CTItems.all()) {
                    output.accept(item.get());
                }
            })
            .build());
    }

    private CTCreativeTab() { }

    public static void register(IEventBus bus) {
        TABS.register(bus);
    }
}
