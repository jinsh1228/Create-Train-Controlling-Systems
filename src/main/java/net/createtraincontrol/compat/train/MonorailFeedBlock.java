package net.createtraincontrol.compat.train;

import net.createtraincontrol.registry.CTDevices;

import java.util.Map;

import com.george_vi.electroenergetics.devices.device.SimulatedDeviceType;
import com.george_vi.electroenergetics.foundation.device.ElectricalDeviceBlock;
import com.railwayteam.railways.content.custom_tracks.monorail.MonorailTrackBlock;
import com.railwayteam.railways.registry.CRTrackMaterials;
import com.simibubi.create.content.trains.track.TrackShape;
import net.createfrontier.registry.FSDevices;
import net.createtraincontrol.train.MonorailPower;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** A straight Steam 'n' Rails beam with duplicate, independently insulated CEE contacts. */
public final class MonorailFeedBlock extends MonorailTrackBlock implements ElectricalDeviceBlock<MonorailPower.Feeder> {
    private static final Map<Integer, Vec3> NORTH_SOUTH = Map.of(
        0, new Vec3(1.5 / 16, 1, 5 / 16d), 1, new Vec3(1.5 / 16, 1, 11 / 16d),
        2, new Vec3(1.5 / 16, 0, 5 / 16d), 3, new Vec3(1.5 / 16, 0, 11 / 16d));
    private static final Map<Integer, Vec3> EAST_WEST = Map.of(
        0, turn(NORTH_SOUTH.get(0)), 1, turn(NORTH_SOUTH.get(1)),
        2, turn(NORTH_SOUTH.get(2)), 3, turn(NORTH_SOUTH.get(3)));

    public MonorailFeedBlock(Properties properties) {
        super(properties, CRTrackMaterials.MONORAIL);
    }

    private static Vec3 turn(Vec3 node) {
        return new Vec3(1 - node.z, node.y, node.x);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return super.getStateForPlacement(context).setValue(SHAPE, context.getHorizontalDirection().getAxis() == Direction.Axis.X
            ? TrackShape.XO : TrackShape.ZO);
    }

    @Override
    public Map<Integer, Vec3> getNodePositions(Level level, BlockPos pos, BlockState state) {
        return switch (state.getValue(SHAPE)) {
            case XO -> EAST_WEST;
            case ZO -> NORTH_SOUTH;
            default -> Map.of();
        };
    }

    @Override
    public Vec3 getNodePosition(Level level, BlockPos pos, BlockState state, int node) {
        return getNodePositions(level, pos, state).get(node);
    }

    @Override
    public MutableComponent getNodeLabel(Level level, BlockPos pos, BlockState state, int node) {
        return Component.translatable("create_train_controlling_systems.monorail." + (node % 2 == 0 ? "supply" : "return"));
    }

    @Override
    public float getNodeSize(Level level, BlockPos pos, BlockState state, int node) {
        return .16f;
    }

    @Override
    public SimulatedDeviceType<MonorailPower.Feeder> getDevice() {
        return CTDevices.MONORAIL_FEED.get();
    }

    @Override
    public CompoundTag getDefaultDeviceData(Level level, BlockPos pos, BlockState state) {
        var tag = new CompoundTag();
        tag.putString("Shape", state.getValue(SHAPE).getSerializedName());
        return tag;
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        super.tick(state, level, pos, random);
        ensureNodesExist(level, pos, state);
    }

    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        removeWiresByPlayer(context.getPlayer(), context.getLevel(), context.getClickedPos());
        return super.onSneakWrenched(state, context);
    }
}
