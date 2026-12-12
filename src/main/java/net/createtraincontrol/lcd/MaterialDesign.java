package net.createtraincontrol.lcd;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

public record MaterialDesign(String state, String item) {
    public MaterialDesign {
        if (state == null || state.isEmpty()) throw new IllegalArgumentException("Invalid material state");
        ResourceLocation id = item == null ? null : ResourceLocation.tryParse(item);
        if (id == null) throw new IllegalArgumentException("Invalid material item");
        item = id.toString();
    }

    public static MaterialDesign capture(BlockState state, ItemStack consumed) {
        var item = consumed.isEmpty() ? state.getBlock().asItem() : consumed.getItem();
        return new MaterialDesign(encode(state).toString(), BuiltInRegistries.ITEM.getKey(item).toString());
    }

    public BlockState blockState() {
        try {
            var json = JsonParser.parseString(state);
            var decoded = BlockState.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow(IllegalArgumentException::new);
            if (!encode(decoded).equals(json)) throw new IllegalArgumentException("Invalid material state");
            return decoded;
        } catch (JsonParseException exception) {
            throw new IllegalArgumentException("Invalid material state", exception);
        }
    }

    private static JsonElement encode(BlockState state) {
        return BlockState.CODEC.encodeStart(JsonOps.INSTANCE, state).getOrThrow(IllegalArgumentException::new);
    }
}
