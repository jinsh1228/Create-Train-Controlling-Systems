package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.UUID;
import com.google.gson.JsonParser;
import com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension;
import net.createfrontier.CreateFrontier;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.TrainTraction;
import net.createtraincontrol.train.sound.DriveSoundState;
import net.createtraincontrol.train.sound.TrainSoundPacket;
import net.createtraincontrol.train.sound.VvvfProfile;
import net.createtraincontrol.train.sound.VvvfSynth;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class VvvfSoundGameTests {
    private static ByteBuffer buffer(int frames) {
        return ByteBuffer.allocate(frames * 2).order(ByteOrder.LITTLE_ENDIAN);
    }

    @GameTest(template = "test_empty")
    public static void audioIsIndependentOfBufferSplitsAndControlRestarts(GameTestHelper h) {
        for (var profile : java.util.List.of(VvvfProfile.GTO, VvvfProfile.IGBT, VvvfProfile.SIC)) {
            var whole = new VvvfSynth(profile);
            var divided = new VvvfSynth(profile);
            var a = buffer(80_000);
            var b = buffer(80_000);
            for (var control : java.util.List.of(new VvvfSynth.Control(12, 1, true), new VvvfSynth.Control(12, 0, false),
                new VvvfSynth.Control(12, .8, true), new VvvfSynth.Control(-12, .4, true))) {
                whole.render(a, 20_000, control);
                for (int frames : new int[] {1, 17, 1301, 5000, 13_681}) {
                    divided.render(b, frames, control);
                }
            }
            h.assertTrue(Arrays.equals(a.array(), b.array()) && whole.samples() == 80_000,
                "Audio state and phase survive arbitrary stream boundaries and repeated power changes");
            int last = a.getShort(0);
            int maximum = 0;
            for (int i = 2; i < a.position(); i += 2) {
                int sample = a.getShort(i);
                maximum = Math.max(maximum, Math.abs(sample));
                h.assertTrue(Math.abs(sample - last) < 20_000, "No full-scale discontinuity at a control or PWM transition");
                last = sample;
            }
            h.assertTrue(maximum > 1000 && maximum < 32767, "The independent synth produces bounded, non-silent PCM");
            var tail = buffer(30_000);
            whole.render(tail, 30_000, new VvvfSynth.Control(12, 0, false));
            for (int i = 50_000; i < tail.position(); i += 2) {
                h.assertTrue(Math.abs(tail.getShort(i)) <= 1, "Electrical tone fades to silence while coasting");
            }
        }
        h.succeed();
    }


    @GameTest(template = "test_empty")
    public static void sicV7ReferenceToneTracksRealSpeedAndKeepsPcmContinuous(GameTestHelper h) {
        var reference = new VvvfSynth(VvvfProfile.SIC, 7904);
        var divided = new VvvfSynth(VvvfProfile.SIC, 7904);
        var referenceV7 = new net.createtraincontrol.client.sound.SicV7Audio(7904);
        var dividedV7 = new net.createtraincontrol.client.sound.SicV7Audio(7904);
        var full = buffer(VvvfSynth.SAMPLE_RATE);
        var fragments = buffer(VvvfSynth.SAMPLE_RATE);
        double previousHz = 0;
        for (var control : java.util.List.of(
            new VvvfSynth.Control(2.2, .85, true),
            new VvvfSynth.Control(9.3, .85, true),
            new VvvfSynth.Control(9.3, .70, true, true),
            new VvvfSynth.Control(4.0, .70, true, true),
            new VvvfSynth.Control(0, 0, false))) {
            full.clear();
            fragments.clear();
            reference.render(full, VvvfSynth.SAMPLE_RATE, control);
            referenceV7.mix(full, VvvfSynth.SAMPLE_RATE, control, 1);
            for (int frames : new int[] {1, 17, 16367, 27715}) {
                divided.render(fragments, frames, control);
                dividedV7.mix(fragments, frames, control, 1);
            }
            h.assertTrue(Arrays.equals(full.array(), fragments.array()),
                "V7's harmonic and PWM phases survive arbitrary PCM splits and control changes");
            double targetHz = 2 * (.65 + 4.266 * control.speedMps());
            h.assertTrue(Math.abs(referenceV7.mainFrequencyHz() - targetHz) < .025,
                "V7 main pitch follows speed instead of a fixed reference-audio timeline");
            if (control.braking() && control.speedMps() < 5) {
                h.assertTrue(referenceV7.mainFrequencyHz() < previousHz,
                    "Regenerative braking brings the V7 harmonic family down with speed");
            }
            previousHz = referenceV7.mainFrequencyHz();
            int peak = 0;
            for (int offset = 0; offset < full.position(); offset += 2) {
                peak = Math.max(peak, Math.abs(full.getShort(offset)));
            }
            h.assertTrue(peak < 32767, "The V7 mixer leaves 16-bit headroom");
            if (control.powered()) {
                h.assertTrue(peak > 300, "The V7 motor and inverter remain audible");
            } else {
                h.assertTrue(Math.abs(full.getShort(full.capacity() - 2)) <= 1,
                    "Stopped and unpowered V7 audio eventually falls to silence");
            }
        }
        var inverter = new VvvfSynth(VvvfProfile.SIC, 112);
        var noMotor = new net.createtraincontrol.client.sound.SicV7Audio(112);
        var pwmOnly = buffer(10_000);
        var powered = new VvvfSynth.Control(9, .9, true, false);
        inverter.render(pwmOnly, 10_000, powered);
        noMotor.mix(pwmOnly, 10_000, powered, 0);
        boolean inverterAudible = false;
        for (int offset = 0; offset < pwmOnly.position(); offset += 2) {
            inverterAudible |= pwmOnly.getShort(offset) != 0;
        }
        h.assertTrue(inverterAudible,
            "Disabling V7 motor harmonics does not mute the SiC inverter");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void synchronousBandsHaveHysteresisAndReverseUsesTheSamePitch(GameTestHelper h) {
        var profile = VvvfProfile.GTO;
        var synth = new VvvfSynth(profile);
        var scratch = buffer(20_000);
        for (double frequency : new double[] {20.2, 21.1, 20.1, 19}) {
            scratch.clear();
            synth.render(scratch, 20_000, new VvvfSynth.Control(frequency / profile.hzPerMps(), 0, false));
            int expected = frequency == 20.2 || frequency == 19 ? 0 : 1;
            h.assertTrue(synth.band() == expected, "Band switching retains history instead of chattering at the boundary");
        }
        var forward = buffer(12_000);
        var backward = buffer(12_000);
        new VvvfSynth(profile).render(forward, 12_000, new VvvfSynth.Control(16, .7, true));
        new VvvfSynth(profile).render(backward, 12_000, new VvvfSynth.Control(-16, .7, true));
        h.assertTrue(Arrays.equals(forward.array(), backward.array()), "Reverse does not feed a negative audio frequency");
        var igbt = buffer(12_000);
        new VvvfSynth(VvvfProfile.IGBT).render(igbt, 12_000, new VvvfSynth.Control(16, .7, true));
        h.assertTrue(!Arrays.equals(forward.array(), igbt.array()), "GTO and IGBT control profiles produce different PCM");
        var first = buffer(12_000);
        var second = buffer(12_000);
        new VvvfSynth(profile, 1).render(first, 12_000, new VvvfSynth.Control(16, .7, true));
        new VvvfSynth(profile, 2).render(second, 12_000, new VvvfSynth.Control(16, .7, true));
        h.assertTrue(!Arrays.equals(first.array(), second.array()), "Separate trains do not share identical oscillator phases");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void shippedProfilesMatchDefaultsAndRejectInvalidValues(GameTestHelper h) {
        for (String name : new String[] {"gto", "igbt", "sic"}) {
            try (var stream = VvvfSoundGameTests.class.getResourceAsStream("/assets/create_train_controlling_systems/vvvf_profiles/" + name + ".json")) {
                var json = JsonParser.parseReader(new java.io.InputStreamReader(java.util.Objects.requireNonNull(stream), java.nio.charset.StandardCharsets.UTF_8));
                h.assertTrue(VvvfProfile.read(json).equals(name.equals("sic") ? VvvfProfile.SIC : name.equals("igbt") ? VvvfProfile.IGBT : VvvfProfile.GTO), "Bundled resource and safe fallback agree");
                json.getAsJsonObject().addProperty("hz_per_mps", Double.NaN);
                boolean rejected = false;
                try {
                    VvvfProfile.read(json);
                } catch (IllegalArgumentException failure) {
                    rejected = true;
                }
                h.assertTrue(rejected, "Non-finite sound parameters cannot reach the audio thread");
            } catch (java.io.IOException failure) {
                throw new IllegalStateException(failure);
            }
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void soundUsesElectricTractionRatherThanAccelerationOrAuxiliaryLoad(GameTestHelper h) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState(), motor);
        TrainTraction.update(h.getLevel(), rig.train());
        var state = TrainTraction.state(rig.train());
        var assembly = state.assembly;
        // As a train that has stood under live catenary, not one just entering it.
        state.supplyFactor = 1;
        state.supplyReadingTick = TrainTraction.currentTick();
        state.demandUntil = TrainTraction.currentTick() - 1;
        state.reading = new TrainTraction.Reading(3000, 2000, 0, TrainTraction.currentTick());
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(DriveSoundState.decode(state.soundCode).mode() == DriveSoundState.COAST
            && DriveSoundState.decode(state.soundCode).load() == 0, "Hotel power is not VVVF traction");
        rig.train().speed = .2;
        rig.train().targetSpeed = 1;
        state.demandUntil = TrainTraction.currentTick() + 3;
        state.reading = new TrainTraction.Reading(3000, 546_000, 500_000 / .92, TrainTraction.currentTick());
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(DriveSoundState.decode(state.soundCode).mode() == DriveSoundState.TRACTION
            && DriveSoundState.decode(state.soundCode).load() > 0, "Real electric drive power enables the sound even without measured acceleration");
        state.reading = new TrainTraction.Reading(1500, 2000, 0, TrainTraction.currentTick());
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(DriveSoundState.decode(state.soundCode).equals(DriveSoundState.SILENT), "Low voltage stops the electric tone");
        ((ICEETrainExtension)rig.train()).getElectricTrainData().hasCreativeSource = true;
        TrainTraction.update(h.getLevel(), rig.train());
        h.assertTrue(DriveSoundState.decode(state.soundCode).mode() == DriveSoundState.TRACTION && state.assembly == assembly,
            "Existing creative traction works and audio updates do not recapture assembly mass or performance");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void soundPacketKeepsQuantizedStateAndIgnoresOlderUpdates(GameTestHelper h) {
        var packet = new TrainSoundPacket(UUID.randomUUID(), 10, DriveSoundState.of(true, true, .75, .9), "gto", 17.25);
        var buffer = new RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), h.getLevel().registryAccess());
        try {
            TrainSoundPacket.CODEC.encode(buffer, packet);
            h.assertTrue(buffer.readableBytes() == 39, "Sound control carries real speed in a bounded payload rather than PCM or block data");
            var decoded = TrainSoundPacket.CODEC.decode(buffer);
            h.assertTrue(decoded.equals(packet), "Sound state round trips through the actual network codec");
            TrainSoundPacket.accept(decoded);
            TrainSoundPacket.accept(new TrainSoundPacket(packet.train(), 9, DriveSoundState.SILENT));
            TrainSoundPacket.accept(new TrainSoundPacket(packet.train(), 10, DriveSoundState.SILENT));
            h.assertTrue(TrainSoundPacket.client(packet.train()).equals(packet.state()), "An older update cannot undo a new control state");
            h.assertTrue(TrainSoundPacket.speedMps(packet.train()) == 17.25,
                "The first speed is authoritative and older or duplicate packets cannot roll it back");
        } finally {
            buffer.release();
            TrainSoundPacket.clear();
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void soundSpeedInterpolatesAccelerationBrakingAndStopsWithoutExtrapolation(GameTestHelper h) {
        long now = 1_000_000_000L;
        var drive = DriveSoundState.of(true, true, 1, 1);
        var rising = new TrainSoundPacket.Receipt(2, drive, now, "gto", 10, 10.2);
        var falling = new TrainSoundPacket.Receipt(4, DriveSoundState.decode(DriveSoundState.braking(1)), now, "sic", 10.2, 10);
        h.assertTrue(rising.speedMps(now) == 10 && Math.abs(rising.speedMps(now + 50_000_000L) - 10.1) < 1e-10
            && rising.speedMps(now + 100_000_000L) == 10.2,
            "Two-tick speed packets interpolate through the interval instead of stepping or depending on Create's stale client train speed");
        h.assertTrue(Math.abs(falling.speedMps(now + 50_000_000L) - 10.1) < 1e-10
            && falling.speedMps(now + 10_000_000_000L) == 10,
            "Braking follows the same interpolation and a missing update does not extrapolate indefinitely");
        var stopped = new TrainSoundPacket.Receipt(6, DriveSoundState.SILENT, now, "igbt", .1, 0);
        h.assertTrue(stopped.speedMps(now + 100_000_000L) == 0 && stopped.speedMps(now - 1) == .1,
            "Stopping reaches exactly zero without a negative pitch or a residual invented speed");
        for (double invalid : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            h.assertTrue(new TrainSoundPacket(UUID.randomUUID(), 1, drive, "sic", invalid).speedMps() == 0,
                "Non-finite speed never reaches a PCM oscillator");
        }
        h.assertTrue(new TrainSoundPacket(UUID.randomUUID(), 1, drive, "igbt", -12).speedMps() == 12,
            "Reverse travel uses the same wheel-speed magnitude");
        h.succeed();
    }
    @GameTest(template = "test_empty")
    public static void threePhasePwmFollowsTractionAndRegenerativeBrake(GameTestHelper h) {
        for (var profile : java.util.List.of(VvvfProfile.GTO, VvvfProfile.IGBT, VvvfProfile.SIC)) {
            var whole = new VvvfSynth(profile, 3104);
            var split = new VvvfSynth(profile, 3104);
            var single = buffer(12_000);
            var chunks = buffer(12_000);
            var traction = VvvfSynth.Control.from(12, new DriveSoundState(DriveSoundState.TRACTION, 26, 32));
            var braking = VvvfSynth.Control.from(12, new DriveSoundState(DriveSoundState.BRAKE, 26, 32));
            h.assertTrue(traction.powered() && !traction.braking() && braking.powered() && braking.braking(),
                "PWM control uses the existing 0.15.0 braking mode rather than a separate protocol");
            whole.render(single, 6_000, traction);
            whole.render(single, 6_000, braking);
            for (int frames : new int[] {1, 15, 1250, 4734}) {
                split.render(chunks, frames, traction);
            }
            for (int frames : new int[] {1, 73, 1800, 4126}) {
                split.render(chunks, frames, braking);
            }
            h.assertTrue(Arrays.equals(single.array(), chunks.array()) && whole.samples() == 12_000,
                "Continuous three-phase PWM is independent of stream chunk boundaries");
            int peak = 0;
            for (int i = 0; i < single.position(); i += 2) {
                peak = Math.max(peak, Math.abs(single.getShort(i)));
            }
            h.assertTrue(peak > 200 && peak < 32767, "PWM is audible but never saturates 16bit PCM");
            var other = buffer(12_000);
            new VvvfSynth(profile, 3104).render(other, 12_000, traction);
            h.assertTrue(!Arrays.equals(single.array(), other.array()),
                "Braking transition produces a different waveform from uninterrupted traction");
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void pwmReachesEveryPulseBandInBothDirections(GameTestHelper h) {
        for (var profile : java.util.List.of(VvvfProfile.GTO, VvvfProfile.IGBT, VvvfProfile.SIC)) {
            var synth = new VvvfSynth(profile, 22);
            var scratch = buffer(100_000);
            for (int band = 0; band < profile.bands().size(); band++) {
                scratch.clear();
                double speed = (profile.bands().get(band).fromHz() + 2 - profile.startHz()) / profile.hzPerMps();
                synth.render(scratch, 100_000, new VvvfSynth.Control(speed, 0, false));
                h.assertTrue(synth.band() == band, "PWM must honor every configured pulse band, including 9 and 3 pulses");
            }
            for (int band = profile.bands().size() - 1; band > 0; band--) {
                scratch.clear();
                double speed = (profile.bands().get(band).fromHz() - 2 - profile.startHz()) / profile.hzPerMps();
                synth.render(scratch, 100_000, new VvvfSynth.Control(speed, 0, false));
                h.assertTrue(synth.band() == band - 1, "Deceleration returns through all configured pulse bands");
            }
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void pwmProfileCompatibilityAndBufferLimits(GameTestHelper h) {
        try (var stream = VvvfSoundGameTests.class.getResourceAsStream("/assets/create_train_controlling_systems/vvvf_profiles/gto.json")) {
            var json = JsonParser.parseReader(new java.io.InputStreamReader(java.util.Objects.requireNonNull(stream), java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            json.addProperty("model", "spectral_pwm");
            json.remove("start_hz");
            json.remove("carrier_jitter_hz");
            var legacy = VvvfProfile.read(json);
            h.assertTrue(legacy.startHz() == 0 && legacy.carrierJitterHz() == 0,
                "Existing resource packs can retain their frequency and carrier tables");
            for (String field : new String[] {"start_hz", "carrier_jitter_hz"}) {
                json.addProperty(field, Double.POSITIVE_INFINITY);
                boolean rejected = false;
                try {
                    VvvfProfile.read(json);
                } catch (IllegalArgumentException failure) {
                    rejected = true;
                }
                h.assertTrue(rejected, "Non-finite PWM controls cannot enter an audio stream");
                json.remove(field);
            }
        } catch (java.io.IOException failure) {
            throw new IllegalStateException(failure);
        }
        var synth = new VvvfSynth(VvvfProfile.GTO, 9);
        var pcm = buffer(5);
        boolean rejected = false;
        try {
            synth.render(pcm, 6, new VvvfSynth.Control(10, 1, true));
        } catch (IllegalArgumentException failure) {
            rejected = true;
        }
        h.assertTrue(rejected && pcm.position() == 0 && synth.samples() == 0,
            "Invalid buffer requests neither write PCM nor advance the oscillator");
        synth.render(pcm, 5, new VvvfSynth.Control(Double.NaN, Double.POSITIVE_INFINITY, true));
        for (int i = 0; i < 5; i++) {
            h.assertTrue(pcm.getShort(i * 2) == 0, "Invalid speed/load inputs are silent");
        }
        h.succeed();
    }


    @GameTest(template = "test_empty")
    public static void advancedPwmComparisonIsDeterministicAndBounded(GameTestHelper h) {
        h.assertTrue(VvvfProfile.GTO.pwmLevels() == 2 && VvvfProfile.IGBT.pwmLevels() == 3,
            "Default GTO and IGBT topology is 2/3 level respectively");
        for (boolean threeLevel : new boolean[] {false, true}) {
            var profile = threeLevel ? VvvfProfile.IGBT : VvvfProfile.GTO;
            var full = new net.createtraincontrol.client.sound.ConventionalPwmSynth(profile, 2011, threeLevel);
            var split = new net.createtraincontrol.client.sound.ConventionalPwmSynth(profile, 2011, threeLevel);
            var a = buffer(20_000);
            var b = buffer(20_000);
            var traction = VvvfSynth.Control.from(18, new DriveSoundState(DriveSoundState.TRACTION, 24, 32));
            var brake = VvvfSynth.Control.from(11, new DriveSoundState(DriveSoundState.BRAKE, 24, 32));
            full.render(a, 10_000, traction);
            full.render(a, 10_000, brake);
            for (int n : new int[] {1, 17, 159, 9823}) {
                split.render(b, n, traction);
            }
            for (int n : new int[] {2, 703, 3601, 5694}) {
                split.render(b, n, brake);
            }
            h.assertTrue(Arrays.equals(a.array(), b.array()) && full.samples() == 20_000,
                "Advanced 2/3-level PWM output is independent of stream buffer partition");
            int peak = 0, last = 0;
            for (int i = 0; i < a.position(); i += 2) {
                int value = a.getShort(i);
                peak = Math.max(peak, Math.abs(value));
                h.assertTrue(Math.abs(value - last) < 20_000, "No full-scale clicks across braking transition");
                last = value;
            }
            h.assertTrue(peak > 400 && peak < 32767, "Advanced PWM remains audible and bounded");
        }
        var a = buffer(6000);
        var b = buffer(6000);
        new net.createtraincontrol.client.sound.ConventionalPwmSynth(VvvfProfile.IGBT, 9, true).render(a, 6000,
            new VvvfSynth.Control(8, .9, true));
        new net.createtraincontrol.client.sound.ConventionalPwmSynth(VvvfProfile.IGBT, 9, false).render(b, 6000,
            new VvvfSynth.Control(8, .9, true));
        h.assertTrue(!Arrays.equals(a.array(), b.array()), "Changing 2/3-level topology changes waveforms");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void advancedCarrierJitterRespectsBothFrequencyLimits(GameTestHelper h) {
        var p = VvvfProfile.GTO;
        for (int levels : new int[] {2, 3}) {
            for (double carrier : new double[] {20, 600, 9000}) {
                var bands = java.util.List.of(new VvvfProfile.Band(0, carrier, 0, 0));
                var drifting = new VvvfProfile(p.hzPerMps(), 0, p.attackSeconds(), p.releaseSeconds(), p.slewHzPerSecond(),
                    p.gain(), p.motorGain(), p.carrierGain(), p.sidebandGain(), p.hysteresisHz(), 0, 500, bands, levels);
                var fixed = new VvvfProfile(p.hzPerMps(), 0, p.attackSeconds(), p.releaseSeconds(), p.slewHzPerSecond(),
                    p.gain(), p.motorGain(), p.carrierGain(), p.sidebandGain(), p.hysteresisHz(), 0, 0, bands, levels);
                var a = buffer(9000);
                var b = buffer(9000);
                var control = new VvvfSynth.Control(2, 1, true);
                new net.createtraincontrol.client.sound.ConventionalPwmSynth(drifting, 7, levels == 3).render(a, 9000, control);
                new net.createtraincontrol.client.sound.ConventionalPwmSynth(fixed, 7, levels == 3).render(b, 9000, control);
                for (int i = 0; i < a.position(); i += 2) {
                    h.assertTrue(Math.abs(a.getShort(i)) < 32767, "Random modulation clamped to 20-9000 Hz stays bounded");
                }
                h.assertFalse(Arrays.equals(a.array(), b.array()), "Per-cycle random modulation reaches the waveform");
            }
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void advancedPwmBandsReverseAndPowerOff(GameTestHelper h) {
        for (var p : java.util.List.of(VvvfProfile.GTO, VvvfProfile.IGBT)) {
            var synth = new net.createtraincontrol.client.sound.ConventionalPwmSynth(p, 19, p.pwmLevels() == 3);
            var pcm = buffer(100_000);
            for (int band = 0; band < p.bands().size(); band++) {
                pcm.clear();
                double speed = (p.bands().get(band).fromHz() + 2) / p.hzPerMps();
                synth.render(pcm, 100_000, new VvvfSynth.Control(speed, 0, false));
                h.assertTrue(synth.band() == band, "The new engine honors every configured pulse band while accelerating");
            }
            for (int band = p.bands().size() - 1; band > 0; band--) {
                pcm.clear();
                double speed = (p.bands().get(band).fromHz() - 2) / p.hzPerMps();
                synth.render(pcm, 100_000, new VvvfSynth.Control(speed, 0, false));
                h.assertTrue(synth.band() == band - 1, "The new engine returns through the configured bands while slowing");
            }
            var forward = buffer(40_000);
            var reverse = buffer(40_000);
            var first = new net.createtraincontrol.client.sound.ConventionalPwmSynth(p, 9, p.pwmLevels() == 3);
            var second = new net.createtraincontrol.client.sound.ConventionalPwmSynth(p, 9, p.pwmLevels() == 3);
            first.render(forward, 40_000, new VvvfSynth.Control(12, .8, true));
            second.render(reverse, 40_000, new VvvfSynth.Control(-12, .8, true));
            h.assertTrue(Arrays.equals(forward.array(), reverse.array()), "Reverse uses speed magnitude in the new engine");
            var tail = buffer(44_100);
            first.render(tail, 44_100, new VvvfSynth.Control(12, 0, false));
            for (int frame = 40_000; frame < 44_100; frame++) {
                h.assertTrue(Math.abs(tail.getShort(frame * 2)) <= 1, "Traction sound settles to silence after power removal");
            }
        }
        h.succeed();
    }


    @GameTest(template = "test_empty")
    public static void sicBandHandoffGlidesInsteadOfJumpingCarrierAndModulation(GameTestHelper h) {
        var profile = VvvfProfile.SIC;
        var synth = new VvvfSynth(profile, 3104);
        var scratch = buffer(100_000);
        double justBelow = (38 - profile.startHz() - profile.slipHz()) / profile.hzPerMps();
        double justAbove = (43 - profile.startHz() - profile.slipHz()) / profile.hzPerMps();
        synth.render(scratch, 100_000, new VvvfSynth.Control(justBelow, 1, true));

        var single = buffer(1);
        double previousCarrier = synth.carrierFrequency();
        double previousModulation = synth.modulationIndex();
        double largestCarrierStep = 0;
        double largestModulationStep = 0;
        boolean enteredSync = false;
        for (int i = 0; i < VvvfSynth.SAMPLE_RATE; i++) {
            single.clear();
            synth.render(single, 1, new VvvfSynth.Control(justAbove, 1, true));
            largestCarrierStep = Math.max(largestCarrierStep, Math.abs(synth.carrierFrequency() - previousCarrier));
            largestModulationStep = Math.max(largestModulationStep, Math.abs(synth.modulationIndex() - previousModulation));
            previousCarrier = synth.carrierFrequency();
            previousModulation = synth.modulationIndex();
            enteredSync |= synth.band() == 1;
        }
        h.assertTrue(enteredSync, "SiC PWM must enter the configured 27-pulse synchronous region");
        h.assertTrue(largestCarrierStep < .8 && largestModulationStep < .002,
            "SiC PWM must glide its carrier and modulation instead of jumping on a single sample");
        h.assertTrue(Math.abs(synth.syncPhaseError()) < .2,
            "Synchronous carrier phase locks to the electrical fundamental without restarting the oscillator");

        var large = new VvvfSynth(profile, 3104);
        var chunks = new VvvfSynth(profile, 3104);
        var unbroken = buffer(20_000);
        var separated = buffer(20_000);
        var traction = new VvvfSynth.Control(justBelow, .8, true);
        var braking = new VvvfSynth.Control(justAbove, .6, true, true);
        large.render(unbroken, 10_000, traction);
        large.render(unbroken, 10_000, braking);
        for (int count : new int[] {1, 39, 1301, 8659}) {
            chunks.render(separated, count, traction);
        }
        for (int count : new int[] {17, 1601, 8382}) {
            chunks.render(separated, count, braking);
        }
        h.assertTrue(Arrays.equals(unbroken.array(), separated.array()),
            "PWM smoothing and phase locking must remain independent of audio buffer boundaries");
        h.succeed();
    }


    @GameTest(template = "test_empty")
    public static void tickBasedTrainSpeedIsSmoothedAcrossAllPwmTypes(GameTestHelper h) {
        for (var profile : java.util.List.of(VvvfProfile.GTO, VvvfProfile.IGBT, VvvfProfile.SIC)) {
            var synth = new VvvfSynth(profile, 3401);
            var scratch = buffer(VvvfSynth.SAMPLE_RATE);
            double speed = 10;
            synth.render(scratch, VvvfSynth.SAMPLE_RATE, new VvvfSynth.Control(speed, .8, true));
            double before = synth.frequency();
            double expected = before + profile.hzPerMps() * .25;
            scratch.clear();
            synth.render(scratch, 400, new VvvfSynth.Control(speed + .25, .8, true));
            double early = synth.frequency();
            h.assertTrue(early > before && early < before + (expected - before) * .5,
                "A 20 TPS speed step cannot turn into a near-instantaneous pitch jump in the common PWM engine");
            scratch.clear();
            synth.render(scratch, VvvfSynth.SAMPLE_RATE, new VvvfSynth.Control(speed + .25, .8, true));
            h.assertTrue(Math.abs(synth.frequency() - expected) < .02,
                "Frequency smoothing eventually reaches the actual train speed without persistent detuning");
        }
        for (var profile : java.util.List.of(VvvfProfile.GTO, VvvfProfile.IGBT)) {
            var synth = new net.createtraincontrol.client.sound.ConventionalPwmSynth(profile, 3401, profile.pwmLevels() == 3);
            var scratch = buffer(VvvfSynth.SAMPLE_RATE);
            synth.render(scratch, VvvfSynth.SAMPLE_RATE, new VvvfSynth.Control(10, .8, true));
            double before = synth.frequency();
            double expected = before + profile.hzPerMps() * .25;
            scratch.clear();
            synth.render(scratch, 400, new VvvfSynth.Control(10.25, .8, true));
            h.assertTrue(synth.frequency() > before && synth.frequency() < before + (expected - before) * .5,
                "2/3-level motor acoustics must also interpolate the discrete Create train-speed steps");
            scratch.clear();
            synth.render(scratch, VvvfSynth.SAMPLE_RATE, new VvvfSynth.Control(10.25, .8, true));
            h.assertTrue(Math.abs(synth.frequency() - expected) < .02,
                "The 2/3-level engine must track the real target speed after smoothing");
        }
        h.succeed();
    }


    @GameTest(template = "test_empty")
    public static void conventionalPwmCarrierTransitionsDoNotJumpAcrossPulseBands(GameTestHelper h) {
        for (var profile : java.util.List.of(VvvfProfile.GTO, VvvfProfile.IGBT)) {
            var synth = new net.createtraincontrol.client.sound.ConventionalPwmSynth(profile, 3099,
                profile.pwmLevels() == 3);
            double boundary = profile.bands().get(1).fromHz();
            double below = (boundary - 1.5 - profile.startHz() - profile.slipHz() * .8) / profile.hzPerMps();
            double above = (boundary + 3.5 - profile.startHz() - profile.slipHz() * .8) / profile.hzPerMps();
            synth.render(buffer(VvvfSynth.SAMPLE_RATE), VvvfSynth.SAMPLE_RATE,
                new VvvfSynth.Control(below, .8, true));
            int previousBand = synth.band();
            double lastCarrier = synth.carrierFrequency();
            double largestStep = 0;
            boolean changed = false;
            var scratch = buffer(1);
            for (int frame = 0; frame < VvvfSynth.SAMPLE_RATE; frame++) {
                scratch.clear();
                synth.render(scratch, 1, new VvvfSynth.Control(above, .8, true));
                largestStep = Math.max(largestStep, Math.abs(synth.carrierFrequency() - lastCarrier));
                lastCarrier = synth.carrierFrequency();
                changed |= synth.band() > previousBand;
            }
            h.assertTrue(changed, "GTO and IGBT must enter their configured synchronous PWM band");
            h.assertTrue(largestStep < 1.3,
                "GTO and IGBT carriers must glide when PWM pulse counts change");
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void gtoAndIgbtGlideThroughEveryPwmHandoff(GameTestHelper h) {
        for (var p : java.util.List.of(VvvfProfile.GTO, VvvfProfile.IGBT)) {
            for (int band = 1; band < p.bands().size(); band++) {
                var synth = new net.createtraincontrol.client.sound.ConventionalPwmSynth(p, 3104, p.pwmLevels() == 3);
                var warmup = buffer(100_000);
                double boundary = p.bands().get(band).fromHz();
                double below = (boundary - 2 - p.startHz() - p.slipHz()) / p.hzPerMps();
                double above = (boundary + 2 - p.startHz() - p.slipHz()) / p.hzPerMps();
                synth.render(warmup, 100_000, new VvvfSynth.Control(below, 1, true));
                var single = buffer(1);
                for (boolean rising : new boolean[] {true, false}) {
                    var control = new VvvfSynth.Control(rising ? above : below, 1, true);
                    double previousCarrier = synth.carrierFrequency();
                    double previousModulation = synth.modulationIndex();
                    double carrierStep = 0;
                    double modulationStep = 0;
                    for (int i = 0; i < VvvfSynth.SAMPLE_RATE; i++) {
                        single.clear();
                        synth.render(single, 1, control);
                        carrierStep = Math.max(carrierStep, Math.abs(synth.carrierFrequency() - previousCarrier));
                        modulationStep = Math.max(modulationStep, Math.abs(synth.modulationIndex() - previousModulation));
                        previousCarrier = synth.carrierFrequency();
                        previousModulation = synth.modulationIndex();
                    }
                    h.assertTrue(synth.band() == (rising ? band : band - 1), "Every PWM boundary must be crossed in both directions");
                    h.assertTrue(carrierStep < .8 && modulationStep < .002,
                        "Carrier and modulation must glide across the handoff rather than jump in one sample");
                    h.assertTrue(Math.abs(synth.syncPhaseError()) < .2,
                        "Synchronous phase converges without resetting the oscillator");
                }
            }
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void gtoAndIgbtSmoothQuantizedPoweredLoad(GameTestHelper h) {
        for (var p : java.util.List.of(VvvfProfile.GTO, VvvfProfile.IGBT)) {
            var synth = new net.createtraincontrol.client.sound.ConventionalPwmSynth(p, 3104, p.pwmLevels() == 3);
            synth.render(buffer(44_100), 44_100, new VvvfSynth.Control(12, 1, true));
            double before = synth.loadEnvelope();
            synth.render(buffer(1), 1, new VvvfSynth.Control(12, Math.sqrt(31d / 32), true));
            h.assertTrue(Math.abs(synth.loadEnvelope() - before) < .00001,
                "A one-step server load change must not become an immediate amplitude step");
            var tail = buffer(44_100);
            synth.render(tail, 44_100, new VvvfSynth.Control(12, 0, false));
            for (int i = 40_000; i < 44_100; i++) {
                h.assertTrue(Math.abs(tail.getShort(i * 2)) <= 1,
                    "Removing power still releases the sound instead of leaving a smoothed residual tone");
            }
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void motorRotationLayerPersistsInCoastAndPreservesBufferContinuity(GameTestHelper h) {
        int frames = 8192;
        var control = new net.createtraincontrol.train.sound.VvvfSynth.Control(20, .8, true);
        var whole = java.nio.ByteBuffer.allocate(frames * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        whole.position(frames * 2);
        new net.createtraincontrol.train.sound.TractionMotorSynth().mix(whole, frames, control, .35);
        var split = java.nio.ByteBuffer.allocate(frames * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        var motor = new net.createtraincontrol.train.sound.TractionMotorSynth();
        for (int n = 512; n <= frames; n += 512) {
            split.position(n * 2);
            motor.mix(split, 512, control, .35);
        }
        h.assertTrue(java.util.Arrays.equals(whole.array(), split.array()), "Motor phase is independent of PCM buffer boundaries");
        var coast = java.nio.ByteBuffer.allocate(44100 * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        coast.position(coast.capacity());
        motor.mix(coast, 44100, new net.createtraincontrol.train.sound.VvvfSynth.Control(-20, 0, false), .35);
        long energy = 0;
        for (int n = coast.capacity() / 2; n < coast.capacity(); n += 2) {
            int value = coast.getShort(n);
            energy += (long)value * value;
            h.assertTrue(Math.abs(value) < 32000, "Coasting motor PCM is bounded");
        }
        h.assertTrue(energy > 1_000_000, "A rotating unpowered motor still has a quiet mechanical whine");
        var stopped = java.nio.ByteBuffer.allocate(44100 * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        stopped.position(stopped.capacity());
        motor.mix(stopped, 88200, net.createtraincontrol.train.sound.VvvfSynth.SILENT, .35);
        h.assertTrue(Math.abs(stopped.getShort(stopped.capacity() - 2)) <= 1, "Stopped motors decay to silence");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void sicV7RespectsMotorVolumeAndKeepsQuietCoastingRotation(GameTestHelper h) {
        // V7 always reshapes the inverter PCM, so the motor volume is checked on a coasting train, whose inverter is silent.
        var coasting = new VvvfSynth.Control(10, 0, false);
        var muted = new net.createtraincontrol.client.sound.SicV7Audio(7904);
        var pcm = buffer(VvvfSynth.SAMPLE_RATE);
        pcm.position(pcm.capacity());
        muted.mix(pcm, VvvfSynth.SAMPLE_RATE, coasting, 0);
        for (int n = 0; n < pcm.capacity(); n += 2) {
            h.assertTrue(pcm.getShort(n) == 0, "Zero motor volume adds nothing to a coasting train's silent inverter PCM");
        }
        var coast = buffer(VvvfSynth.SAMPLE_RATE);
        coast.position(coast.capacity());
        var motor = new net.createtraincontrol.client.sound.SicV7Audio(7904);
        motor.mix(coast, VvvfSynth.SAMPLE_RATE, coasting, 1);
        long energy = 0;
        for (int n = coast.capacity() / 2; n < coast.capacity(); n += 2) {
            int sample = coast.getShort(n);
            energy += (long)sample * sample;
            h.assertTrue(Math.abs(sample) < 32000, "Coasting V7 PCM is bounded");
        }
        h.assertTrue(energy > 1_000_000, "The V7 motor keeps a quiet mechanical whine while coasting");
        var fade = buffer(VvvfSynth.SAMPLE_RATE * 2);
        fade.position(fade.capacity());
        motor.mix(fade, VvvfSynth.SAMPLE_RATE * 2, coasting, 0);
        long head = 0;
        for (int n = 0; n < 882; n += 2) {
            head += Math.abs(fade.getShort(n));
        }
        h.assertTrue(head > 0, "Live muting fades the motor out instead of cutting it");
        h.assertTrue(Math.abs(fade.getShort(fade.capacity() - 2)) <= 1, "Live muting ends in silence");
        h.succeed();
    }

}
