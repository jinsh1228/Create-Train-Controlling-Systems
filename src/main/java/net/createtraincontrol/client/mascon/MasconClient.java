package net.createtraincontrol.client.mascon;

import net.createtraincontrol.CreateTrainControl;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.simibubi.create.content.contraptions.actors.trainControls.ControlsHandler;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import net.createtraincontrol.train.MasconInputPacket;
import net.createtraincontrol.train.MasconClientConfig;
import net.createtraincontrol.train.MasconNotch;
import net.createtraincontrol.train.MasconStatePacket;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public final class MasconClient {
    private static final String CATEGORY = "key.categories.create_real_trains.mascon";
    private static final KeyMapping POWER = key("power", GLFW.GLFW_KEY_Z);
    private static final KeyMapping BRAKE = key("brake", GLFW.GLFW_KEY_Q);
    private static final KeyMapping NEUTRAL = key("neutral", GLFW.GLFW_KEY_X);
    private static final KeyMapping EMERGENCY = key("emergency", GLFW.GLFW_KEY_E);
    private static final KeyMapping REVERSE = key("reverser", GLFW.GLFW_KEY_R);
    private static final KeyMapping EXIT = key("exit", GLFW.GLFW_KEY_ESCAPE);
    private static final KeyMapping TASC = key("tasc", GLFW.GLFW_KEY_T);
    private static final KeyMapping ATS = key("ats", GLFW.GLFW_KEY_P);
    private static final KeyMapping DOOR = key("door", GLFW.GLFW_KEY_F);
    private static final KeyMapping CALIBRATE = key("calibrate", GLFW.GLFW_KEY_F8);
    private static final List<Integer> captured = new ArrayList<>();
    private static final java.util.Map<KeyMapping, Integer> pendingKeys = new java.util.IdentityHashMap<>();
    private static double previousSpeed, targetSpeed;
    private static long speedReceived;
    private static UUID trainId;
    private static CarriageContraptionEntity controlled;
    private static net.minecraft.core.BlockPos controls;
    private static int desired;
    private static int reverser = 1;
    private static int acknowledged;
    private static boolean accepted;
    private static boolean assisted;
    private static boolean suspended;
    private static boolean armed;
    private static int joystick = -1;
    private static int unknownTicks;
    private static boolean calibrating;
    private static long sequence;
    private static long sentSequence;
    private static long receivedAt;
    private static long acknowledgedSequence;
    private static int ticks;
    private static int sentNotch = Integer.MIN_VALUE;
    private static int sentReverser;
    private static boolean hadDevice;
    private static boolean sentTasc;
    private static boolean tascKnown;
    private static double speedLimit;
    private static double pattern = Double.POSITIVE_INFINITY;
    private static int ats;
    private static Ahead ahead = Ahead.NONE;
    private static boolean cutOut;
    private static boolean emergencyLatched;
    private static boolean emergencyReleaseRequested;
    private static int previousHardwareNotch = Integer.MIN_VALUE;
    private static int powerHeld;
    private static int brakeHeld;
    private static boolean doorButtonDown;

    /**
     * What the last report said lies ahead, as TrainProtection.View: speeds in blocks per tick, distances in blocks, the
     * grade per mille. The station distance eases from the value shown when the report came.
     */
    public record Ahead(String station, double distance, double from, long at, double limit, double nextLimit, double nextLimitWarning, double grade, int signal,
            double signalDistance) {
        static final Ahead NONE = new Ahead("", Double.NaN, Double.NaN, 0, Double.POSITIVE_INFINITY, Double.NaN, Double.NaN, 0, 0, Double.NaN);
    }

    /** The cab whose driver has been told that Create's own controls drive it. */
    private static CarriageContraptionEntity nativeCab;

    private MasconClient() { }

    private static KeyMapping key(String name, int code) {
        return new KeyMapping("key.create_real_trains.mascon." + name, code, CATEGORY);
    }

    /**
     * Keys bound under this mod's previous id, or while the mascon belonged to CFS, are saved in options.txt under those names. NeoForge reads the file again
     * after mod loading, so copying those lines to this mod's names here keeps the player's bindings.
     */
    static void legacyKeys(java.nio.file.Path options) {
        legacyKeys(options, net.createtraincontrol.registry.LegacyIds.PREVIOUS);
        legacyKeys(options, net.createtraincontrol.registry.LegacyIds.FRONTIER);
    }

    private static void legacyKeys(java.nio.file.Path options, String namespace) {
        String old = "key_key." + namespace + ".mascon.", now = "key_key." + CreateTrainControl.MOD_ID + ".mascon.";
        try {
            if (!java.nio.file.Files.isRegularFile(options)) return;
            var lines = new java.util.ArrayList<>(java.nio.file.Files.readAllLines(options));
            var added = new java.util.ArrayList<String>();
            for (String line : lines) {
                int colon = line.indexOf(':');
                if (!line.startsWith(old) || colon < 0) continue;
                String renamed = now + line.substring(old.length());
                String name = renamed.substring(0, now.length() + colon - old.length() + 1);
                if (lines.stream().noneMatch(other -> other.startsWith(name))) added.add(renamed);
            }
            if (added.isEmpty()) return;
            lines.addAll(added);
            java.nio.file.Files.write(options, lines);
        } catch (java.io.IOException | RuntimeException exception) {
            com.mojang.logging.LogUtils.getLogger().warn("Could not carry the CFS mascon keys over in {}", options, exception);
        }
    }

    public static void register(IEventBus bus) {
        bus.addListener((RegisterKeyMappingsEvent event) -> {
            legacyKeys(net.minecraft.client.Minecraft.getInstance().gameDirectory.toPath().resolve("options.txt"));
            for (var key : List.of(POWER, BRAKE, NEUTRAL, EMERGENCY, REVERSE, CALIBRATE, EXIT, TASC, ATS, DOOR)) {
                event.register(key);
            }
        });
        bus.addListener((RegisterGuiLayersEvent event) -> event.registerAboveAll(CreateTrainControl.location("mascon"), MasconHud::render));
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(MasconClient::tick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(MasconInputGuard.class);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(MasconClient::commands);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) -> reset());
    }

    public static Train train() {
        return controlled == null || controlled.getCarriage() == null ? null : controlled.getCarriage().train;
    }

    public static boolean visible() {
        return trainId != null && !suspended && MasconClientConfig.ENABLED.get();
    }

    public static double displayedSpeed() {
        double fraction = Math.clamp((System.nanoTime() - speedReceived) / 100_000_000d, 0, 1);
        return previousSpeed + (targetSpeed - previousSpeed) * fraction;
    }

    private static boolean consume(KeyMapping key) {
        int pending = pendingKeys.getOrDefault(key, 0);
        if (pending > 0) {
            pendingKeys.put(key, pending - 1);
            return true;
        }
        return key.consumeClick();
    }

    public static boolean ownsKey(int keyCode, int scanCode) {
        return List.of(POWER, BRAKE, NEUTRAL, EMERGENCY, REVERSE, EXIT, TASC, ATS, DOOR, CALIBRATE).stream()
            .anyMatch(binding -> binding.matches(keyCode, scanCode) && binding.getKeyModifier().isActive(binding.getKeyConflictContext()));
    }

    public static void captureKey(int keyCode, int scanCode, int action) {
        if (action != GLFW.GLFW_PRESS) {
            return;
        }
        // Safety actions take precedence if the user deliberately assigns two cab functions to one key.
        for (var binding : List.of(EXIT, EMERGENCY)) {
            if (binding.matches(keyCode, scanCode) && binding.getKeyModifier().isActive(binding.getKeyConflictContext())) {
                if (binding == EXIT) { exit(); } else { emergencyNow(); }
                return;
            }
        }
        for (var binding : List.of(POWER, BRAKE, NEUTRAL, REVERSE, TASC, ATS, DOOR, CALIBRATE)) {
            if (binding.matches(keyCode, scanCode) && binding.getKeyModifier().isActive(binding.getKeyConflictContext())) {
                pendingKeys.merge(binding, 1, (count, added) -> Math.min(16, count + added));
            }
        }
    }

    public static int displayedNotch() {
        return accepted || assisted() ? acknowledged : desired;
    }

    /** Station assistance drives the train, and the server still answers with what the train is doing. */
    private static boolean assisted() {
        return assisted && System.nanoTime() - receivedAt <= 1_500_000_000L;
    }

    public static String deviceStatus() {
        return calibrating ? "calibrating" : joystick >= 0 ? armed ? "zuiki" : "neutral_required" : hadDevice ? "disconnected" : "keyboard";
    }

    public static boolean waiting() {
        return !accepted && !assisted || System.nanoTime() - receivedAt > 1_500_000_000L;
    }

    public static int reverser() {
        return reverser;
    }

    public static double speedLimit() {
        return speedLimit;
    }

    /** The speed the track allows where the train is, blocks per tick; infinite without a restriction. */
    public static double pattern() {
        return pattern;
    }

    public static Ahead ahead() {
        return ahead;
    }

    /** The distance to the stop position, eased over the tenth of a second between two reports as the speed is. */
    public static double stationDistance() {
        double fraction = Math.clamp((System.nanoTime() - ahead.at()) / 100_000_000d, 0, 1);
        return ahead.from() + (ahead.distance() - ahead.from()) * fraction;
    }

    /** 0 without a working ATS unit, 1 with one standing by, 2 while it brakes, 3 while the driver has cut it out. */
    public static int ats() {
        return ats;
    }

    public static void receive(MasconStatePacket packet) {
        if (!packet.train().equals(trainId) || packet.sequence() < acknowledgedSequence) {
            return;
        }
        if (Double.isFinite(packet.speed())) {
            previousSpeed = speedReceived == 0 ? Math.abs(packet.speed()) : displayedSpeed();
            targetSpeed = Math.abs(packet.speed());
            speedReceived = System.nanoTime();
        }
        acknowledgedSequence = packet.sequence();
        accepted = packet.active();
        assisted = !packet.active() && !packet.failsafe();
        acknowledged = packet.notch();
        speedLimit = Double.isFinite(packet.speedLimit()) ? Math.max(0, packet.speedLimit()) : 0;
        pattern = Double.isNaN(packet.pattern()) ? Double.POSITIVE_INFINITY : Math.max(0, packet.pattern());
        if (net.createtraincontrol.train.TrainProtection.bell(ats, packet.ats())) {
            play(net.createtraincontrol.registry.CTTrains.ATS_BELL.getId(), MasconClientConfig.ATS_VOLUME.get().floatValue());
        }
        ats = packet.ats();
        // The same station a tenth of a second on: the pin glides there. Another station, or none before, is shown at once.
        double shown = packet.station().equals(ahead.station()) && Double.isFinite(ahead.distance()) ? stationDistance() : packet.stationDistance();
        ahead = new Ahead(packet.station(), packet.stationDistance(), shown, System.nanoTime(), packet.limit(), packet.nextLimit(), packet.nextLimitWarning(), packet.grade(),
            packet.signal(), packet.signalDistance());
        if (packet.sequence() >= sentSequence) {
            reverser = packet.reverser();
        }
        receivedAt = System.nanoTime();
        if ((packet.failsafe() || !packet.active()) && packet.sequence() >= sentSequence) {
            armed = false;
            desired = emergencyLatched || packet.notch() == MasconNotch.EMERGENCY ? MasconNotch.EMERGENCY : -8;
        } else if (packet.notch() == MasconNotch.EMERGENCY && packet.sequence() >= sentSequence && !emergencyReleaseRequested) {
            desired = MasconNotch.EMERGENCY;
        }
        if (packet.notch() == MasconNotch.EMERGENCY) {
            emergencyLatched = true;
        } else if (packet.notch() == -8 && desired == -8 && packet.active() && !packet.failsafe() && packet.sequence() >= sentSequence) {
            emergencyLatched = false;
            emergencyReleaseRequested = false;
        }
    }

    private static void reset() {
        pendingKeys.clear();
        speedReceived = 0;
        previousSpeed = targetSpeed = 0;
        pattern = Double.POSITIVE_INFINITY;
        ats = 0;
        ahead = Ahead.NONE;
        cutOut = false;
        controlled = null;
        nativeCab = null;
        controls = null;
        trainId = null;
        desired = acknowledged = 0;
        reverser = 1;
        accepted = assisted = armed = suspended = hadDevice = calibrating = false;
        emergencyLatched = false;
        emergencyReleaseRequested = false;
        previousHardwareNotch = Integer.MIN_VALUE;
        captured.clear();
        sentNotch = Integer.MIN_VALUE;
        tascKnown = false;
        joystick = -1;
    }

    private static int findJoystick() {
        if (!MasconClientConfig.ZUIKI.get()) {
            return -1;
        }
        int selected = MasconClientConfig.JOYSTICK.get();
        for (int id = 0; id <= GLFW.GLFW_JOYSTICK_LAST; id++) {
            if (selected >= 0 && selected != id || !GLFW.glfwJoystickPresent(id)) {
                continue;
            }
            String name = GLFW.glfwGetJoystickName(id);
            String normalized = name == null ? "" : name.toLowerCase(Locale.ROOT);
            if (selected == id || normalized.contains("zuiki") || normalized.contains("mascon") || normalized.contains("one handle")) {
                return id;
            }
        }
        return -1;
    }

    /** Whether this button of the controller is down; false without a controller or an assigned button. */
    private static boolean button(int index) {
        java.nio.ByteBuffer buttons = joystick < 0 || index < 0 ? null : GLFW.glfwGetJoystickButtons(joystick);
        return buttons != null && index < buttons.remaining() && buttons.get(index) == GLFW.GLFW_PRESS;
    }

    private static float axis() {
        FloatBuffer axes = joystick < 0 ? null : GLFW.glfwGetJoystickAxes(joystick);
        int index = MasconClientConfig.AXIS.get();
        return axes == null || index >= axes.remaining() ? Float.NaN : axes.get(index);
    }

    public static void tick(ClientTickEvent.Post event) {
        ticks++;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !MasconClientConfig.ENABLED.get() || !TrainTraction.enabled()) {
            if (trainId != null) {
                release();
                reset();
            }
            return;
        }
        var entity = ControlsHandler.getContraption();
        boolean cab = entity instanceof CarriageContraptionEntity && ((CarriageContraptionEntity)entity).getCarriage() != null
            && ControlsHandler.getControlsPos() != null;
        if (!cab) {
            nativeCab = null;
        }
        if (!cab || !(entity instanceof CarriageContraptionEntity carriage) || !TrainTraction.managed(carriage.getCarriage().train)) {
            // No cab, or a train without this mod's power: Create's own controls and display serve it.
            if (cab) {
                explain((CarriageContraptionEntity)entity);
            }
            release();
            controlled = null;
            controls = null;
            trainId = null;
            accepted = assisted = false;
        } else if (controlled != carriage || !ControlsHandler.getControlsPos().equals(controls)) {
            release();
            controlled = carriage;
            controls = ControlsHandler.getControlsPos();
            trainId = carriage.getCarriage().train.id;
            desired = acknowledged = 0;
            reverser = 1;
            accepted = assisted = armed = false;
            emergencyLatched = false;
            emergencyReleaseRequested = false;
            acknowledgedSequence = 0;
            speedReceived = 0;
            previousSpeed = targetSpeed = 0;
            pattern = Double.POSITIVE_INFINITY;
            ats = 0;
            ahead = Ahead.NONE;
            cutOut = false;
            tascKnown = false;
            sentNotch = Integer.MIN_VALUE;
            drainKeys();
            KeyMapping.releaseAll();
        }
        while (consume(TASC)) {
            if (trainId == null || mc.screen != null || !mc.isWindowActive()) {
                continue;
            }
            MasconClientConfig.TASC.set(!MasconClientConfig.TASC.get());
            MasconClientConfig.SPEC.save();
            mc.player.displayClientMessage(text(MasconClientConfig.TASC.get() ? "tasc_on" : "tasc_off"), true);
        }
        if (consume(EXIT) && trainId != null) {
            exit();
            return;
        }
        if (trainId != null && (!tascKnown || sentTasc != MasconClientConfig.TASC.get() || ticks % 20 == 0)) {
            sentTasc = MasconClientConfig.TASC.get();
            tascKnown = true;
            PacketDistributor.sendToServer(new net.createtraincontrol.train.TascSettingsPacket(controlled.getId(), controls, sentTasc));
        }
        boolean blocked = mc.screen != null || !mc.isWindowActive();
        Train train = train();
        boolean assistance = train != null && desired != MasconNotch.EMERGENCY && acknowledged != MasconNotch.EMERGENCY
            && (train.navigation.destination != null || train.runtime.getSchedule() != null && !train.runtime.paused);
        if (blocked || assistance) {
            if (!suspended) {
                release();
            }
            suspended = true;
            desired = emergencyLatched ? MasconNotch.EMERGENCY : -8;
            emergencyReleaseRequested = false;
            armed = false;
            drainKeys();
            return;
        }
        if (suspended) {
            accepted = false;
            sentNotch = Integer.MIN_VALUE;
        }
        suspended = false;
        int found = findJoystick();
        if (found != joystick) {
            armed = false;
            unknownTicks = 0;
            previousHardwareNotch = Integer.MIN_VALUE;
            if (joystick >= 0 || found >= 0 && trainId != null) {
                desired = emergencyLatched ? MasconNotch.EMERGENCY : -8;
            }
            joystick = found;
        }
        hadDevice |= joystick >= 0;
        while (consume(CALIBRATE)) {
            calibrate();
        }
        int before = desired;
        boolean emergency = consume(EMERGENCY);
        boolean neutral = consume(NEUTRAL);
        if (trainId == null) {
            drainKeys();
            return;
        }
        boolean door = false;
        while (consume(DOOR)) {
            door = true;
        }
        // The controller's button counts once per press, like the key.
        boolean doorButton = button(MasconClientConfig.DOOR_BUTTON.get());
        door |= doorButton && !doorButtonDown;
        doorButtonDown = doorButton;
        if (door) {
            // The server decides: the doors of a standing train open or close, and it answers on the action bar.
            PacketDistributor.sendToServer(new net.createtraincontrol.train.TrainDoorPacket(controlled.getId(), controls));
        }
        if (joystick >= 0) {
            int notch = MasconNotch.decode(axis(), MasconClientConfig.CENTERS.get(), MasconClientConfig.INVERT.get());
            if (notch == 0) {
                armed = true;
            }
            if (notch == Integer.MIN_VALUE) {
                if (++unknownTicks >= 3) {
                    armed = false;
                    desired = emergencyLatched ? MasconNotch.EMERGENCY : -8;
                }
            } else {
                unknownTicks = 0;
                desired = notch == MasconNotch.EMERGENCY ? notch : armed && !calibrating ? notch : -8;
                if (emergencyLatched) {
                    if ((armed && !calibrating && notch != MasconNotch.EMERGENCY
                        && previousHardwareNotch != Integer.MIN_VALUE && notch != previousHardwareNotch) || neutral) {
                        emergencyReleaseRequested = true;
                    }
                    desired = emergencyReleaseRequested ? -8 : MasconNotch.EMERGENCY;
                }
                previousHardwareNotch = notch;
            }
            consume(POWER);
            consume(BRAKE);
        } else {
            while (consume(POWER)) {
                if (emergencyLatched) {
                    desired = -8;
                    emergencyReleaseRequested = true;
                } else {
                    desired = Math.min(5, desired + 1);
                }
            }
            while (consume(BRAKE)) {
                desired = Math.max(MasconNotch.EMERGENCY, desired - 1);
            }
            // The presses above arrive as events; a key that stays down is read from the keyboard itself, so a missed
            // release event cannot leave the handle moving.
            powerHeld = down(POWER) ? powerHeld + 1 : 0;
            brakeHeld = down(BRAKE) ? brakeHeld + 1 : 0;
            // Both keys down cancel each other, and a held key never releases EB.
            if (!emergencyLatched && Math.min(powerHeld, brakeHeld) == 0
                && MasconNotch.repeats(Math.max(powerHeld, brakeHeld), MasconClientConfig.HOLD_DELAY.get(), MasconClientConfig.HOLD_INTERVAL.get())) {
                desired = MasconNotch.hold(desired, powerHeld > 0 ? 1 : -1);
            }
            if (neutral) {
                requestNeutral();
            }
        }
        if (emergency) {
            desired = MasconNotch.EMERGENCY;
            emergencyReleaseRequested = false;
        }
        if (desired == MasconNotch.EMERGENCY) {
            emergencyLatched = true;
        }
        while (consume(ATS)) {
            // Only a working unit can be cut out; one already cut out can always be cut back in.
            if (cutOut || ats != 0) {
                cutOut = !cutOut;
                mc.player.displayClientMessage(text(cutOut ? "ats_cut_out" : "ats_cut_in"), true);
            }
        }
        if (consume(REVERSE) && desired == 0 && Math.abs(train.speed) < 1e-4) {
            reverser *= -1;
            play("reverser");
        }
        if (calibrating) {
            desired = -8;
        }
        play(MasconNotch.handleSound(before, desired));
        int outgoing = desired == MasconNotch.EMERGENCY ? MasconNotch.EMERGENCY
            : emergencyLatched ? emergencyReleaseRequested ? -8 : MasconNotch.EMERGENCY : accepted ? desired : 0;
        // Without a session the server only answers, so the speed on the dial during station assistance arrives at this rate.
        if (outgoing != sentNotch || reverser != sentReverser || ticks % (accepted ? 5 : 2) == 0) {
            sentNotch = outgoing;
            sentReverser = reverser;
            sentSequence = ++sequence;
            PacketDistributor.sendToServer(new MasconInputPacket(controlled.getId(), controls, outgoing, reverser, false, sentSequence, cutOut));
        }
    }

    /** Tells the driver of a train that has this mod's equipment but no power for it why the handle is not there. */
    private static void explain(CarriageContraptionEntity entity) {
        var view = TrainTraction.monitorView(entity.getCarriage().train.id);
        if (nativeCab == entity || view == null || !view.enabled() || view.powered() || view.nominalSpeed() <= 0) {
            return;
        }
        nativeCab = entity;
        Minecraft.getInstance().player.displayClientMessage(text("native_drive"), true);
    }

    private static void requestNeutral() {
        desired = emergencyLatched ? -8 : 0;
        emergencyReleaseRequested = emergencyLatched;
    }

    private static void release() {
        if (controlled != null && controls != null && trainId != null && Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(new MasconInputPacket(controlled.getId(), controls, -8, reverser, true, ++sequence, false));
        }
    }

    public static void exit() {
        var entity = ControlsHandler.getContraption();
        var pos = ControlsHandler.getControlsPos();
        release();
        if (entity != null && pos != null) {
            int id = entity.getId();
            ControlsHandler.stopControlling();
            net.createmod.catnip.platform.CatnipServices.NETWORK.sendToServer(
                new com.simibubi.create.content.contraptions.actors.trainControls.ControlsInputPacket(java.util.Set.of(), false, id, pos, true));
        }
        reset();
        MasconInputGuard.returnToWorld();
    }

    public static boolean exitKey(InputEvent.Key event) {
        return event.getAction() == GLFW.GLFW_PRESS && EXIT.matches(event.getKey(), event.getScanCode());
    }

    public static void mouseButton(int button) {
        if (EXIT.matchesMouse(button)) {
            exit();
            return;
        }
        if (EMERGENCY.matchesMouse(button)) {
            emergencyNow();
            return;
        }
        for (var key : List.of(POWER, BRAKE, NEUTRAL, REVERSE, CALIBRATE, TASC, ATS, DOOR)) {
            if (key.matchesMouse(button)) { pendingKeys.merge(key, 1, (count, added) -> Math.min(16, count + added)); }
        }
    }

    public static boolean emergencyKey(InputEvent.Key event) {
        return event.getAction() == GLFW.GLFW_PRESS && EMERGENCY.matches(event.getKey(), event.getScanCode());
    }

    public static void emergencyNow() {
        if (!(ControlsHandler.getContraption() instanceof CarriageContraptionEntity entity) || entity.getCarriage() == null
            || ControlsHandler.getControlsPos() == null) {
            return;
        }
        controlled = entity;
        controls = ControlsHandler.getControlsPos();
        trainId = entity.getCarriage().train.id;
        play(MasconNotch.handleSound(desired, MasconNotch.EMERGENCY));
        desired = MasconNotch.EMERGENCY;
        emergencyLatched = true;
        emergencyReleaseRequested = false;
        suspended = false;
        sentSequence = ++sequence;
        PacketDistributor.sendToServer(new MasconInputPacket(entity.getId(), controls, desired, reverser, false, sentSequence, cutOut));
    }

    /** A recorded handle sound. */
    private static void play(String name) {
        if (name != null) {
            play(net.createtraincontrol.registry.CTTrains.HANDLE.get(name).getId(), MasconClientConfig.HANDLE_VOLUME.get().floatValue());
        }
    }

    /** A cab sound, heard by the driver only and at the same level wherever the camera is. */
    private static void play(net.minecraft.resources.ResourceLocation sound, float volume) {
        if (volume > 0) {
            Minecraft.getInstance().getSoundManager().play(new net.minecraft.client.resources.sounds.SimpleSoundInstance(
                sound, net.minecraft.sounds.SoundSource.NEUTRAL, volume, 1,
                net.minecraft.client.resources.sounds.SoundInstance.createUnseededRandom(), false, 0,
                net.minecraft.client.resources.sounds.SoundInstance.Attenuation.NONE, 0, 0, 0, true));
        }
    }

    /** Whether the key or mouse button bound to this action is physically down now. */
    private static boolean down(KeyMapping key) {
        var input = key.getKey();
        long window = Minecraft.getInstance().getWindow().getWindow();
        if (input.getValue() < 0) {
            return false;
        }
        return switch (input.getType()) {
            case KEYSYM -> com.mojang.blaze3d.platform.InputConstants.isKeyDown(window, input.getValue());
            case MOUSE -> GLFW.glfwGetMouseButton(window, input.getValue()) == GLFW.GLFW_PRESS;
            case SCANCODE -> false;
        };
    }

    private static void drainKeys() {
        powerHeld = 0;
        brakeHeld = 0;
        pendingKeys.clear();
        for (var key : List.of(POWER, BRAKE, NEUTRAL, EMERGENCY, REVERSE, CALIBRATE, EXIT, TASC, ATS, DOOR)) {
            while (key.consumeClick()) {
                // Discard input collected while a menu or another control context owns it.
            }
        }
    }

    private static void calibrate() {
        var mc = Minecraft.getInstance();
        if (joystick < 0 || !Float.isFinite(axis()) || train() != null && Math.abs(train().speed) > 1e-4) {
            mc.player.displayClientMessage(text("calibration_unavailable"), true);
            return;
        }
        if (!calibrating) {
            captured.clear();
            calibrating = true;
        } else {
            float value = MasconClientConfig.INVERT.get() ? -axis() : axis();
            captured.add((int)Math.round((value + 1) * 127.5));
        }
        if (captured.size() == 15) {
            boolean reverse = captured.getFirst() > captured.getLast();
            List<Integer> values = captured.stream().map(v -> reverse ? 255 - v : v).toList();
            boolean valid = true;
            for (int i = 1; i < values.size(); i++) {
                valid &= values.get(i) - values.get(i - 1) >= 3;
            }
            if (valid) {
                MasconClientConfig.CENTERS.set(values);
                MasconClientConfig.INVERT.set(MasconClientConfig.INVERT.get() ^ reverse);
                MasconClientConfig.SPEC.save();
            }
            calibrating = false;
            armed = false;
            mc.player.displayClientMessage(text(valid ? "calibration_done" : "calibration_failed"), true);
            captured.clear();
            return;
        }
        mc.player.displayClientMessage(text("calibration_step", MasconNotch.label(captured.size() - 9)), true);
    }

    public static Component text(String key, Object... args) {
        return Component.translatable("mascon." + CreateTrainControl.MOD_ID + "." + key, args);
    }

    private static void commands(RegisterClientCommandsEvent event) {
        var command = event.getDispatcher().register(net.minecraft.commands.Commands.literal("crtmascon")
            .then(net.minecraft.commands.Commands.literal("devices").executes(context -> {
                boolean found = false;
                for (int id = 0; id <= GLFW.GLFW_JOYSTICK_LAST; id++) {
                    if (!GLFW.glfwJoystickPresent(id)) {
                        continue;
                    }
                    found = true;
                    StringBuilder values = new StringBuilder();
                    var axes = GLFW.glfwGetJoystickAxes(id);
                    for (int axis = 0; axes != null && axis < axes.remaining(); axis++) {
                        values.append(axis == 0 ? "" : " / ").append(axis).append('=').append(Math.round((axes.get(axis) + 1) * 127.5));
                    }
                    StringBuilder held = new StringBuilder();
                    var buttons = GLFW.glfwGetJoystickButtons(id);
                    for (int button = 0; buttons != null && button < buttons.remaining(); button++) {
                        if (buttons.get(button) == GLFW.GLFW_PRESS) {
                            held.append(held.isEmpty() ? "" : " / ").append(button);
                        }
                    }
                    Minecraft.getInstance().player.displayClientMessage(
                        text("device", id, GLFW.glfwGetJoystickName(id), values, held.isEmpty() ? "-" : held), false);
                }
                if (!found) {
                    Minecraft.getInstance().player.displayClientMessage(text("no_device"), false);
                }
                return 1;
            }))
            .then(net.minecraft.commands.Commands.literal("axis")
                .then(net.minecraft.commands.Commands.argument("device", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 15))
                    .then(net.minecraft.commands.Commands.argument("axis", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 31))
                        .executes(context -> {
                            MasconClientConfig.JOYSTICK.set(com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "device"));
                            MasconClientConfig.AXIS.set(com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "axis"));
                            MasconClientConfig.SPEC.save();
                            armed = false;
                            calibrating = false;
                            captured.clear();
                            Minecraft.getInstance().player.displayClientMessage(text("axis_selected"), false);
                            return 1;
                        }))))
            .then(net.minecraft.commands.Commands.literal("door")
                .then(net.minecraft.commands.Commands.argument("button", com.mojang.brigadier.arguments.IntegerArgumentType.integer(-1, 63))
                    .executes(context -> {
                        MasconClientConfig.DOOR_BUTTON.set(com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "button"));
                        MasconClientConfig.SPEC.save();
                        Minecraft.getInstance().player.displayClientMessage(text("door_button_selected"), false);
                        return 1;
                    })))
            .then(net.minecraft.commands.Commands.literal("auto").executes(context -> {
                MasconClientConfig.JOYSTICK.set(-1);
                MasconClientConfig.SPEC.save();
                armed = false;
                Minecraft.getInstance().player.displayClientMessage(text("auto_selected"), false);
                return 1;
            }))
            .then(net.minecraft.commands.Commands.literal("cancel").executes(context -> {
                calibrating = false;
                captured.clear();
                armed = false;
                Minecraft.getInstance().player.displayClientMessage(text("calibration_cancelled"), false);
                return 1;
            })));
        net.createtraincontrol.registry.LegacyIds.command(event.getDispatcher(), command, "cfsmascon");
    }
}
