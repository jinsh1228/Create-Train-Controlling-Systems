package net.createtraincontrol.dev;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackShape;
import net.createmod.catnip.data.Couple;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = "create_train_controlling_systems")
public final class CantDocScene {
    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        if (System.getProperty("createfrontier.docShots") != null) {
            event.getDispatcher().register(Commands.literal("ctcs_cant_scene")
                .requires(source -> source.hasPermission(2))
                .executes(context -> place(context.getSource().getLevel())));
        }
    }

    private static int place(ServerLevel level) {
        TrackBlock track = (TrackBlock) AllBlocks.TRACK.get();
        BlockPos a = new BlockPos(0, -59, 0);
        BlockPos b = new BlockPos(13, -59, 13);
        Vec3 x = new Vec3(1, 0, 0);
        Vec3 z = new Vec3(0, 0, -1);
        Vec3 up = new Vec3(0, 1, 0);
        level.setBlock(a, track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.XO).setValue(TrackBlock.HAS_BE, true), 3);
        level.setBlock(b, track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.ZO).setValue(TrackBlock.HAS_BE, true), 3);
        var curve = new BezierConnection(Couple.create(a, b),
            Couple.create(track.getCurveStart(level, a, level.getBlockState(a), x),
                track.getCurveStart(level, b, level.getBlockState(b), z)),
            Couple.create(x, z), Couple.create(up, up), true, false, TrackMaterial.ANDESITE);
        ((TrackBlockEntity) level.getBlockEntity(a)).addConnection(curve);
        ((TrackBlockEntity) level.getBlockEntity(b)).addConnection(curve.secondary());
        return 1;
    }
}
