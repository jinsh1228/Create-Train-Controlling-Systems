package net.createtraincontrol.client.sound;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import com.george_vi.electroenergetics.content.railway_electrification.sound_effects.ElectricTrainSoundEntry;
import com.george_vi.electroenergetics.content.railway_electrification.sound_effects.ElectricTrainSounds;
import com.george_vi.electroenergetics.content.railway_electrification.sound_effects.sound_types.ElectricTrainSoundBehaviour;
import com.george_vi.electroenergetics.content.railway_electrification.sound_effects.sound_types.ElectricTrainSoundType;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.Train;
import net.createtraincontrol.registry.CTTrains;
import net.createtraincontrol.train.sound.DriveSoundState;
import net.createtraincontrol.train.sound.TrainSoundConfig;
import net.createtraincontrol.train.sound.TrainSoundPacket;
import net.createmod.catnip.data.Pair;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.LoggerFactory;

/** Opt-in audio fixture using native CEE sound entries and Create client trains, never normal gameplay. */
public final class SoundClientCheck {
    private static final List<Train> TRAINS = new ArrayList<>();
    private static final ElectricTrainSoundType FOREIGN = new ElectricTrainSoundType(() -> () -> new ElectricTrainSoundBehaviour() {
        @Override
        public void tick() { }
    }, ResourceLocation.fromNamespaceAndPath("crt_audio_test", "foreign"), it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap::new);
    private static int warmup;
    private static int elapsed;
    private static int maximumVoices;
    private static long initialReads;
    private static long initialBrakeFrames;
    private static long initialBridges;
    private static boolean done;
    private static boolean streamsContinuous;
    private static final double[] peakFrequency = new double[3];
    private static boolean speedFollowed = true;
    private record Live(UUID train, String name, double speed, boolean automatic, int mode, boolean arrived) { }
    private static volatile Live live;
    private static int liveType;
    private static int liveTicks;
    private static double livePeak;
    private static boolean liveRising, liveFalling;

    private SoundClientCheck() { }

    public static void restart() {
        cleanup();
        elapsed = 0;
        warmup = 160;
        maximumVoices = 0;
        initialReads = VvvfAudio.STREAM_READS.get();
        initialBrakeFrames = VvvfAudio.BRAKE_FRAMES.get();
        initialBridges = VvvfAudio.CEE_GAP_BRIDGES.get();
        done = false;
        streamsContinuous = false;
        java.util.Arrays.fill(peakFrequency, 0);
        speedFollowed = true;
    }

    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused() || done || ++warmup < 160) {
            return;
        }
        if (Boolean.getBoolean("createtraincontrol.liveSoundCheck")) {
            liveTick(mc);
            return;
        }
        if (TRAINS.isEmpty() && elapsed == 0) {
            streamsContinuous = checkStreamContinuation();
            initialReads = VvvfAudio.STREAM_READS.get();
            initialBrakeFrames = VvvfAudio.BRAKE_FRAMES.get();
            initialBridges = VvvfAudio.CEE_GAP_BRIDGES.get();
            for (int i = 0; i < 21; i++) {
                var car = new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, new CompoundTag()), null, 0);
                var train = new Train(UUID.randomUUID(), null, null, new ArrayList<>(List.of(car)), new ArrayList<>(), false, 0);
                car.getDimensional(mc.level).positionAnchor = mc.player.position().add(2 + i * .2, 0, 4);
                CreateClient.RAILWAYS.trains.put(train.id, train);
                TRAINS.add(train);
            }
            LoggerFactory.getLogger(SoundClientCheck.class).info("VVVF CLIENT CHECK START: pwmMotor={}, GTO/IGBT/SiC PWM, native CEE entries, duplicate anchors, foreign type, power interruption, voice cap, braking",
                TrainSoundConfig.PWM_MOTOR.get());
        }
        double time = elapsed / 20d;
        double speed = time < 4 ? time * 3 : time < 6 ? 12 : time < 10 ? 12 + (time - 6) * 3 : 24;
        boolean braking = time >= 18 && time < 20;
        if (braking) {
            speed = Math.max(0, 24 - (time - 18) * 12);
        }
        boolean power = !(time >= 10 && time < 12) && time < 20;
        boolean demand = !(time >= 4 && time < 6) && power;
        int active = time >= 14 && time < 18 ? 21 : 3;
        for (int i = 0; i < TRAINS.size(); i++) {
            var train = TRAINS.get(i);
            // Keep Create's client-only speed stale, as it can be during real train movement.
            train.speed = 0;
            boolean enabled = i < active && power;
            boolean transientCeeGap = i < 3 && elapsed >= 150 && elapsed < 155;
            var type = i == 20 ? FOREIGN : i % 3 == 0 ? CTTrains.GTO_SOUND.get() : i % 3 == 1 ? CTTrains.IGBT_SOUND.get() : CTTrains.SIC_SOUND.get();
            String profile = i % 3 == 0 ? "gto" : i % 3 == 1 ? "igbt" : "sic";
            if (elapsed % 2 == 0) {
                TrainSoundPacket.accept(new TrainSoundPacket(train.id, elapsed, !enabled ? DriveSoundState.SILENT : braking
                    ? new DriveSoundState(DriveSoundState.BRAKE, 32, 32) : DriveSoundState.of(power, demand, demand ? 1 : 0, 1), profile, time >= 20 ? 0 : speed));
            }
            for (int anchor : new int[] {-1, 1}) {
                var key = Pair.of(train.id, anchor);
                if (enabled && !transientCeeGap) {
                    ElectricTrainSounds.soundProperties.put(key, new ElectricTrainSoundEntry(0, 0, true, 7, type));
                } else {
                    ElectricTrainSounds.soundProperties.remove(key);
                }
            }
        }
        for (int i = 0; i < 3; i++) {
            double frequency = VvvfAudio.frequency(TRAINS.get(i).id);
            peakFrequency[i] = Math.max(peakFrequency[i], frequency);
            if (elapsed == 180) {
                speedFollowed &= frequency > 50;
            } else if (elapsed == 389) {
                speedFollowed &= frequency > 0 && frequency < peakFrequency[i] - 10;
            }
        }
        maximumVoices = Math.max(maximumVoices, VvvfAudio.voices());
        if (++elapsed % 40 == 0) {
            LoggerFactory.getLogger(SoundClientCheck.class).info("VVVF CLIENT CHECK {} ticks: voices {}, reads {}, frames {}", elapsed,
                VvvfAudio.voices(), VvvfAudio.STREAM_READS.get() - initialReads, VvvfAudio.STREAM_FRAMES.get());
        }
        if (elapsed >= 440) {
            boolean pass = maximumVoices <= TrainSoundConfig.VOICES.get() && maximumVoices > 0
                && VvvfAudio.voices() == 0 && VvvfAudio.STREAM_READS.get() - initialReads > 100
                && VvvfAudio.BRAKE_FRAMES.get() > initialBrakeFrames && streamsContinuous
                && VvvfAudio.CEE_GAP_BRIDGES.get() - initialBridges == (TrainSoundConfig.MOTOR_VOLUME.get() > 0 ? 0 : 15) && speedFollowed;
            LoggerFactory.getLogger(SoundClientCheck.class).info("VVVF CLIENT CHECK {}: peak voices {}, reads {}, brake frames {}, gap bridges {}, final voices {}",
                pass ? "PASS" : "FAILED", maximumVoices, VvvfAudio.STREAM_READS.get() - initialReads,
                VvvfAudio.BRAKE_FRAMES.get() - initialBrakeFrames,
                VvvfAudio.CEE_GAP_BRIDGES.get() - initialBridges, VvvfAudio.voices());
            LoggerFactory.getLogger(SoundClientCheck.class).info("VVVF AUTHORITATIVE SPEED {}: Create speed stayed zero; GTO/IGBT/SiC peak Hz {}",
                speedFollowed ? "PASS" : "FAILED", java.util.Arrays.toString(peakFrequency));
            cleanup();
            done = true;
            if (Boolean.getBoolean("createtraincontrol.soundCheckExit")) {
                mc.stop();
            }
        }
    }

    /** Real saved trains, schedules, station approach and network handlers; only in a disposable test world. */
    private static void liveTick(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null) {
            throw new IllegalStateException("Live sound check requires an integrated test server");
        }
        var current = live;
        if (current != null) {
            double frequency = VvvfAudio.frequency(current.train());
            livePeak = Math.max(livePeak, frequency);
            liveRising |= current.automatic() && current.speed() > 3 && frequency > 15;
            liveFalling |= current.automatic() && current.mode() == DriveSoundState.BRAKE
                && frequency > 1 && frequency < livePeak - 8;
            if (++liveTicks % 10 == 0) {
                var clientTrain = CreateClient.RAILWAYS.trains.get(current.train());
                LoggerFactory.getLogger(SoundClientCheck.class).info("VVVF LIVE {}: serverMps={}, soundMps={}, staleCreateSpeed={}, mode={}, synthHz={}",
                    current.name(), current.speed(), TrainSoundPacket.speedMps(current.train()), clientTrain == null ? -1 : clientTrain.speed,
                    current.mode(), frequency);
            }
            if (current.arrived()) {
                if (!liveRising || !liveFalling || VvvfAudio.STREAM_READS.get() == 0) {
                    throw new IllegalStateException("Live VVVF audio did not follow automatic acceleration and braking: " + current.name());
                }
                LoggerFactory.getLogger(SoundClientCheck.class).info("VVVF LIVE PASS {}: actual schedule departure, acceleration, braking and station stop; peakHz={}",
                    current.name(), livePeak);
                live = null;
                livePeak = 0;
                liveRising = liveFalling = false;
                liveTicks = 0;
                if (++liveType == 3) {
                    done = true;
                    LoggerFactory.getLogger(SoundClientCheck.class).info("VVVF LIVE ALL PASS: GTO / IGBT / SiC, actual automatic trains and PCM stream");
                    mc.stop();
                    return;
                }
            } else if (liveTicks > 2400) {
                throw new IllegalStateException("Timed out waiting for live VVVF train arrival: " + current.name());
            }
        }
        int selected = liveType;
        UUID playerId = mc.player.getUUID();
        server.execute(() -> {
            String name = new String[] {"GTO", "IGBT", "SiC"}[selected];
            var train = com.simibubi.create.Create.RAILWAYS.trains.values().stream()
                .filter(t -> t.name.getString().equals("CFS " + name + " test")).findFirst().orElseThrow();
            if (live == null) {
                train.runtime.paused = false;
            }
            var entity = train.carriages.getFirst().anyAvailableEntity();
            var player = server.getPlayerList().getPlayer(playerId);
            if (entity != null && player != null && liveTicks % 2 == 0) {
                player.teleportTo((net.minecraft.server.level.ServerLevel)entity.level(), entity.getX(), entity.getY() + 5, entity.getZ() + 5, 90, 20);
            }
            var state = net.createtraincontrol.train.TrainTraction.state(train);
            var station = train.getCurrentStation();
            live = new Live(train.id, name, Math.abs(train.speed) * 20, !train.runtime.paused,
                state == null ? 0 : state.soundCode & 3,
                station != null && station.name.equals("01 Central EAST") && Math.abs(train.speed) < 1e-5);
        });
    }

    private static boolean checkStreamContinuation() {
        for (String type : new String[] {"gto", "igbt", "sic"}) {
            var id = new UUID(31, 4);
            var voice = new VvvfAudio.Voice(id, type);
            var uninterrupted = new VvvfAudio.Voice(id, type);
            voice.control = uninterrupted.control = new net.createtraincontrol.train.sound.VvvfSynth.Control(12, .8, true);
            try (var first = voice.getStream(null, null, true).join();
                 var reopened = voice.getStream(null, null, true).join();
                 var reference = uninterrupted.getStream(null, null, true).join()) {
                byte[] actual = new byte[384 * 2];
                first.read(127 * 2).get(actual, 0, 127 * 2);
                first.close();
                if (first.read(2) != null) {
                    return false;
                }
                reopened.read(257 * 2).get(actual, 127 * 2, 257 * 2);
                byte[] expected = new byte[actual.length];
                reference.read(expected.length).get(expected);
                if (!java.util.Arrays.equals(actual, expected)) {
                    LoggerFactory.getLogger(SoundClientCheck.class).error("VVVF STREAM CONTINUITY FAILED: {}", type);
                    return false;
                }
            } catch (java.io.IOException | RuntimeException failure) {
                LoggerFactory.getLogger(SoundClientCheck.class).error("VVVF STREAM CONTINUITY FAILED: {}", type, failure);
                return false;
            }
        }
        LoggerFactory.getLogger(SoundClientCheck.class).info("VVVF STREAM CONTINUITY PASS: GTO/IGBT/SiC, close and reopen matches uninterrupted PCM");
        return true;
    }

    private static void cleanup() {
        for (var train : TRAINS) {
            CreateClient.RAILWAYS.trains.remove(train.id);
            for (int anchor : new int[] {-1, 1}) {
                ElectricTrainSounds.soundProperties.put(Pair.of(train.id, anchor), new ElectricTrainSoundEntry(0, 0, true, 1, FOREIGN));
            }
        }
        TRAINS.clear();
        VvvfAudio.clear();
    }
}
