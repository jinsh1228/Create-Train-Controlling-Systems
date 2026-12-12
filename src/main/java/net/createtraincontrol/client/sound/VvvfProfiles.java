package net.createtraincontrol.client.sound;

import net.createtraincontrol.CreateTrainControl;

import java.util.HashMap;
import java.util.Map;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import net.createfrontier.CreateFrontier;
import net.createtraincontrol.train.sound.VvvfProfile;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

public final class VvvfProfiles extends SimpleJsonResourceReloadListener {
    private static Map<ResourceLocation, VvvfProfile> current = Map.of();

    public VvvfProfiles() {
        super(new Gson(), "vvvf_profiles");
    }

    public static VvvfProfile get(String type) {
        return current.getOrDefault(CreateTrainControl.location(type), switch (net.createtraincontrol.train.sound.VvvfVariants.generation(type)) {
            case "sic" -> VvvfProfile.SIC;
            case "igbt" -> VvvfProfile.IGBT;
            default -> VvvfProfile.GTO;
        });
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> json, ResourceManager manager, ProfilerFiller profiler) {
        var profiles = new HashMap<ResourceLocation, VvvfProfile>();
        json.forEach((id, element) -> {
            if (!id.getNamespace().equals(CreateTrainControl.MOD_ID) || !net.createtraincontrol.train.sound.VvvfVariants.ALL.contains(id.getPath())) {
                return;
            }
            try {
                profiles.put(id, VvvfProfile.read(element));
            } catch (RuntimeException failure) {
                org.slf4j.LoggerFactory.getLogger(VvvfProfiles.class).warn("Invalid VVVF profile {}; using the generic built-in profile", id, failure);
            }
        });
        current = Map.copyOf(profiles);
        VvvfAudio.clear();
    }
}
