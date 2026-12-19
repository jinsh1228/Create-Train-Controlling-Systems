package net.createtraincontrol.announce;

import java.util.List;
import java.util.UUID;

import net.createtraincontrol.registry.CTAnnounce;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.observer.TrackObserver;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;
import com.simibubi.create.foundation.block.IBE;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Train detector: placed onto a track like Create's Train Observer (right-click the track first). The broadcasts treat
 * it as a point between stations (see {@link TrainSignals}). Like a Create signal it faces the way the player looked
 * when picking the track, and then only counts for trains heading that way; empty hand toggles one-way / two-way.
 */
public class TrainDetectorBlock extends Block implements IBE<TrainDetectorBlock.Entity>, IWrenchable {
    public TrainDetectorBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof Entity detector) {
            detector.setOneWay(!detector.oneWay);
            player.displayClientMessage(Component.translatable(detector.oneWay
                ? "create_train_controlling_systems.train_detector.one_way" : "create_train_controlling_systems.train_detector.two_way"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel server
                && level.getBlockEntity(pos) instanceof Entity detector && detector.registered != null) {
            TrainSignals.get(server.getServer()).remove(detector.registered);
        }
        IBE.onRemove(state, level, pos, newState);
    }

    @Override
    public Class<Entity> getBlockEntityClass() {
        return Entity.class;
    }

    @Override
    public BlockEntityType<? extends Entity> getBlockEntityType() {
        return CTAnnounce.TRAIN_DETECTOR_ENTITY.get();
    }

    public static class Entity extends SmartBlockEntity {
        public TrackTargetingBehaviour<TrackObserver> edgePoint;
        /** Counts only for trains heading the way it faces (new detectors); detectors from before 0.1.106 count both ways. */
        private boolean oneWay = true;
        /** The observer that is in {@link TrainSignals}; re-registered if Create replaces it. */
        @Nullable
        private UUID registered;

        public Entity(BlockPos pos, BlockState state) {
            super(CTAnnounce.TRAIN_DETECTOR_ENTITY.get(), pos, state);
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
            behaviours.add(edgePoint = new TrackTargetingBehaviour<>(this, EdgePointType.OBSERVER));
        }

        public boolean oneWay() {
            return oneWay;
        }

        public void setOneWay(boolean oneWay) {
            this.oneWay = oneWay;
            setChanged();
            sendData();
            register();
        }

        @Override
        public void tick() {
            super.tick();
            TrackObserver observer = edgePoint.getEdgePoint();
            if (observer != null && !observer.getId().equals(registered)) {
                register();
            }
        }

        private void register() {
            TrackObserver observer = edgePoint.getEdgePoint();
            if (level instanceof ServerLevel server && observer != null) {
                TrainSignals.get(server.getServer()).set(observer.getId(), oneWay);
                registered = observer.getId();
            }
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            tag.putBoolean("OneWay", oneWay);
            super.write(tag, registries, clientPacket);
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            // placed from the item: no key, so one-way; saved before 0.1.106 (with a channel): two-way, as it always was
            oneWay = tag.contains("OneWay") ? tag.getBoolean("OneWay") : !tag.contains("Channel");
            super.read(tag, registries, clientPacket);
        }

        @Override
        protected AABB createRenderBoundingBox() {
            return new AABB(Vec3.atLowerCornerOf(worldPosition), Vec3.atLowerCornerOf(edgePoint.getGlobalPosition())).inflate(2);
        }
    }
}
