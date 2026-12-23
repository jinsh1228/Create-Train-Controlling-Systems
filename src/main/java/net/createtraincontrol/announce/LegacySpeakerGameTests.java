package net.createtraincontrol.announce;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTAnnounce;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class LegacySpeakerGameTests {
    /** A Train Speaker placed with Create: Media Systems (which no longer has one) is read as ours, facing kept. */
    @GameTest(template = "test_empty")
    public static void mediaSystemsTrainSpeakerBecomesOurs(GameTestHelper helper) {
        if (net.createtraincontrol.compat.Mods.loaded("create_media_systems")) {
            // a version that has its own keeps it
            helper.succeed();
            return;
        }
        CompoundTag saved = new CompoundTag();
        saved.putString("Name", "create_media_systems:train_speaker");
        CompoundTag properties = new CompoundTag();
        properties.putString("facing", "west");
        saved.put("Properties", properties);
        BlockState state = NbtUtils.readBlockState(helper.getLevel().holderLookup(Registries.BLOCK), saved);
        helper.assertTrue(state.is(CTAnnounce.TRAIN_SPEAKER.get()), "read as the CTCS train speaker, got " + state);
        helper.assertTrue(state.getValue(BlockStateProperties.FACING) == Direction.WEST, "facing kept");
        helper.assertTrue(BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
            "create_media_systems", "train_speaker")) == CTAnnounce.TRAIN_SPEAKER.get().asItem(), "the item too");
        helper.succeed();
    }
}
