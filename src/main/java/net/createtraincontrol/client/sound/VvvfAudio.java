package net.createtraincontrol.client.sound;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import javax.sound.sampled.AudioFormat;
import com.george_vi.electroenergetics.content.railway_electrification.sound_effects.ElectricTrainSounds;
import com.simibubi.create.CreateClient;
import net.createfrontier.CreateFrontier;
import net.createtraincontrol.registry.CTTrains;
import net.createtraincontrol.train.sound.DriveSoundState;
import net.createtraincontrol.train.sound.TrainSoundConfig;
import net.createtraincontrol.train.sound.TrainSoundPacket;
import net.createtraincontrol.train.sound.VvvfProfile;
import net.createtraincontrol.train.sound.VvvfSynth;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;

public final class VvvfAudio {
    private static final Map<UUID, Voice> VOICES = new HashMap<>();
    public static final AtomicLong STREAM_READS = new AtomicLong();
    public static final AtomicLong STREAM_FRAMES = new AtomicLong();
    public static final AtomicLong BRAKE_FRAMES = new AtomicLong();
    public static final AtomicLong CEE_GAP_BRIDGES = new AtomicLong();
    private static net.minecraft.client.multiplayer.ClientLevel session;
    private static boolean sessionEnabled;
    private record Candidate(UUID id, String type, Vec3 position, double speed, double distance, DriveSoundState state) { }

    private VvvfAudio() { }

    public static boolean enabled() {
        var level = Minecraft.getInstance().level;
        // Read each time, so turning the sound on or off in the config takes effect while the game runs.
        boolean on = level != null && TrainSoundConfig.ENABLED.get() && net.createtraincontrol.train.TrainTraction.enabled();
        if (session != level || on != sessionEnabled) {
            clear();
            session = level;
            sessionEnabled = on;
        }
        return sessionEnabled;
    }

    public static void tick(ClientTickEvent.Post event) {
        net.createtraincontrol.train.TrainTraction.pruneClient();
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !enabled() || TrainSoundConfig.VOLUME.get() == 0) {
            clear();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        TrainSoundPacket.prune();
        var candidates = new HashMap<UUID, Candidate>();
        double range = TrainSoundConfig.RANGE.get();
        for (var entry : ElectricTrainSounds.soundProperties.entrySet()) {
            var properties = entry.getValue();
            String type = properties.type() == CTTrains.SIC_SOUND.get() ? "sic"
                : properties.type() == CTTrains.IGBT_SOUND.get() ? "igbt" : properties.type() == CTTrains.GTO_SOUND.get() ? "gto" : null;
            if (type == null || properties.ticks() <= 0) {
                continue;
            }
            UUID id = entry.getKey().getFirst();
            var soundState = TrainSoundPacket.client(id);
            if (!properties.active() && soundState.mode() != DriveSoundState.BRAKE && !TrainSoundPacket.fresh(id)) {
                continue;
            }
            var train = CreateClient.RAILWAYS.trains.get(id);
            int index = Math.abs(entry.getKey().getSecond()) - 1;
            if (train == null || index < 0 || index >= train.carriages.size() || train.derailed) {
                continue;
            }
            var car = train.carriages.get(index).getDimensionalIfPresent(mc.level.dimension());
            if (car == null) {
                continue;
            }
            Vec3 position = entry.getKey().getSecond() > 0 ? car.leadingAnchor() : car.trailingAnchor();
            if (position == null) {
                continue;
            }
            double distance = position.distanceToSqr(mc.player.position());
            if (!Double.isFinite(distance) || distance > range * range || candidates.containsKey(id) && candidates.get(id).distance() <= distance) {
                continue;
            }
            candidates.put(id, new Candidate(id, TrainSoundPacket.profile(id, type), position, TrainSoundPacket.speedMps(id), distance, soundState));
        }
        // CEE may stop publishing a motor sound when coasting or losing power. The rotating
        // motor layer can continue from fresh CFS state, without keeping an inverter energized.
        if (TrainSoundConfig.MOTOR_VOLUME.get() > 0) {
            for (UUID id : TrainSoundPacket.trackedTrains()) {
                var train = CreateClient.RAILWAYS.trains.get(id);
                double speed = TrainSoundPacket.speedMps(id);
                if (train == null || train.derailed || speed < .002 || !TrainSoundPacket.fresh(id)) {
                    continue;
                }
                for (var carriage : train.carriages) {
                    var car = carriage.getDimensionalIfPresent(mc.level.dimension());
                    Vec3 position = car == null ? null : car.leadingAnchor();
                    if (position == null) {
                        continue;
                    }
                    double distance = position.distanceToSqr(mc.player.position());
                    if (!Double.isFinite(distance) || distance > range * range
                        || candidates.containsKey(id) && candidates.get(id).distance() <= distance) {
                        continue;
                    }
                    candidates.put(id, new Candidate(id, TrainSoundPacket.profile(id, "igbt"), position,
                        speed, distance, TrainSoundPacket.client(id)));
                }
            }
        }
        var nearest = new ArrayList<>(candidates.values());
        nearest.sort(Comparator.comparingDouble(Candidate::distance).thenComparing(Candidate::id));
        var selected = new java.util.HashSet<UUID>();
        for (int i = 0; i < Math.min(TrainSoundConfig.VOICES.get(), nearest.size()); i++) {
            var candidate = nearest.get(i);
            selected.add(candidate.id());
            Voice voice = VOICES.get(candidate.id());
            if (voice != null && !voice.type.equals(candidate.type())) {
                voice.finish();
                VOICES.remove(candidate.id());
                voice = null;
            }
            if (voice == null && VOICES.size() < TrainSoundConfig.VOICES.get()) {
                voice = new Voice(candidate.id(), candidate.type());
                voice.update(candidate);
                VOICES.put(candidate.id(), voice);
                mc.getSoundManager().play(voice);
            }
            if (voice != null) {
                voice.update(candidate);
            }
        }
        var iterator = VOICES.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var voice = entry.getValue();
            if (!selected.contains(entry.getKey())) {
                var train = CreateClient.RAILWAYS.trains.get(entry.getKey());
                var state = TrainSoundPacket.client(entry.getKey());
                // CEE expires an otherwise healthy sound entry after seven ticks without a new packet.
                // Bridge only a short loss while our independent server traction state is still fresh.
                boolean bridge = !candidates.containsKey(entry.getKey()) && train != null
                    && !train.derailed && voice.missingTicks < 20
                    && (state.mode() == DriveSoundState.TRACTION || state.mode() == DriveSoundState.BRAKE)
                    && state.supply() > 0 && mc.player.distanceToSqr(voice.getX(), voice.getY(), voice.getZ()) <= range * range;
                if (bridge) {
                    voice.missingTicks++;
                    voice.control = VvvfSynth.Control.from(TrainSoundPacket.speedMps(entry.getKey()), state);
                    CEE_GAP_BRIDGES.incrementAndGet();
                } else {
                    voice.control = VvvfSynth.SILENT;
                    voice.expiry--;
                }
            }
            if (voice.expiry <= 0 || voice.isStopped()) {
                voice.finish();
                iterator.remove();
            } else if (mc.getSoundManager().isActive(voice)) {
                voice.retryDelay = 40;
                voice.retryAt = ++voice.age + 20;
            } else if (++voice.age >= voice.retryAt) {
                mc.getSoundManager().play(voice);
                voice.retryAt = voice.age + voice.retryDelay;
                voice.retryDelay = Math.min(200, voice.retryDelay * 2);
            }
        }
    }

    public static int voices() {
        return VOICES.size();
    }

    static double frequency(UUID train) {
        var voice = VOICES.get(train);
        if (voice == null) {
            return 0;
        }
        if (voice.siemensV23 != null) {
            synchronized (voice.siemensV23) {
                return voice.siemensV23.frequency();
            }
        }
        if (voice.sharedAdvanced != null) {
            synchronized (voice.sharedAdvanced) {
                return voice.sharedAdvanced.frequency();
            }
        }
        if (voice.sharedSynth == null) {
            return 0;
        }
        synchronized (voice.sharedSynth) {
            return voice.sharedSynth.frequency();
        }
    }

    public static void clear() {
        VOICES.values().forEach(Voice::finish);
        VOICES.clear();
    }

    public static void disconnect() {
        clear();
        session = null;
        sessionEnabled = false;
    }

    /** Distance in blocks within which the motor sound is not faded beyond Minecraft's attenuation. */
    static final double FALLOFF_NEAR = 8;

    static final class Voice extends AbstractTickableSoundInstance {
        final String type;
        final VvvfProfile profile;
        final long seed;
        final VvvfSynth sharedSynth;
        final ConventionalPwmSynth sharedAdvanced;
        final SicV7Audio sicV7;
        final net.createtraincontrol.train.sound.ResistanceControlSynth resistance;
        final SiemensGtoV23Audio siemensV23;
        final net.createtraincontrol.train.sound.TractionMotorSynth motor;
        volatile double motorVolume;
        volatile VvvfSynth.Control control = VvvfSynth.SILENT;
        int expiry = 12;
        int missingTicks;
        int age;
        int retryAt = 20;
        int retryDelay = 40;

        Voice(UUID train, String type) {
            super(CTTrains.VVVF_AUDIO.get(), SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
            this.type = type;
            seed = train.getMostSignificantBits() ^ train.getLeastSignificantBits();
            profile = VvvfProfiles.get(type);
            boolean resistor = type.equals(net.createtraincontrol.train.sound.VvvfVariants.RESISTANCE);
            resistance = resistor ? new net.createtraincontrol.train.sound.ResistanceControlSynth(seed) : null;
            sicV7 = net.createtraincontrol.train.sound.VvvfVariants.generation(type).equals("sic")
                ? new SicV7Audio(seed) : null;
            siemensV23 = !resistor && type.equals(net.createtraincontrol.train.sound.VvvfVariants.SIEMENS_GTO_1000) && TrainSoundConfig.PWM_MOTOR.get()
                ? new SiemensGtoV23Audio() : null;
            motor = resistor || sicV7 != null || siemensV23 != null ? null : new net.createtraincontrol.train.sound.TractionMotorSynth();
            sharedAdvanced = !resistor && siemensV23 == null && !net.createtraincontrol.train.sound.VvvfVariants.generation(type).equals("sic") && TrainSoundConfig.PWM_MOTOR.get()
                ? new ConventionalPwmSynth(profile, seed, profile.pwmLevels() == 3) : null;
            sharedSynth = resistor || sharedAdvanced != null || siemensV23 != null ? null : new VvvfSynth(profile, seed);
            looping = true;
            volume = TrainSoundConfig.VOLUME.get().floatValue();
            pitch = 1;
        }

        void update(Candidate candidate) {
            motorVolume = TrainSoundConfig.MOTOR_VOLUME.get() * ExteriorRunningSound.driveGain(candidate.id());
            x = candidate.position().x;
            y = candidate.position().y;
            z = candidate.position().z;
            // Fades with distance as the running noise does (CarriageRailSoundMixin): full within 8 blocks, then as 1/sqrt(d),
            // on top of Minecraft's own linear attenuation.
            float falloff = (float) Math.sqrt(Math.min(1, FALLOFF_NEAR / Math.max(1e-3, Math.sqrt(candidate.distance()))));
            volume = TrainSoundConfig.VOLUME.get().floatValue() * falloff;
            var state = candidate.state();
            control = VvvfSynth.Control.from(candidate.speed(), state);
            expiry = 12;
            missingTicks = 0;
        }

        void finish() {
            control = VvvfSynth.SILENT;
            stop();
            Minecraft.getInstance().getSoundManager().stop(this);
        }

        @Override
        public void tick() { }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public WeighedSoundEvents resolve(SoundManager manager) {
            sound = new Sound(getLocation(), ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE,
                true, false, TrainSoundConfig.RANGE.get());
            var event = new WeighedSoundEvents(getLocation(), "subtitle.create_train_controlling_systems.vvvf");
            event.addSound(sound);
            return event;
        }

        @Override
        public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound sound, boolean looping) {
            return CompletableFuture.completedFuture(new Stream(this));
        }
    }

    /** Minecraft uploads each returned buffer before asking for the next one. */
    private static final class Stream implements AudioStream {
        private static final int FRAMES = 2048;
        private static final AudioFormat FORMAT = new AudioFormat(VvvfSynth.SAMPLE_RATE, 16, 1, true, false);
        private final ByteBuffer pcm = ByteBuffer.allocateDirect(FRAMES * 2).order(ByteOrder.LITTLE_ENDIAN);
        private final Voice voice;
        private final VvvfSynth synth;
        private final ConventionalPwmSynth advanced;
        private final SicV7Audio sicV7;
        private boolean closed;

        Stream(Voice voice) {
            this.voice = voice;
            advanced = voice.sharedAdvanced;
            synth = voice.sharedSynth;
            sicV7 = voice.sicV7;
        }

        @Override
        public AudioFormat getFormat() {
            return FORMAT;
        }

        @Override
        public synchronized ByteBuffer read(int requestedBytes) {
            if (closed) {
                return null;
            }
            int frames = Math.min(FRAMES, Math.max(0, requestedBytes / 2));
            pcm.clear();
            var control = voice.control;
            if (voice.resistance != null) {
                synchronized (voice.resistance) {
                    voice.resistance.render(pcm, frames, control, voice.motorVolume / .35);
                }
                pcm.flip();
                STREAM_READS.incrementAndGet();
                STREAM_FRAMES.addAndGet(frames);
                return pcm;
            }
            if (voice.siemensV23 != null) {
                synchronized (voice.siemensV23) {
                    voice.siemensV23.render(pcm, frames, control, voice.motorVolume / .35);
                }
            } else if (advanced != null) {
                synchronized (advanced) {
                    advanced.render(pcm, frames, control);
                }
            } else {
                synchronized (synth) {
                    synth.render(pcm, frames, control);
                }
            }
            if (sicV7 != null) {
                synchronized (sicV7) {
                    sicV7.mix(pcm, frames, control, voice.motorVolume / .35);
                }
            } else if (voice.motor != null) {
                synchronized (voice.motor) {
                    voice.motor.mix(pcm, frames, control, voice.motorVolume);
                }
            }
            if (control.braking() && control.powered()) {
                BRAKE_FRAMES.addAndGet(frames);
            }
            pcm.flip();
            STREAM_READS.incrementAndGet();
            STREAM_FRAMES.addAndGet(frames);
            return pcm;
        }

        @Override
        public synchronized void close() {
            closed = true;
        }
    }
}
