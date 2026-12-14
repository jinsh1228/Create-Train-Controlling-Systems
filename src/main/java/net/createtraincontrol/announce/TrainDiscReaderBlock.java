package net.createtraincontrol.announce;

import java.util.List;

import com.simibubi.create.foundation.block.IBE;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.CenteredSideValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;

import net.createtraincontrol.registry.CTAnnounce;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The train disc reader of Create: Media Systems, which held an announcement schedule. Announcements are now set in the
 * broadcast console, so it only keeps the volume of its train's speakers: hold right-click on it with a wrench.
 * A train with none plays at the volume of each rule.
 */
public class TrainDiscReaderBlock extends Block implements IBE<TrainDiscReaderBlock.Entity> {
    public TrainDiscReaderBlock(Properties properties) {
        super(properties);
    }

    /** The speakers' volume (0 to 1) in this block's saved data; full for readers saved before it had one. */
    public static float volume(CompoundTag data) {
        return data.contains(PercentSetting.DEFAULT_TAG) ? data.getInt(PercentSetting.DEFAULT_TAG) / 100f : 1;
    }

    @Override
    public Class<Entity> getBlockEntityClass() {
        return Entity.class;
    }

    @Override
    public BlockEntityType<? extends Entity> getBlockEntityType() {
        return CTAnnounce.TRAIN_DISC_READER_ENTITY.get();
    }

    public static class Entity extends SmartBlockEntity {
        private ScrollValueBehaviour volume;

        public Entity(BlockPos pos, BlockState state) {
            super(CTAnnounce.TRAIN_DISC_READER_ENTITY.get(), pos, state);
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
            volume = PercentSetting.create(this, "create_train_controlling_systems.train_disc_reader.volume",
                new CenteredSideValueBoxTransform());
            behaviours.add(volume);
        }
    }
}
