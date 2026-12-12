package net.createtraincontrol.registry;

import net.createtraincontrol.CreateTrainControl;
import net.minecraft.resources.ResourceLocation;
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

    public static void moved(DeferredRegister<?> register, String path) {
        register.addAlias(old(path), CreateTrainControl.location(path));
        MOVED.add(path);
    }
}
