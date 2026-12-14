package net.createtraincontrol.client.sound;

import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.train.TrainTraction;
import net.createtraincontrol.train.sound.DriveSoundState;
import net.createtraincontrol.train.sound.TrainSoundConfig;
import net.createtraincontrol.train.sound.TrainSoundPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Running sound heard from beside the track, after Create: Real Train's E235 spatial audio (0.4.4): every bogie of a
 * traction train is a source of low, city and high-speed rolling layers that cross-fade with speed, motor cars add
 * their gear noise while coasting, each bogie and the nose give a short thump as they pass the listener, and the
 * leading car brings wind above about 55 km/h. Brake application, the rub of shoes at walking pace, the stop, the
 * compressor and the idling underfloor equipment follow the train state CTCS sends. Near the train these layers take
 * over from CTCS's shared rolling loops ({@link #stockGain}); aboard they are silent.
 */
public final class ExteriorRunningSound {
    /** Trains another mod voices itself (Create: Real Train's E235); they keep CTCS's ordinary sounds. */
    public static volatile Predicate<Train> ownedElsewhere = train -> false;
    private static final int MAX_VOICES = 28;
    private static final ExteriorRunningSound INSTANCE = new ExteriorRunningSound();

    private record Id(UUID train, int index, String clip) { }
    private record Source(Id id, Vec3 pos, double volume, double pitch) { }

    private final Map<Id, Moving> live = new HashMap<>();
    private final List<Source> candidates = new ArrayList<>();
    private final Map<UUID, Double> speeds = new HashMap<>();
    private final Map<UUID, Equipment> equipment = new HashMap<>();
    private final Map<Id, Double> crossings = new HashMap<>();
    /** Carriages CEE has reported a traction motor for; kept while the train exists, as CEE goes quiet when coasting. */
    private final Map<UUID, Set<Integer>> motors = new HashMap<>();
    private static final Map<UUID, Float> STOCK = new HashMap<>();
    private static final Map<UUID, Double> DRIVE = new HashMap<>();
    private Object level;
    private Vec3 ear;
    private Vec3 velocity = Vec3.ZERO;
    private long tick;

    private ExteriorRunningSound() { }

    /** Share of CTCS's shared rolling loops kept for this train: 0 beside it, where the bogie layers sound instead. */
    public static float stockGain(UUID train) {
        return STOCK.getOrDefault(train, 1f);
    }

    /** Share of the motor rotation layer kept: coasting past the listener, the recorded gear noise replaces it. */
    public static double driveGain(UUID train) {
        return DRIVE.getOrDefault(train, 1.0);
    }

    /** Whether the exterior layers voice this train, so CTCS's brake squeal loop gives way to the shoe rub. */
    public static boolean handles(UUID train) {
        return STOCK.containsKey(train);
    }

    public static void tick(ClientTickEvent.Post event) {
        INSTANCE.update();
    }

    static double ramp(double x, double a, double b) {
        double t = Math.clamp((x - a) / (b - a), 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** Positive radial speed means receding; the listener's own motion counts separately. */
    static double doppler(double sourceRadial, double earRadial) {
        double a = Math.clamp(sourceRadial, -68, 68), b = Math.clamp(earRadial, -68, 68);
        return Math.clamp((343 + b) / (343 + a), .77, 1.28);
    }

    /** A line of wheels heard from the side: about -5 dB per doubled distance, gone by 55 blocks. */
    static double attenuation(double distance) {
        return Math.pow(1 + distance * distance / 48, -.52) * ramp(distance, 55, 38);
    }

    /** Level of the city or high-speed layer (rolling or motor) at the given speed; they hand over between 74 and 99 km/h. */
    static double mix(double kmh, boolean motor, boolean high) {
        double blend = ramp(kmh, 74, 99);
        double v = ramp(kmh, 29, 57);
        return (high ? blend : 1 - blend) * v * (motor ? .36 + .31 * blend : .19 + .17 * blend);
    }

    private static SoundEvent clip(String name) {
        return SoundEvent.createVariableRangeEvent(CreateTrainControl.location("running." + name));
    }

    private static final class Moving extends AbstractTickableSoundInstance {
        long seen;
        long started;

        Moving(String clip) {
            super(clip(clip), SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
            relative = false;
            looping = true;
            attenuation = SoundInstance.Attenuation.LINEAR;
            volume = .001f;
        }

        void place(Vec3 pos, double gain, double rate, boolean initial) {
            x = pos.x;
            y = pos.y;
            z = pos.z;
            volume += (float) ((gain - volume) * (initial ? .60 : .54));
            pitch += (float) ((rate - pitch) * (initial ? 1 : .72));
        }

        boolean fadeOut() {
            volume *= .57f;
            return volume < .004f;
        }

        void close() {
            stop();
            Minecraft.getInstance().getSoundManager().stop(this);
        }

        @Override
        public void tick() { }

        @Override
        public boolean canStartSilent() {
            return true;
        }
    }

    private void clear() {
        for (var voice : live.values()) voice.close();
        live.clear();
        candidates.clear();
        speeds.clear();
        equipment.clear();
        crossings.clear();
        motors.clear();
        DRIVE.clear();
        STOCK.clear();
        ear = null;
        velocity = Vec3.ZERO;
    }

    private void add(UUID id, int index, String clip, Vec3 pos, double gain, double pitch) {
        if (gain > .004 && Double.isFinite(pitch)) {
            candidates.add(new Source(new Id(id, index, clip), pos, gain, Math.clamp(pitch, .50, 1.99)));
        }
    }

    private double effect(Vec3 pos, Vec3 travel) {
        Vec3 axis = pos.subtract(ear).normalize();
        return doppler(axis.dot(travel), axis.dot(velocity));
    }

    private void bogie(UUID id, int n, Vec3 pos, Vec3 travel, boolean motor, double outside) {
        double d = pos.distanceTo(ear);
        if (!(d < 55)) return;
        double kmh = travel.length() * 3.6;
        double g = attenuation(d) * outside;
        double rate = effect(pos, travel);
        // A tiny, stable tuning offset per axle keeps the copies of one loop from comb filtering.
        double scale = 1 + (.0017 * ((n * 7 + 3) % 5 - 2));
        double low = ramp(kmh, 1, 12) * ramp(kmh, 57, 29);
        add(id, n, "rolling_low", pos, .21 * g * low, rate * scale * (.68 + .013 * kmh));
        if (kmh > 21) crossing(id, n, "bogie", pos, travel, .2, .25 * outside, Math.clamp(kmh / 61, .75, 1.25));
        for (boolean high : new boolean[] {false, true}) {
            double mix = mix(kmh, false, high);
            if (mix == 0) continue;
            String suffix = high ? "fast" : "city";
            double ratio = kmh / (high ? 118.5 : 62);
            add(id, n, "rolling_" + suffix, pos, g * mix, rate * scale * (.86 + .14 * ratio));
            if (motor) add(id, n, "motor_" + suffix, pos, g * mix(kmh, true, high), rate * scale * ratio);
        }
    }

    private static void once(String clip, Vec3 p, double gain, double pitch) {
        Minecraft.getInstance().level.playLocalSound(p.x, p.y, p.z, clip(clip), SoundSource.NEUTRAL, (float) gain, (float) pitch, false);
    }

    /** One transient at closest approach, even across skipped frames; it plays where the listener is passed. */
    private void crossing(UUID train, int index, String clip, Vec3 pos, Vec3 travel, double lead, double gain, double pitch) {
        Vec3 axis = travel.normalize();
        double ahead = ear.subtract(pos).dot(axis);
        double remaining = ahead - travel.length() * lead;
        Double previous = crossings.put(new Id(train, index, clip), remaining);
        if (previous == null || previous <= 0 || remaining > 0 || remaining < -5) return;
        Vec3 target = pos.add(axis.scale(ahead));
        double distance = target.distanceTo(ear);
        if (distance < 30) once(clip, target, gain * attenuation(distance), pitch);
    }

    private final class Equipment {
        private boolean initialized;
        private boolean compressor;
        private boolean braking;
        private boolean rolling;
        private long runningSince;
        private long lastBrake = -100;

        void update(UUID id, Vec3 p, Vec3 pump, double speed, double distance) {
            var view = TrainTraction.monitorView(id);
            if (distance > 40 || view == null || !view.enabled()) {
                initialized = rolling = false;
                return;
            }
            boolean air = view.brakeCylinderKpa() > CarriageNoise.BRAKE_CYLINDER_KPA;
            boolean running = view.compressorRunning();
            if (initialized) {
                if (air && !braking && tick - lastBrake > 12) {
                    once("brake_apply", p, .43, 1);
                    lastBrake = tick;
                }
                if (rolling && speed < .08) {
                    once("stop", p, .28, 1);
                    rolling = false;
                }
                if (running != compressor) {
                    once(running ? "compressor_start" : "compressor_end", pump, .28, 1);
                    runningSince = tick;
                }
            } else {
                runningSince = tick - 15;
            }
            initialized = true;
            compressor = running;
            braking = air;
            if (speed > .65) rolling = true;
            if (compressor && tick - runningSince >= 15) add(id, -2, "compressor_loop", pump, .28, 1);
            if (view.gridAvailable()) add(id, -3, "aux_idle", p, .075 * ramp(speed, 5, .25), 1);
            if (air) add(id, -4, "brake_rub", p, .12 * ramp(speed, .08, .8) * ramp(speed, 6, 3), .91 + .05 * speed);
        }
    }

    private void apply(Minecraft mc) {
        var sounds = mc.getSoundManager();
        candidates.sort(Comparator.comparingDouble(source -> -source.volume()));
        for (int i = 0; i < Math.min(candidates.size(), MAX_VOICES); i++) {
            Source source = candidates.get(i);
            Moving voice = live.get(source.id());
            if (voice != null && (voice.isStopped() || (tick - voice.started > 24 && !sounds.isActive(voice)))) {
                voice.close();
                live.remove(source.id());
                voice = null;
            }
            boolean fresh = voice == null;
            if (fresh) {
                voice = new Moving(source.id().clip());
                live.put(source.id(), voice);
                voice.started = tick;
            }
            voice.seen = tick;
            voice.place(source.pos(), source.volume(), source.pitch(), fresh);
            if (fresh) sounds.play(voice);
        }
        live.values().removeIf(voice -> {
            if (voice.seen == tick || !voice.fadeOut()) return false;
            voice.close();
            return true;
        });
    }

    /** Remembers the carriages CEE voices as motor cars (its keys are ±(index + 1) per bogie). */
    private void learnMotors() {
        for (var key : com.george_vi.electroenergetics.content.railway_electrification.sound_effects.ElectricTrainSounds.soundProperties.keySet()) {
            motors.computeIfAbsent(key.getFirst(), unused -> new HashSet<>()).add(Math.abs(key.getSecond()) - 1);
        }
    }

    private void update() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) {
            clear();
            level = mc.level;
        }
        if (mc.level == null || mc.player == null || !TrainSoundConfig.EXTERIOR.get()) {
            clear();
            return;
        }
        if (mc.isPaused()) return;
        tick++;
        Vec3 p = mc.gameRenderer.getMainCamera().getPosition();
        Vec3 movement = ear == null ? Vec3.ZERO : p.subtract(ear).scale(20);
        velocity = movement.lengthSqr() < 3600 ? velocity.lerp(movement, .6) : Vec3.ZERO;
        ear = p;
        candidates.clear();
        DRIVE.clear();
        STOCK.clear();
        var trains = CreateClient.RAILWAYS.trains;
        equipment.keySet().retainAll(trains.keySet());
        motors.keySet().retainAll(trains.keySet());
        speeds.keySet().retainAll(trains.keySet());
        crossings.keySet().removeIf(id -> !trains.containsKey(id.train()));
        learnMotors();
        for (var train : trains.values()) {
            if (train.derailed || TrainTraction.monitorView(train.id) == null || ownedElsewhere.test(train)) continue;
            voice(mc, train);
        }
        apply(mc);
    }

    private void voice(Minecraft mc, Train train) {
        int count = train.carriages.size();
        // train.speed can be stale on other clients: average the visible cars' motion along their axis.
        double observed = 0;
        int observations = 0;
        for (var unit : train.carriages) {
            var view = unit.getDimensionalIfPresent(mc.level.dimension());
            if (view == null || view.leadingAnchor() == null || view.trailingAnchor() == null) continue;
            CarriageContraptionEntity entity = unit.anyAvailableEntity();
            if (entity == null || entity.level() != mc.level || entity.tickCount < 3 || entity.getPrevPositionVec() == null) continue;
            var axis = view.leadingAnchor().subtract(view.trailingAnchor()).normalize();
            double mps = entity.position().subtract(entity.getPrevPositionVec()).dot(axis) * 20;
            if (Math.abs(mps) < 67) {
                observed += mps;
                observations++;
            }
        }
        double signed = observations > 0 ? observed / observations : train.speed * 20;
        if (!Double.isFinite(signed) || Math.abs(signed) > 68) return;
        signed = speeds.merge(train.id, signed, (old, current) -> old + .32 * (current - old));
        if (TrainSoundPacket.fresh(train.id)) {
            double speed = TrainSoundPacket.speedMps(train.id);
            if (speed > 0) signed = Math.copySign(speed, signed == 0 ? train.speed : signed);
        }
        Set<Integer> motorCars = motors.getOrDefault(train.id, Set.of());
        double near = Double.POSITIVE_INFINITY;
        Vec3 underfloor = null;
        Vec3 pump = null;
        Vec3 front = null;
        Vec3 frontTravel = Vec3.ZERO;
        for (int i = 0; i < count; i++) {
            var car = train.carriages.get(i).getDimensionalIfPresent(mc.level.dimension());
            if (car == null) continue;
            var a = car.leadingAnchor();
            var b = car.trailingAnchor();
            if (a == null || b == null) continue;
            Vec3 dir = a.subtract(b).normalize();
            Vec3 delta = ear.subtract(a);
            double axial = Math.clamp(delta.dot(dir), -a.distanceTo(b) - 4., 4.);
            Vec3 offset = delta.subtract(dir.scale(axial));
            double dist = Math.hypot(offset.horizontalDistance(), Math.max(0, Math.abs(offset.y - 1.7) - 1.9));
            Vec3 center = a.lerp(b, .5).add(0, .55, 0);
            // The compressor hangs under a motor car; CTCS does not tell clients which one, so the nearest is used.
            if ((motorCars.isEmpty() || motorCars.contains(i)) && (pump == null || center.distanceToSqr(ear) < pump.distanceToSqr(ear))) {
                pump = center;
            }
            if (dist < near) {
                near = dist;
                underfloor = center;
            }
            if ((signed >= 0 && i == 0) || (signed < 0 && i == count - 1)) {
                front = (signed >= 0 ? a : b).add(dir.scale(signed >= 0 ? 3.6 : -3.6)).add(0, 1.35, 0);
                frontTravel = dir.scale(signed);
            }
        }
        if (underfloor == null) return;
        equipment.computeIfAbsent(train.id, unused -> new Equipment()).update(train.id, underfloor, pump, Math.abs(signed), near);
        boolean aboard = mc.cameraEntity != null && mc.cameraEntity.getVehicle() instanceof CarriageContraptionEntity ridden
            && ridden.getCarriage() != null && ridden.getCarriage().train == train;
        double outside = aboard ? 0 : ramp(near, 1.9, 4.3);
        STOCK.put(train.id, (float) (1 - outside));
        if (near > 58 || Math.abs(signed) < .25 || outside < .005) return;
        boolean coasting = TrainSoundPacket.client(train.id).mode() == DriveSoundState.COAST;
        if (coasting) DRIVE.put(train.id, 1 - outside * ramp(Math.abs(signed) * 3.6, 29, 57));
        for (int i = 0; i < count; i++) {
            var unit = train.carriages.get(i);
            var car = unit.getDimensionalIfPresent(mc.level.dimension());
            if (car == null) continue;
            Vec3 a = car.leadingAnchor();
            Vec3 b = car.trailingAnchor();
            if (a == null || b == null) continue;
            Vec3 travel = a.subtract(b).normalize().scale(signed);
            boolean motor = coasting && motorCars.contains(i);
            bogie(train.id, 2 * i, a, travel, motor, outside);
            bogie(train.id, 2 * i + 1, b, travel, motor, outside);
        }
        if (front != null) {
            double d = ear.distanceTo(front);
            double rate = effect(front, frontTravel);
            if (d < 55 && Math.abs(signed) > 13) {
                crossing(train.id, -1, "nose", front, frontTravel, .63, .67 * outside * ramp(Math.abs(signed), 13, 28), 1);
            }
            add(train.id, -1, "wind", front, .24 * outside * ramp(Math.abs(signed) * 3.6, 55, 113) * attenuation(d), rate);
        }
    }
}
