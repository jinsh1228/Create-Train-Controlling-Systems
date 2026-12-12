package net.createtraincontrol.compat.train;

import java.util.HashMap;
import com.copycatsplus.copycats.foundation.copycat.ICopycatBlock;
import com.copycatsplus.copycats.foundation.copycat.ICopycatBlockEntity;
import com.copycatsplus.copycats.foundation.copycat.multistate.IMultiStateCopycatBlock;
import com.copycatsplus.copycats.foundation.copycat.multistate.IMultiStateCopycatBlockEntity;
import net.createtraincontrol.train.TrainMass;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public final class CopycatsMass {
    private CopycatsMass() { }

    public static boolean handles(BlockState state) {
        return state.getBlock() instanceof ICopycatBlock;
    }

    public static double kilograms(BlockGetter level, BlockPos pos, BlockState state, BlockEntity entity) {
        if (state.getBlock() instanceof IMultiStateCopycatBlock multi && entity instanceof IMultiStateCopycatBlockEntity be) {
            var densities = new HashMap<String, Double>();
            for (String property : multi.storageProperties()) {
                if (multi.partExists(state, property)) {
                    densities.put(property, TrainMass.density(level, pos, be.getMaterialItemStorage().getMaterialItem(property).material()));
                }
            }
            var scale = multi.vectorScale(state);
            double mass = 0;
            // Measure the visible shape once. Interaction mapping also handles overlapping cells such as boards and gears.
            for (var box : state.getShape(level, pos).toAabbs()) {
                int nx = Math.clamp((int)Math.ceil(box.getXsize() * 16), 1, 64);
                int ny = Math.clamp((int)Math.ceil(box.getYsize() * 16), 1, 64);
                int nz = Math.clamp((int)Math.ceil(box.getZsize() * 16), 1, 64);
                double cellVolume = box.getXsize() * box.getYsize() * box.getZsize() / nx / ny / nz;
                for (int x = 0; x < nx; x++) {
                    for (int y = 0; y < ny; y++) {
                        for (int z = 0; z < nz; z++) {
                            Vec3 point = new Vec3(box.minX + (x + .5) * box.getXsize() / nx,
                                box.minY + (y + .5) * box.getYsize() / ny, box.minZ + (z + .5) * box.getZsize() / nz);
                            var cell = BlockPos.containing(point.x * scale.getX(), point.y * scale.getY(), point.z * scale.getZ());
                            Direction face = nearestFace(point);
                            String property = multi.getPropertyFromInteraction(state, level, cell, pos, face, point);
                            if (!densities.containsKey(property)) {
                                double closest = Double.POSITIVE_INFINITY;
                                for (Direction candidate : Direction.values()) {
                                    String alternate = multi.getPropertyFromInteraction(state, level, cell, pos, candidate, point);
                                    double coordinate = candidate.getAxis().choose(point.x, point.y, point.z);
                                    double distance = candidate.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 - coordinate : coordinate;
                                    if (densities.containsKey(alternate) && distance < closest) {
                                        closest = distance;
                                        property = alternate;
                                    }
                                }
                            }
                            mass += densities.getOrDefault(property, 0d) * cellVolume;
                        }
                    }
                }
            }
            return mass;
        }
        if (entity instanceof ICopycatBlockEntity be) {
            return TrainMass.density(level, pos, be.getMaterial()) * TrainMass.volume(state.getShape(level, pos));
        }
        return TrainMass.rawKilograms(level, pos, state);
    }

    private static Direction nearestFace(Vec3 point) {
        Direction best = Direction.UP;
        double minimum = Double.POSITIVE_INFINITY;
        for (Direction face : Direction.values()) {
            double coordinate = face.getAxis().choose(point.x, point.y, point.z);
            double distance = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 - coordinate : coordinate;
            if (distance < minimum) {
                minimum = distance;
                best = face;
            }
        }
        return best;
    }
}
