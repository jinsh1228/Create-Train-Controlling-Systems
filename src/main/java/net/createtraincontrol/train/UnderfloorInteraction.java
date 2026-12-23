package net.createtraincontrol.train;

import java.util.Locale;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;

/** Read-only train measurements through Create's normal contraption interaction packet. */
public class UnderfloorInteraction extends MovingInteractionBehaviour {
    @Override
    public boolean handlePlayerInteraction(Player player, InteractionHand hand, BlockPos localPos, AbstractContraptionEntity entity) {
        if (!(entity instanceof CarriageContraptionEntity carriage) || carriage.getCarriage() == null) {
            return false;
        }
        if (!player.level().isClientSide()) {
            var view = TrainTraction.view(carriage.getCarriage().train);
            if (!view.enabled() || view.kilograms() <= 0) {
                player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.train.unavailable"), false);
                return true;
            }
            player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.train.assembly_mass", number(view.kilograms() / 1000)), false);
            player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.train.assembly_design",
                number(view.nominalSpeed() * 72), number(view.secondsTo95())), false);
            player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.train.running",
                number(view.maxSpeed() * 72), number(view.electricWatts() / 1000), number(view.voltage())), false);
            player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.train."
                + (view.managed() ? "driven" : "native")), false);
            player.displayClientMessage(Component.translatable("machine.create_train_controlling_systems.train.frozen"), false);
        }
        return true;
    }

    private static String number(double value) {
        return value < 0 ? "--" : String.format(Locale.ROOT, "%.1f", value);
    }
}
