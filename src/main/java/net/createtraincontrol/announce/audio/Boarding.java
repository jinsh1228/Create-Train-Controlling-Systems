package net.createtraincontrol.announce.audio;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.ContraptionCollider;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Whether a player is on a moving carriage. The server and the client use the same test, so they agree. */
public final class Boarding {
    /** How far above the carriage's blocks a player's feet may be and still count as aboard (a jump, a slab). */
    private static final double ABOARD_HEIGHT = 1.5;

    private Boarding() {
    }

    /**
     * Whether {@code player} is on {@code carriage}: riding it (seated), or standing on one of its blocks (the floor,
     * a seat, the roof). Tested in the carriage's own coordinates, where its blocks sit on the grid however it turned.
     */
    public static boolean aboard(AbstractContraptionEntity carriage, Player player) {
        if (player.level() != carriage.level() || player.isSpectator()) {
            return false;
        }
        if (player.getRootVehicle() == carriage) {
            return true;
        }
        Contraption contraption = carriage.getContraption();
        if (contraption == null) {
            return false;
        }
        Vec3 feet = ContraptionCollider.worldToLocalPos(player.position(), carriage);
        for (double below = 0.01; below <= ABOARD_HEIGHT + 0.01; below += 0.5) {
            var block = contraption.getBlocks().get(BlockPos.containing(feet.x, feet.y - below, feet.z));
            if (block != null && !block.state().isAir()) {
                return true;
            }
        }
        return false;
    }
}
