package net.createtraincontrol.block.entity;

import net.createtraincontrol.registry.CTBlocks;

import java.util.List;
import com.simibubi.create.api.contraption.transformable.TransformableBlockEntity;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBoard;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsFormatter;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import net.createtraincontrol.block.SpeedLimitSignBlock;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.registry.CTTrains;
import net.createtraincontrol.train.SpeedLimitPoint;
import net.createmod.catnip.math.VecHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Holds the limit set on the sign and keeps the point on the track in step with it. */
public class SpeedLimitSignBlockEntity extends SmartBlockEntity implements IHaveGoggleInformation, TransformableBlockEntity {
    /** The setting counts in steps of this many km/h; step 0 lifts the limit. */
    public static final int STEP = 5;
    public static final int STEPS = 80;
    private static final String TEXT = "machine.create_train_controlling_systems.speed_limit.";
    public TrackTargetingBehaviour<SpeedLimitPoint> edgePoint;
    private ScrollValueBehaviour setting;

    public SpeedLimitSignBlockEntity(BlockPos pos, BlockState state) {
        super(CTBlocks.SPEED_LIMIT_SIGN_ENTITY.get(), pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        edgePoint = new TrackTargetingBehaviour<>(this, CTTrains.SPEED_LIMIT);
        behaviours.add(edgePoint);
        var slot = new ValueBoxTransform.Sided() {
            @Override
            protected Vec3 getSouthLocation() {
                return VecHelper.voxelSpace(8, 10, 10.5);
            }

            @Override
            protected boolean isSideActive(BlockState state, Direction face) {
                return face == state.getValue(SpeedLimitSignBlock.FACING);
            }
        };
        setting = new ScrollValueBehaviour(Component.translatable(TEXT + "setting"), this, slot) {
            @Override
            public ValueSettingsBoard createBoard(Player player, BlockHitResult hit) {
                return new ValueSettingsBoard(label, STEPS, 10, List.of(Component.translatable(TEXT + "unit")),
                    new ValueSettingsFormatter(value -> text(value.value() * STEP)));
            }
        };
        setting.between(0, STEPS).withFormatter(step -> text(step * STEP).getString()).withCallback(step -> apply());
        setting.value = 45 / STEP;
        behaviours.add(setting);
    }

    /** km/h; 0 lifts the limit. */
    public int limit() {
        return setting.getValue() * STEP;
    }

    public void limit(int kilometresPerHour) {
        setting.setValue(kilometresPerHour / STEP);
    }

    public static MutableComponent text(int limit) {
        return limit <= 0 ? Component.translatable(TEXT + "lifted") : Component.literal(Integer.toString(limit));
    }

    private void apply() {
        if (level == null || level.isClientSide) {
            return;
        }
        var state = getBlockState();
        if (state.getValue(SpeedLimitSignBlock.END) != limit() <= 0) {
            level.setBlock(worldPosition, state.setValue(SpeedLimitSignBlock.END, limit() <= 0), 3);
        }
        var point = edgePoint.getEdgePoint();
        if (point != null) {
            point.limit(limit());
            com.simibubi.create.Create.RAILWAYS.markTracksDirty();
        }
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        tooltip.add(Component.translatable("block.create_train_controlling_systems.speed_limit_sign"));
        tooltip.add(limit() <= 0 ? Component.translatable(TEXT + "lifts") : Component.translatable(TEXT + "limits", limit()));
        tooltip.add(Component.translatable(TEXT + (edgePoint.getEdgePoint() == null ? "no_track" : "direction")));
        return true;
    }

    @Override
    protected AABB createRenderBoundingBox() {
        return new AABB(Vec3.atLowerCornerOf(worldPosition), Vec3.atLowerCornerOf(edgePoint.getGlobalPosition())).inflate(2);
    }

    @Override
    public void transform(BlockEntity be, StructureTransform transform) {
        edgePoint.transform(be, transform);
    }
}
