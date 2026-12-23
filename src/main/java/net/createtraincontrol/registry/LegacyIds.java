package net.createtraincontrol.registry;

import java.util.List;

import com.mojang.serialization.Codec;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.compat.Mods;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Unit;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Everything in this mod was registered by Create: Frontier Science (create_frontier_science) before 0.24.0.
 * Each moved entry keeps its path and answers to its old id, so saved worlds, recipes and schematics keep working.
 */
public final class LegacyIds {
    public static final String FRONTIER = "create_frontier_science";

    private LegacyIds() { }

    public static ResourceLocation old(String path) {
        return ResourceLocation.fromNamespaceAndPath(FRONTIER, path);
    }

    /** The id this mod uses now for an id that Create: Frontier Science used to own, or the id itself. */
    public static ResourceLocation current(ResourceLocation id) {
        return id.getNamespace().equals(FRONTIER) && MOVED.contains(id.getPath()) ? CreateTrainControl.location(id.getPath()) : id;
    }

    private static final java.util.Set<String> MOVED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** An id saved by name outside a registry (Create's track points and schedule instructions) that moved with the same path. */
    public static void moved(String path) {
        MOVED.add(path);
    }

    /**
     * An entry taken over from Create: Frontier Science in 0.2.2. That mod still registers its own, so the old id only leads here where it
     * is not installed: its worlds then keep their computers and boards.
     */
    public static void ported(DeferredRegister<?> register, String old, String path) {
        if (!Mods.loaded(FRONTIER)) {
            register.addAlias(old(old), CreateTrainControl.location(path));
        }
    }

    /**
     * The CPU designs that Create: Frontier Science kept on chips and clusters. This mod has no designs, but an item naming an unknown
     * component would not load at all, so the names stay known, without their content, where that mod is not installed.
     */
    public static void components(IEventBus bus) {
        if (Mods.loaded(FRONTIER)) {
            return;
        }
        var components = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, FRONTIER);
        for (String path : List.of("cpu_chip", "cpu_lot")) {
            components.<Unit>registerComponentType(path,
                builder -> builder.persistent(Codec.unit(Unit.INSTANCE)).networkSynchronized(StreamCodec.unit(Unit.INSTANCE)));
        }
        components.register(bus);
    }

    public static void moved(DeferredRegister<?> register, String path) {
        register.addAlias(old(path), CreateTrainControl.location(path));
        MOVED.add(path);
    }
}
