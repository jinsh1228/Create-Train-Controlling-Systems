package net.createtraincontrol.lcd.train;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

public final class DisplayMount {
    private DisplayMount() {}

    public static String side(Direction assemblyDirection, BlockPos position) {
        return side(assemblyDirection, Vec3.atLowerCornerOf(position));
    }

    public static String side(Direction assemblyDirection, Vec3 position) {
        if (assemblyDirection == null || !assemblyDirection.getAxis().isHorizontal()) return null;
        // Create assembles from the leading bogey toward the rear of the train.
        Direction left = assemblyDirection.getOpposite().getCounterClockWise();
        double offset = position.x * left.getStepX() + position.z * left.getStepZ();
        return Math.abs(offset) < 1e-4 ? "center" : offset > 0 ? "left" : "right";
    }

    public static JsonObject data(String side, double signedSpeedMps) {
        String travelSide = side;
        if (Math.abs(signedSpeedMps) <= 0.02) {
            travelSide = null;
        } else if (signedSpeedMps < 0 && side != null) {
            travelSide = side.equals("left") ? "right" : side.equals("right") ? "left" : side;
        }
        JsonObject result = new JsonObject();
        result.addProperty("side", side);
        result.addProperty("travelSide", travelSide);
        return result;
    }
}
