package net.createtraincontrol.ponder;

import com.simibubi.create.content.trains.station.StationBlock;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.element.ElementLink;
import net.createmod.ponder.api.element.WorldSectionElement;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.api.scene.Selection;
import net.createtraincontrol.announce.Speakers;
import net.createtraincontrol.announce.TrainSignalReceiverBlock;
import net.createtraincontrol.registry.CTAnnounce;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.phys.Vec3;

/** Ponder scenes of the train detector, the signal receiver and the station and train broadcasts. */
final class AnnouncePonderScenes {
    private AnnouncePonderScenes() { }

    private static void say(CreateSceneBuilder scene, int ticks, Vec3 at, PonderPalette color, String text) {
        scene.overlay().showText(ticks).attachKeyFrame().colored(color).pointAt(at).placeNearTarget().text(text);
        scene.idle(ticks + 10);
    }

    private static void say(CreateSceneBuilder scene, int ticks, Vec3 at, String text) {
        say(scene, ticks, at, PonderPalette.WHITE, text);
    }

    private static void notes(CreateSceneBuilder scene, Vec3 at, int cycles) {
        scene.effects().emitParticles(at, scene.effects().simpleParticleEmitter(ParticleTypes.NOTE, Vec3.ZERO), 1, cycles);
    }

    static void detector(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("train_detector", "Signalling Trains Anywhere");
        scene.configureBasePlate(0, 0, 12);
        scene.scaleSceneView(.8f);
        scene.showBasePlate();
        scene.idle(5);
        for (int x = 0; x <= 10; x++) {
            scene.world().showSection(util.select().position(x, 1, 7), Direction.DOWN);
            scene.idle(1);
        }

        BlockPos detector = util.grid().at(5, 1, 4);
        BlockPos receiver = util.grid().at(1, 1, 1);
        BlockPos lamp = util.grid().at(2, 1, 1);
        scene.world().setBlock(detector, CTAnnounce.TRAIN_DETECTOR.get().defaultBlockState(), false);
        scene.world().showSection(util.select().position(detector), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showControls(util.vector().topOf(util.grid().at(5, 1, 7)), Pointing.DOWN, 40).rightClick()
                .withItem(new ItemStack(CTAnnounce.TRAIN_DETECTOR_ITEM.get()));
        say(scene, 80, util.vector().centerOf(detector), "Place a Train Detector like a Train Observer: right-click the track first, then place it nearby.");

        scene.world().setBlock(receiver, CTAnnounce.TRAIN_SIGNAL_RECEIVER.get().defaultBlockState(), false);
        scene.world().setBlock(lamp, Blocks.REDSTONE_LAMP.defaultBlockState(), false);
        scene.world().showSection(util.select().fromTo(receiver, lamp), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showControls(util.vector().topOf(receiver), Pointing.DOWN, 40).rightClick();
        say(scene, 90, util.vector().centerOf(receiver), "Give the detector and a Train Signal Receiver the same channel (empty hand). Receivers can be anywhere.");

        Selection train = util.select().fromTo(3, 2, 6, 7, 3, 8);
        ElementLink<WorldSectionElement> trainElement = scene.world().showIndependentSection(train, Direction.DOWN);
        scene.world().moveSection(trainElement, util.vector().of(-6, 0, 0), 0);
        scene.idle(10);
        scene.world().moveSection(trainElement, util.vector().of(12, 0, 0), 80);
        scene.world().animateBogey(util.grid().at(5, 2, 7), -12f, 80);
        scene.idle(30);
        scene.world().setBlock(receiver, CTAnnounce.TRAIN_SIGNAL_RECEIVER.get().defaultBlockState()
                .setValue(TrainSignalReceiverBlock.POWERED, true), false);
        scene.world().setBlock(lamp, Blocks.REDSTONE_LAMP.defaultBlockState().setValue(RedstoneLampBlock.LIT, true), false);
        scene.effects().indicateRedstone(receiver);
        say(scene, 90, util.vector().centerOf(receiver), PonderPalette.GREEN,
                "While a train is over the detector, every receiver on its channel gives a redstone signal of 15. Distance and unloaded chunks don't matter.");
        scene.world().setBlock(receiver, CTAnnounce.TRAIN_SIGNAL_RECEIVER.get().defaultBlockState(), false);
        scene.world().setBlock(lamp, Blocks.REDSTONE_LAMP.defaultBlockState(), false);
        scene.idle(30);
    }

    static void broadcast(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("train_broadcast", "Melodies and Announcements");
        scene.configureBasePlate(1, 0, 9);
        scene.scaleSceneView(.75f);
        scene.setSceneOffsetY(-1);
        scene.showBasePlate();
        for (int i = 10; i >= 0; i--) {
            scene.world().showSection(util.select().position(i, 1, 4), Direction.DOWN);
            scene.idle(1);
        }

        BlockPos stationPos = util.grid().at(4, 1, 1);
        BlockPos speakerPos = util.grid().at(5, 3, 4);
        BlockPos platformPos = util.grid().at(7, 1, 2);
        Selection train = util.select().fromTo(5, 2, 3, 1, 3, 5);
        scene.world().setBlock(speakerPos, CTAnnounce.TRAIN_SPEAKER.get().defaultBlockState().setValue(Speakers.FACING, Direction.WEST), false);
        scene.world().setBlock(platformPos, CTAnnounce.PLATFORM_SPEAKER.get().defaultBlockState().setValue(Speakers.FACING, Direction.WEST), false);
        scene.world().showSection(util.select().position(stationPos), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().position(platformPos), Direction.DOWN);
        ElementLink<WorldSectionElement> trainElement = scene.world().showIndependentSection(train, Direction.DOWN);
        scene.idle(15);

        scene.overlay().showControls(util.vector().topOf(platformPos), Pointing.DOWN, 50).rightClick();
        say(scene, 100, util.vector().centerOf(platformPos),
                "Set the platform name on each Platform Speaker with an empty hand, for example \"1番線\". The speaker belongs to the nearest station block.");
        scene.overlay().showControls(util.vector().topOf(platformPos), Pointing.DOWN, 50).rightClick()
                .withItem(new ItemStack(CTAnnounce.BROADCAST_CONSOLE.get()));
        say(scene, 130, util.vector().centerOf(platformPos),
                "In the Broadcast Console, a broadcast is a list of parts played one after another without a gap: a chime, a sentence, a melody. Each part is a sound file, a word, a text read by text to speech, or a pause. Leave out any part you do not need.");
        say(scene, 120, util.vector().centerOf(platformPos),
                "A word says the platform, category or destination of the train. Record each as a file in the dictionary, or leave it to text to speech. A text can use {platform}, {category}, {destination}, {line} and {station}.");
        say(scene, 100, util.vector().centerOf(speakerPos),
                "Approach, arrival and departure broadcasts play from the platform speakers of the station; in-train announcements play from the Train Speakers of the carriage.");

        scene.world().cycleBlockProperty(stationPos, StationBlock.ASSEMBLING);
        scene.effects().indicateSuccess(stationPos);
        scene.world().animateTrainStation(stationPos, true);
        scene.idle(15);
        notes(scene, util.vector().topOf(platformPos), 40);
        say(scene, 100, util.vector().centerOf(platformPos), PonderPalette.GREEN,
                "The departure broadcast keeps the doors open until it has finished, then the doors close and the train leaves.");
        scene.world().moveSection(trainElement, util.vector().of(3, 0, 0), 40);
        scene.world().animateBogey(util.grid().at(3, 2, 4), -3f, 40);
        scene.idle(20);
    }
}
