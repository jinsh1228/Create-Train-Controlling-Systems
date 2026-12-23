package net.createtraincontrol.train;

import net.createtraincontrol.registry.CTBlocks;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.george_vi.electroenergetics.config.CEEConfigs;
import com.george_vi.electroenergetics.events.AddToElectricGraphEvent;
import com.george_vi.electroenergetics.events.FinishElectricSimulationEvent;
import com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension;
import com.george_vi.electroenergetics.simulation.electrical_properties.ElectricalProperties;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.createtraincontrol.train.sound.DriveSoundState;
import net.createtraincontrol.train.sound.TrainSoundPacket;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.util.thread.EffectiveSide;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Server owns fuel and power. The single Train mixin only reads the resulting limits. */
public final class TrainTraction {
    private static final Map<UUID, State> STATES = new ConcurrentHashMap<>();
    private static long tick;

    public record Reading(double voltage, double gridWatts, double driveWatts, long tick) {
        public Reading {
            voltage = Double.isFinite(voltage) && voltage >= 0 ? voltage : 0;
            gridWatts = Double.isFinite(gridWatts) && gridWatts >= 0 ? gridWatts : 0;
            driveWatts = Double.isFinite(driveWatts) && driveWatts >= 0 ? driveWatts : 0;
        }
    }
    public record View(double maxSpeed, double mechanicalWatts, double dieselWatts, double electricWatts, double voltage,
        boolean enabled, double kilograms, double nominalSpeed, double secondsTo95,
        double currentSpeed, double batteryCharge, int batteries, boolean usingBattery, boolean automatic, int coaches, boolean braking, boolean gridAvailable, double regenerationWatts,
        double mainReservoirKpa, double brakeCylinderKpa, boolean compressorRunning, boolean dieselAvailable, boolean managed) {
        /** A view without air readings: they are unknown (NaN). */
        public View(double maxSpeed, double mechanicalWatts, double dieselWatts, double electricWatts, double voltage,
            boolean enabled, double kilograms, double nominalSpeed, double secondsTo95,
            double currentSpeed, double batteryCharge, int batteries, boolean usingBattery, boolean automatic, int coaches, boolean braking, boolean gridAvailable, double regenerationWatts) {
            this(maxSpeed, mechanicalWatts, dieselWatts, electricWatts, voltage, enabled, kilograms, nominalSpeed, secondsTo95, currentSpeed, batteryCharge,
                batteries, usingBattery, automatic, coaches, braking, gridAvailable, regenerationWatts, Double.NaN, Double.NaN, false, false, enabled);
        }
        /** Whether the train carries electricity or a fuelled diesel: what its LCDs, its monitors and its speakers run on. */
        public boolean powered() {
            return enabled && (gridAvailable || batteryCharge > .001 || dieselAvailable);
        }

        /** What the monitor names as the supply of a powered train: the line, the batteries in use or in reserve, or the diesel engines. */
        public String supply() {
            return usingBattery ? "battery" : gridAvailable ? "grid" : batteryCharge > .001 ? "standby" : "diesel";
        }
    }
    private record ClientReading(View view, long receivedAt) { }
    private static final Map<UUID, ClientReading> CLIENT = new ConcurrentHashMap<>();
    private static long nextClientPrune;

    public static final class State {
        public TrainAssembly assembly;
        public List<TrainBatteryStorage> batteries;
        public final TrainBraking brakes = new TrainBraking();
        public final TrainAir air = new TrainAir();
        public int compressors;
        public final TrainBrakeRelease release = new TrainBrakeRelease();
        public final TrainProtection protection = new TrainProtection();
        /** Whether an ATS unit is aboard. */
        public boolean ats;
        public double ratedDiesel;
        public double ratedElectric;
        public double efficiency = .8;
        public double dieselWatts;
        public double mechanicalWatts;
        public double potentialWatts;
        /** Whether the train has any supply for its control circuits (line, battery, creative source or a fuelled diesel), even with traction cut. */
        public boolean controlPower;
        /** Whether this mod drives the train now; without its power the train runs as Create runs it. See {@link TrainTraction#managed}. */
        public volatile boolean managed;
        /** The last tick this mod keeps driving the train without power. */
        public long managedUntil = -100;
        public boolean dieselAvailable;
        public double maximumSpeed;
        public double voltage;
        public double electricalWatts;
        public double requestedDrive;
        public double graphDriveFraction;
        /** Share of the requested drive the catenary may carry at the measured voltage. */
        public double supplyFactor = 1;
        public double supplyStep = SUPPLY_STEP;
        public int supplyDirection;
        public long supplyReadingTick = -100;
        public double batteryAssistWatts;
        public long demandUntil;
        public long easeUntil = -100;
        public boolean ownVvvf;
        public int soundCode;
        public int lastSoundCode = -1;
        public long lastSoundSent = -10;
        public double lastSoundSpeed;
        public int[] activeDiesels;
        public boolean[] dieselUnloaded;
        public boolean usingBattery;
        public long controlSequence;
        public double creepTarget;
        public boolean stationCreep;
        public long lastCeeBatteryTick = -1;
        public long lastBatteryAccountedTick = -1;
        public double fallbackBatteryDebit;
        public volatile Reading reading = new Reading(0, 0, 0, -100);
    }

    private TrainTraction() { }

    public static boolean enabled() {
        // The client ticks before the config is loaded (title screen, joining); use the default then.
        return (!TractionConfig.SPEC.isLoaded() || TractionConfig.ENABLED.get()) && !ModList.get().isLoaded("create_train_physics");
    }

    public static State state(Train train) {
        return STATES.get(train.id);
    }

    /** Ticks a train stays under this mod's drive after its power is gone, so a gap in the catenary changes nothing. */
    public static final int POWER_GRACE = 100;

    /**
     * Whether this mod drives the train: it has motors with electricity or a fuelled diesel. Every other train runs exactly
     * as Create runs it, solid fuel, controls and doors included.
     */
    public static boolean managed(Train train) {
        if (!enabled()) {
            return false;
        }
        if (clientSide(train)) {
            var reading = CLIENT.get(train.id);
            return reading != null && reading.view().managed();
        }
        var state = state(train);
        return state != null && state.managed;
    }

    /** Whether the train has electricity or a fuelled diesel for its announcements; always without the traction system. */
    public static boolean supplied(Train train) {
        if (!enabled()) {
            return true;
        }
        var state = state(train);
        return state != null && state.controlPower;
    }

    /**
     * Power lost for longer than the grace hands the train to Create at any speed. Power that comes back takes effect once the
     * train stands: the two brake at different rates, and a stop planned with one must not be made with the other.
     */
    static void manage(Train train, State state, boolean driven) {
        if (driven && (state.managed || Math.abs(train.speed) < 1e-4)) {
            state.managedUntil = tick + POWER_GRACE;
        }
        state.managed = tick <= state.managedUntil;
    }

    public static long currentTick() {
        return tick;
    }

    public static void invalidate(Train train) {
        STATES.remove(train.id);
        TrainMascon.remove(train.id);
    }

    /**
     * Whether {@code train} is a client's copy. Create Threaded Trains ticks the server's trains off the server thread,
     * where NeoForge's EffectiveSide says client, so a train Create's server railway holds counts as the server's anyway.
     */
    public static boolean clientSide(Train train) {
        return EffectiveSide.get().isClient() && Create.RAILWAYS.trains.get(train.id) != train;
    }

    public static View view(Train train) {
        if (clientSide(train)) {
            var reading = CLIENT.get(train.id);
            return reading == null ? null : reading.view();
        }
        var state = state(train);
        if (state == null || state.assembly == null) {
            return new View(0, 0, 0, 0, 0, enabled(), 0, 0, -1, 0, 0, 0, false, false, 0, false, false, 0, Double.NaN, Double.NaN, false, false, false);
        }
        var performance = state.assembly.performance();
        var electric = ((ICEETrainExtension)train).getElectricTrainData();
        return new View(state.managed ? state.maximumSpeed : train.maxSpeed(), state.mechanicalWatts, state.dieselWatts,
            state.electricalWatts, state.voltage, enabled() && state.assembly.valid() && state.assembly.cars().size() == train.carriages.size(),
            performance.kilograms(), performance.nominalSpeed(), performance.secondsTo95(),
            Math.abs(train.speed), electric.accumulatorCharge, electric.accumulators, state.usingBattery || state.batteryAssistWatts > 0,
            train.runtime.getSchedule() != null && !train.runtime.paused, train.carriages.size(),
            state.brakes.sounding() || TrainBraking.reducing(train.speed, train.targetSpeed),
            electric.hasCreativeSource || state.voltage > CEEConfigs.server().voltageValues.trainMinVoltage.get(), state.brakes.recoveredWatts(),
            state.air.mainReservoir(), state.air.brakeCylinder(), state.air.compressorRunning(), state.dieselAvailable, managed(train));
    }

    public static View monitorView(UUID id) {
        var reading = CLIENT.get(id);
        return reading == null || System.nanoTime() - reading.receivedAt() > 3_000_000_000L ? null : reading.view();
    }

    public static void clientView(UUID id, View view) {
        CLIENT.put(id, new ClientReading(view, System.nanoTime()));
    }

    public static void pruneClient() {
        long now = System.nanoTime();
        if (now >= nextClientPrune) {
            CLIENT.values().removeIf(reading -> now - reading.receivedAt() > 30_000_000_000L);
            nextClientPrune = now + 5_000_000_000L;
        }
    }

    public static void clearClient() {
        CLIENT.clear();
        nextClientPrune = 0;
        TrainSoundPacket.clear();
    }

    public static float speed(Train train, float original) {
        if (!managed(train)) {
            return original;
        }
        if (clientSide(train)) {
            var reading = CLIENT.get(train.id);
            return reading == null ? original : (float)reading.view().maxSpeed();
        }
        var state = state(train);
        return state == null ? 0 : (float)state.maximumSpeed;
    }

    public static float accelerationFactor(Train train, float original) {
        if (!managed(train) || clientSide(train)) {
            return original;
        }
        var state = state(train);
        // Create steps by the rate it planned the stop with; brake by what the train gets here and now.
        double planned = Math.max(1e-8, train.acceleration());
        // Create's own stop is braked by the distance left to it, if the train has power to crawl in on.
        // A pattern at zero is ATS holding a driven train short of a signal, which takes the whole brake like the rest.
        boolean stop = train.targetSpeed == 0 && train.navigation.destination != null && state.potentialWatts > 0 && state.protection.pattern() > 0;
        double braking = Math.min(original, 1) * (stop ? TrainBraking.approach(train) : TrainBraking.rate(train, TrainBraking.SERVICE)) / planned;
        if (train.speed != 0 && train.targetSpeed != 0 && Math.signum(train.speed) != Math.signum(train.targetSpeed)) {
            recordAir(train, state);
            return (float)Math.min(braking, Math.abs(train.speed) / planned);
        }
        state.stationCreep = false;
        boolean sameDirection = train.speed == 0 || Math.signum(train.speed) == Math.signum(train.targetSpeed);
        double shortfall = Math.abs(train.targetSpeed) - Math.abs(train.speed);
        if (!sameDirection || Math.abs(train.targetSpeed) <= 1e-6 || shortfall < -1e-6) {
            recordAir(train, state);
            return (float)braking;
        }
        if (shortfall > 1e-6 && train.navigation.destination != null && tick <= state.easeUntil) {
            // Create asks for power as soon as a stop has distance to spare. Ease the brake and coast instead, as a driver would.
            return (float)(-Math.min(TrainBraking.coasting(train), Math.abs(train.speed)) / planned);
        }
        state.demandUntil = tick + 3;
        // The grade and the curve take their share of the drive. On a climb it cannot hold, the train slows and at worst stands still.
        double net = drive(train, train.speed) - TrainBraking.resistance(train, train.targetSpeed);
        if (shortfall > 1e-6) {
            return (float)(Math.clamp(original, 0, 1) * Math.max(net, -Math.abs(train.speed)) / planned);
        }
        if (net < 0) {
            // Create leaves a train at its target speed alone, so the speed lost there is taken here.
            train.speed = Math.copySign(Math.max(0, Math.abs(train.speed) + net), train.speed);
        }
        return 0;
    }

    /** The planned rate is unchanged; the air system only learns how much of it the cylinders and regeneration carry. */
    private static void recordAir(Train train, State state) {
        if (train.speed == 0) {
            return;
        }
        double regen = state.assembly != null && TrainBraking.regenAvailable(train, state)
            ? TrainAir.regenCapacity(state.ratedElectric * state.assembly.regenShare(), state.assembly.performance().kilograms(), Math.abs(train.speed) * 20) : 0;
        state.air.blend(TrainMascon.SERVICE_KMH_S, false, regen, tick);
    }

    /** What the drive adds to the speed in a tick: the saved table, as far as the rails can transmit it. */
    public static double drive(Train train, double speed) {
        var state = state(train);
        return state == null || state.assembly == null || state.potentialWatts <= 0 ? 0
            : Math.min(state.assembly.performance().accelerationAt(state.mechanicalWatts, speed), state.brakes.adhesion(speed));
    }

    public static float brakingAcceleration(Train train, float original) {
        if (!managed(train)) {
            return original;
        }
        double planned = TrainBraking.planned(train);
        // Only a stop under navigation is planned with room to spare; Create's passive slowdown reads this rate too.
        return (float)(train.navigation.destination == null ? planned : TrainBraking.scheduled(planned, train.speed));
    }

    public static long controlSequence(Train train) {
        var state = state(train);
        return state == null ? 0 : state.controlSequence;
    }

    public static void afterControl(Train train, double before, double target) {
        var state = state(train);
        if (state != null) {
            state.controlSequence++;
            if (train.navigation.destination != null && TrainBraking.reducing(before, target)) {
                state.easeUntil = tick + TrainBraking.EASING_TICKS;
            }
        }
        TrainBraking.afterControl(train, before, target);
    }

    public static void guardNavigationMotion(Train train, double previousSpeed) {
        guardNavigationMotion(train, previousSpeed, controlSequence(train));
    }

    public static void guardNavigationMotion(Train train, double previousSpeed, long previousControl) {
        if (!managed(train) || clientSide(train) || train.derailed) {
            return;
        }
        if (previousSpeed != 0 && train.speed != 0 && Math.signum(previousSpeed) != Math.signum(train.speed)) {
            train.speed = 0;
            return;
        }
        var state = state(train);
        if (Math.abs(train.speed) < Math.abs(previousSpeed)) {
            // Navigation has its own final-station assignments. Leave cancellations and
            // emergency stops alone; normal approaches share the stopping-distance brake.
            if (previousControl == state.controlSequence && train.navigation.destination != null) {
                train.speed = Math.copySign(Math.max(Math.abs(train.speed),
                    Math.abs(previousSpeed) - TrainBraking.rate(train, TrainBraking.SERVICE)), previousSpeed);
                TrainBraking.afterControl(train, previousSpeed, 0);
            }
            return;
        }
        state.demandUntil = tick + 3;
        if (previousControl == state.controlSequence) {
            state.stationCreep = true;
            state.creepTarget = train.speed;
        }
        // Create's own speed-ups pass through here as well, so the grade and the curve count for them too.
        double acceleration = Math.max(0, drive(train, previousSpeed) - TrainBraking.resistance(train, train.speed));
        double limit = Math.max(Math.abs(previousSpeed), train.maxSpeed());
        if (previousControl == state.controlSequence) {
            // Create's last assignment before a stop is at least 1/32 of a block a tick; a train crawling in stays at its crawl.
            limit = Math.max(Math.abs(previousSpeed), Math.min(limit, TrainBraking.CRAWL));
        }
        train.speed = Math.copySign(Math.min(limit, Math.min(Math.abs(train.speed), Math.abs(previousSpeed) + acceleration)), train.speed);
    }

    public static void suppressSolidFuel(Train train) {
        var state = state(train);
        train.fuelTicks = state != null && state.maximumSpeed > 0 ? 10 : 0;
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Pre event) {
        tick++;
        if (!enabled()) {
            return;
        }
        var level = event.getServer().overworld();
        for (Train train : Create.RAILWAYS.trains.values()) {
            update(level, train);
        }
        STATES.keySet().retainAll(Create.RAILWAYS.trains.keySet());
        TrainMascon.retain(Create.RAILWAYS.trains.keySet());
        if (tick % 200 == 0) {
            TrainAssemblyData.get(level).retain(Create.RAILWAYS.trains.keySet());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void finishTick(ServerTickEvent.Post event) {
        if (enabled()) {
            Create.RAILWAYS.trains.values().forEach(train -> {
                accountBattery(train);
                var state = state(train);
                if (state != null) {
                    state.brakes.settle(train, state);
                    if (state.protection.takeChange()) {
                        TrainAssemblyData.get(event.getServer().overworld()).limits(train.id, state.protection.limits());
                    }
                }
                TrainBatteryStorage.sync(train);
                boolean display = tick % 10 == 0;
                boolean sound = state != null && state.ownVvvf && (display || (state.soundCode & 3) != (state.lastSoundCode & 3)
                    || tick - state.lastSoundSent >= 2 && (state.soundCode != state.lastSoundCode
                        || Math.abs(train.speed) * 20 != state.lastSoundSpeed));
                if (display || sound) {
                    sync(train, event.getServer(), display, sound);
                }
            });
        }
    }

    public static void accountBattery(Train train) {
        var state = state(train);
        if (state == null || state.lastBatteryAccountedTick == tick) {
            return;
        }
        state.lastBatteryAccountedTick = tick;
        state.fallbackBatteryDebit = 0;
        // CEE's timed accumulator accounting only runs when an electrical simulation finishes.
        if (state.usingBattery && !state.brakes.measuredNow() && state.lastCeeBatteryTick != tick && train instanceof ICEETrainExtension extension) {
            var data = extension.getElectricTrainData();
            double before = data.accumulatorCharge;
            data.accumulatorCharge = Math.max(0, data.accumulatorCharge - 1d / CEEConfigs.server().trainValues.ticksPerAccumulatorOnTrain.get());
            state.fallbackBatteryDebit = before - data.accumulatorCharge;
            Create.RAILWAYS.markTracksDirty();
        }
    }

    @SubscribeEvent
    public static void joined(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (enabled() && event.getLevel() instanceof ServerLevel level
            && event.getEntity() instanceof com.simibubi.create.content.trains.entity.CarriageContraptionEntity entity
            && entity.getCarriage() != null && entity.getCarriage().train != null) {
            prepare(level, entity.getCarriage().train);
        }
    }

    private static State prepare(ServerLevel level, Train train) {
        var state = STATES.computeIfAbsent(train.id, id -> new State());
        if (state.assembly == null) {
            adopt(state, TrainAssemblyData.get(level).getOrCapture(level, train));
            state.air.mainReservoir(TrainAssemblyData.get(level).mainReservoir(train.id));
            state.protection.restore(TrainAssemblyData.get(level).limits(train.id));
            state.activeDiesels = new int[state.assembly.cars().size()];
            java.util.Arrays.fill(state.activeDiesels, -1);
            state.dieselUnloaded = new boolean[state.activeDiesels.length];
            if (state.assembly.ratedElectric() > 0 || state.assembly.cars().stream().anyMatch(car -> car.diesels() > 0)) {
                // The line voltage of a train that was just loaded or assembled is known only after CEE's next solve.
                state.managed = true;
                state.managedUntil = tick + POWER_GRACE;
            }
        }
        if (state.batteries == null) {
            state.batteries = TrainBatteryStorage.bind(train);
        }
        return state;
    }

    private static void adopt(State state, TrainAssembly assembly) {
        state.assembly = assembly;
        state.ownVvvf = assembly.cars().stream().anyMatch(car -> car.gto() > 0 || car.igbt() > 0 || car.sic() > 0);
        state.ats = assembly.cars().stream().anyMatch(car -> car.ats() > 0);
        state.compressors = assembly.cars().stream().mapToInt(TrainAssembly.Car::compressors).sum();
    }

    /**
     * Measures every running train again, after the server config's mass settings changed while the game runs.
     * A train that measured once keeps that measurement if it cannot be measured now.
     */
    public static int remeasure(ServerLevel level) {
        var data = TrainAssemblyData.get(level);
        int count = 0;
        for (Train train : Create.RAILWAYS.trains.values()) {
            var state = state(train);
            if (state == null || state.assembly == null) {
                continue;
            }
            var measured = TrainAssembly.capture(level, train);
            if (!measured.valid() && state.assembly.valid()) {
                continue;
            }
            data.replace(train.id, measured);
            adopt(state, measured);
            count++;
        }
        return count;
    }

    @SubscribeEvent
    public static void stopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        Create.RAILWAYS.trains.values().forEach(TrainBatteryStorage::sync);
    }

    private static void sync(Train train, net.minecraft.server.MinecraftServer server, boolean display, boolean sound) {
        var packet = display ? new TrainDrivePacket(train.id, view(train)) : null;
        var state = state(train);
        var soundPacket = sound ? new TrainSoundPacket(train.id, tick, DriveSoundState.decode(state.soundCode), state.assembly.soundProfile(), Math.abs(train.speed) * 20) : null;
        if (sound) {
            state.lastSoundSent = tick;
            state.lastSoundCode = state.soundCode;
            state.lastSoundSpeed = Math.abs(train.speed) * 20;
        }
        var recipients = new java.util.HashSet<net.minecraft.server.level.ServerPlayer>();
        for (Carriage car : train.carriages) {
            for (var dimension : car.getPresentDimensions()) {
                var dce = car.getDimensionalIfPresent(dimension);
                var entity = dce == null ? null : dce.entity.get();
                if (entity == null) {
                    continue;
                }
                for (var player : server.getPlayerList().getPlayers()) {
                    if (player.level() == entity.level() && player.distanceToSqr(entity) <= 192 * 192) {
                        recipients.add(player);
                    }
                }
            }
        }
        recipients.forEach(player -> {
            if (packet != null) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, packet);
            }
            if (soundPacket != null) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, soundPacket);
            }
        });
    }

    public static void update(ServerLevel level, Train train) {
        TrainMascon.prepare(train);
        State state = prepare(level, train);
        state.release.standing(train);
        state.ratedDiesel = 0;
        state.dieselWatts = 0;
        if (train.navigation.destination == null) {
            state.stationCreep = false;
        }
        double target = state.stationCreep ? state.creepTarget : train.targetSpeed;
        double notchPower = TrainMascon.power(train);
        // A handle in power arrests a train that is rolling back; anything else moving against its target is braking.
        boolean arresting = TrainMascon.session(train) != null && notchPower > 0 && train.speed * target < 0;
        boolean demand = !state.release.holding() && notchPower > 0 && (TrainMascon.session(train) != null || tick <= state.demandUntil)
            && !train.derailed && (arresting || !TrainBraking.reducing(train.speed, target));
        if (TrainMascon.session(train) != null && (train.speedBeforeStall != null || train.carriageWaitingForChunks != -1
            || train.carriages.stream().anyMatch(car -> car.stalled))) {
            demand = false;
        }
        boolean valid = state.assembly.valid() && state.assembly.cars().size() == train.carriages.size();
        // Low main reservoir pressure cuts the drive like a lost power supply.
        boolean cut = state.air.powerCut();
        demand &= !cut && state.managed;
        state.brakes.condition(level, train, valid ? state.assembly.performance().kilograms() : 0);
        double fuel = TrainDieselFuel.available(level, train);
        for (int i = 0; valid && i < train.carriages.size(); i++) {
            int engines = activeDiesels(level, state, train.carriages.get(i), state.assembly.cars().get(i), i);
            if (fuel > 0 && engines > 0) {
                state.ratedDiesel += engines * UnderfloorKind.DIESEL.watts;
            }
        }
        state.ratedElectric = valid ? state.assembly.ratedElectric() : 0;
        state.efficiency = state.assembly.efficiency();
        double totalRating = state.ratedDiesel + state.ratedElectric;
        double requestedBudget = demand ? state.assembly.performance().requestedWatts(totalRating * notchPower, arresting ? 0 : train.speed, target,
            TrainBraking.resistance(train, target)) : 0;
        double fraction = totalRating > 0 ? requestedBudget / totalRating : 0;
        if (demand && fraction > 0 && state.ratedDiesel > 0) {
            double rated = state.ratedDiesel * fraction;
            double requested = TrainPerformance.dieselWorkPerTick(rated, train.speed) / TractionConfig.dieselJoulesPerMb();
            double used = TrainDieselFuel.consume(level, train, requested);
            state.dieselWatts = rated * Math.min(1, used / requested);
        }
        Reading reading = state.reading;
        boolean fresh = tick - reading.tick() <= 10;
        state.voltage = fresh ? reading.voltage() : 0;
        state.electricalWatts = fresh ? reading.gridWatts() : 0;
        double voltageRatio = Math.clamp(state.voltage / TractionConfig.NOMINAL_VOLTAGE.get(), 0, 1);
        double linePotential = state.voltage > CEEConfigs.server().voltageValues.trainMinVoltage.get()
            ? state.ratedElectric * voltageRatio * voltageRatio : 0;
        supply(state, reading, linePotential > 0);
        state.requestedDrive = state.ratedElectric / state.efficiency * fraction * state.supplyFactor;
        double electricPotential = linePotential * state.supplyFactor;
        double electricDrive = fresh && demand ? Math.clamp(reading.driveWatts() * state.efficiency, 0, Math.min(electricPotential, state.requestedDrive * state.efficiency)) : 0;
        state.usingBattery = false;
        state.batteryAssistWatts = 0;
        if (train instanceof ICEETrainExtension extension) {
            var electric = extension.getElectricTrainData();
            if (electric.hasCreativeSource) {
                electricPotential = state.ratedElectric;
                electricDrive = demand ? state.ratedElectric * fraction : 0;
            } else if (linePotential == 0 && electric.accumulatorCharge > .001 && electric.accumulators > 0) {
                electricPotential = Math.min(state.ratedElectric, electric.accumulators * 500_000d);
                electricDrive = demand ? Math.min(electricPotential, state.ratedElectric * fraction) : 0;
                state.usingBattery = electricDrive > 0;
            } else if (TractionConfig.BATTERY_ASSIST.get() && state.supplyFactor < 1 && electric.accumulatorCharge > .001 && electric.accumulators > 0) {
                // A hybrid drive: the accumulators make up what the low line voltage held back.
                double scale = TrainBraking.joulesPerCharge(state);
                double battery = Math.min(electric.accumulators * 500_000d, electric.accumulatorCharge * scale * 20 * state.efficiency);
                electricPotential = Math.min(state.ratedElectric, electricPotential + battery);
                state.batteryAssistWatts = demand ? Math.clamp(state.ratedElectric * fraction - electricDrive, 0, battery) : 0;
                if (state.batteryAssistWatts > 0) {
                    electricDrive += state.batteryAssistWatts;
                    electric.accumulatorCharge = Math.max(0, electric.accumulatorCharge - state.batteryAssistWatts / state.efficiency / 20 / scale);
                    Create.RAILWAYS.markTracksDirty();
                }
            }
        }
        // The compressors run on the line, the battery, a creative source or a running diesel; the battery pays for them off the line.
        var electricData = train instanceof ICEETrainExtension extension ? extension.getElectricTrainData() : null;
        boolean line = state.voltage > CEEConfigs.server().voltageValues.trainMinVoltage.get();
        boolean cells = electricData != null && electricData.accumulators > 0 && electricData.accumulatorCharge > .001;
        boolean creative = electricData != null && electricData.hasCreativeSource;
        double compressorWatts = state.air.compressorWatts();
        if (compressorWatts > 0 && !line && !creative && !(state.ratedDiesel > 0 && fuel > 0) && cells) {
            electricData.accumulatorCharge = Math.max(0, electricData.accumulatorCharge - compressorWatts / 20 / TrainBraking.joulesPerCharge(state));
            Create.RAILWAYS.markTracksDirty();
        }
        state.air.tick(1 / 20d, train.carriages.size(), state.compressors, line || creative || cells || state.ratedDiesel > 0 && fuel > 0, tick);
        if (tick % 20 == 0) {
            TrainAssemblyData.get(level).mainReservoir(train.id, state.air.mainReservoir());
        }
        if (cut) {
            electricPotential = 0;
            electricDrive = 0;
            state.dieselWatts = 0;
        }
        state.potentialWatts = train.derailed || !valid ? 0 : cut ? 0 : state.ratedDiesel + electricPotential;
        // The part of a millibucket left over from the last tick is not fuel to run on.
        state.dieselAvailable = state.ratedDiesel > 0 && fuel >= 1;
        state.controlPower = !train.derailed && valid && (line || creative || cells || state.dieselAvailable);
        manage(train, state, valid && (state.dieselAvailable || state.ratedElectric > 0 && (line || creative || cells)));
        state.mechanicalWatts = train.derailed ? 0 : state.dieselWatts + electricDrive;
        state.soundCode = DriveSoundState.code(state.managed && !train.derailed && valid && electricPotential > 0, demand,
            state.ratedElectric > 0 ? electricDrive / state.ratedElectric : 0,
            state.ratedElectric > 0 ? Math.sqrt(electricPotential / state.ratedElectric) : 0);
        if (state.brakes.sounding() && Math.abs(train.speed) > 1e-4) {
            state.soundCode = state.brakes.soundCode(state.ratedElectric);
        }
        state.maximumSpeed = state.assembly.performance().maximumSpeed(state.potentialWatts);
        if (state.managed) {
            suppressSolidFuel(train);
        }
    }

    private static final double SUPPLY_STEP = .1;

    /**
     * The drive's low-voltage current pattern. Between CEE's cutoff and the nominal voltage, the catenary share falls from
     * 40% of that span to zero at 10%, so a train heavier than its feed settles above the cutoff
     * instead of pulling the line under it. The share moves once per CEE solve, by a step relative to itself that grows
     * while it keeps one direction and halves when it turns, so it settles without swinging on any feed resistance.
     */
    static void supply(State state, Reading reading, boolean live) {
        if (!live) {
            // Undervoltage or no catenary: the drive lets go of the line at once and starts again softly.
            state.supplyFactor = 0;
            state.supplyStep = SUPPLY_STEP;
            state.supplyDirection = 0;
            return;
        }
        if (reading.tick() == state.supplyReadingTick) {
            return;
        }
        state.supplyReadingTick = reading.tick();
        double nominal = TractionConfig.NOMINAL_VOLTAGE.get();
        double cutoff = CEEConfigs.server().voltageValues.trainMinVoltage.get();
        double span = Math.max(0, nominal - cutoff);
        double low = cutoff + .1 * span;
        double high = Math.max(low + 1, cutoff + .4 * span);
        double target = Math.clamp((reading.voltage() - low) / (high - low), 0, 1);
        int direction = (int)Math.signum(target - state.supplyFactor);
        if (direction == 0) {
            return;
        }
        state.supplyStep = direction == state.supplyDirection ? Math.min(state.supplyStep * 1.25, .2)
            : state.supplyDirection == 0 ? state.supplyStep : Math.max(state.supplyStep / 2, .002);
        state.supplyDirection = direction;
        double step = Math.max(state.supplyFactor, .01) * state.supplyStep;
        state.supplyFactor = direction > 0 ? Math.min(state.supplyFactor + step, target) : Math.max(state.supplyFactor - step, target);
    }

    private static int activeDiesels(ServerLevel level, State state, Carriage carriage, TrainAssembly.Car car, int index) {
        if (car.diesels() == 0) {
            return 0;
        }
        var own = CTBlocks.UNDERFLOOR_DIESEL.get().asItem().getDefaultInstance();
        var cdg = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "diesel_engine")).getDefaultInstance();
        for (var dimension : carriage.getPresentDimensions()) {
            var dce = carriage.getDimensionalIfPresent(dimension);
            var entity = dce == null ? null : dce.entity.get();
            if (entity != null && entity.getContraption() != null) {
                var contraption = entity.getContraption();
                state.dieselUnloaded[index] = false;
                return state.activeDiesels[index] = car.diesels()
                    - (contraption.isActorTypeDisabled(own) ? car.ownDiesels() : 0)
                    - (contraption.isActorTypeDisabled(cdg) ? car.diesels() - car.ownDiesels() : 0);
            }
        }
        if (!state.dieselUnloaded[index] || state.activeDiesels[index] < 0) {
            var saved = carriage.write(new com.simibubi.create.content.trains.graph.DimensionPalette(), level.registryAccess());
            var disabled = net.createmod.catnip.nbt.NBTHelper.readItemList(saved.getCompound("Entity").getCompound("Contraption").getList("DisabledActors", Tag.TAG_COMPOUND), level.registryAccess());
            state.activeDiesels[index] = car.diesels()
                - (disabled.stream().anyMatch(item -> sameFilter(item, own)) ? car.ownDiesels() : 0)
                - (disabled.stream().anyMatch(item -> sameFilter(item, cdg)) ? car.diesels() - car.ownDiesels() : 0);
            state.dieselUnloaded[index] = true;
        }
        return state.activeDiesels[index];
    }

    private static boolean sameFilter(ItemStack first, ItemStack second) {
        return com.simibubi.create.content.contraptions.actors.contraptionControls.ContraptionControlsMovement.isSameFilter(first, second);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void graph(AddToElectricGraphEvent event) {
        if (!enabled()) {
            return;
        }
        MonorailPower.connect(event);
        for (Train train : Create.RAILWAYS.trains.values()) {
            configureLoad(train, event);
        }
    }

    public static void configureLoad(Train train, AddToElectricGraphEvent event) {
        var state = state(train);
        if (state == null || !(train instanceof ICEETrainExtension extension)) {
            return;
        }
        var data = extension.getElectricTrainData();
        if (data.connectedWireState != event.sd.wireSimulationState || data.trainNode == null || data.groundNode == null) {
            return;
        }
        // An assisting battery is discharging, so it takes no charge from the line as well.
        double charge = data.accumulatorCharge < data.accumulators && state.batteryAssistWatts <= 0
            ? CEEConfigs.server().resistanceValues.electricTrainAccelerationPowerConsumption.get() : 0;
        double auxiliary = Math.max(1, train.carriages.size()) * 2000d + charge + state.air.compressorWatts();
        double total = state.requestedDrive + auxiliary;
        double nominal = TractionConfig.NOMINAL_VOLTAGE.get();
        state.graphDriveFraction = state.requestedDrive / total;
        // The converter takes the power it needs: on a line above the nominal voltage it draws less current, not more power
        // (a fixed resistance would pull (V/nominal)² times the power and sag or stall a 10 kV feed). Below nominal it never
        // exceeds the rated current of full power on nominal.
        double line = Math.max(nominal, state.voltage);
        double rated = (state.ratedElectric / state.efficiency + auxiliary) / nominal;
        double resistance = Math.max(line * line / total, line / rated);
        event.builder.connect(data.groundNode, data.trainNode, ElectricalProperties.resistor(resistance));
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void beforeElectrical(FinishElectricSimulationEvent event) {
        if (enabled()) {
            for (Train train : Create.RAILWAYS.trains.values()) {
                var state = state(train);
                if (state != null) {
                    state.brakes.beforeNative(train);
                }
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void electrical(FinishElectricSimulationEvent event) {
        if (!enabled()) {
            return;
        }
        for (Train train : Create.RAILWAYS.trains.values()) {
            var state = state(train);
            if (state == null || !(train instanceof ICEETrainExtension extension)) {
                continue;
            }
            state.lastCeeBatteryTick = tick;
            double debit = state.brakes.afterNative(train);
            var data = extension.getElectricTrainData();
            if (state.lastBatteryAccountedTick == tick && state.fallbackBatteryDebit > 0 && debit > 0) {
                double duplicate = Math.min(debit, state.fallbackBatteryDebit);
                data.accumulatorCharge = Math.min(data.accumulators, data.accumulatorCharge + duplicate);
                state.fallbackBatteryDebit -= duplicate;
                Create.RAILWAYS.markTracksDirty();
                TrainBatteryStorage.sync(train);
            }
            if (data.connectedWireState != event.sd.wireSimulationState) {
                continue;
            }
            double voltage = data.trainNode == null || data.groundNode == null ? 0 : Math.abs(event.results.getVoltageAt(data.groundNode, data.trainNode));
            double current = data.trainNode == null || data.groundNode == null ? 0 : Math.abs(event.results.getCurrentThrough(data.groundNode, data.trainNode));
            double input = voltage * current;
            state.reading = new Reading(voltage, input, input * state.graphDriveFraction, tick);
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        TrainMascon.clear();
        MonorailPower.clear();
        STATES.clear();
        CLIENT.clear();
        tick = 0;
    }
}
