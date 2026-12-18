package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.UUID;
import com.google.gson.JsonParser;
import net.createfrontier.CreateFrontier;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createtraincontrol.client.sound.ConventionalPwmSynth;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.TrainAssembly;
import net.createtraincontrol.train.sound.DriveSoundState;
import net.createtraincontrol.train.sound.TrainSoundPacket;
import net.createtraincontrol.train.sound.VvvfProfile;
import net.createtraincontrol.train.sound.VvvfSynth;
import net.createtraincontrol.train.sound.VvvfVariants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class VvvfVariantGameTests {
    private static VvvfProfile profile(String id) {
        try (var stream = VvvfVariantGameTests.class.getResourceAsStream("/assets/create_train_controlling_systems/vvvf_profiles/" + id + ".json")) {
            return VvvfProfile.read(JsonParser.parseReader(new java.io.InputStreamReader(java.util.Objects.requireNonNull(stream), java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.io.IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    @GameTest(template = "test_empty")
    public static void selectionPersistsThroughNativeLootPlacementAndAssemblyWithoutChangingPerformance(GameTestHelper h) {
        var pos = new BlockPos(3, 2, 3);
        h.setBlock(pos, CTBlocks.UNDERFLOOR_IGBT.get());
        var equipment = (UnderfloorBlockEntity)h.getBlockEntity(pos);
        equipment.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
        equipment.soundProfile(VvvfVariants.TOYO_2100);
        h.assertTrue(equipment.soundProfile().equals(VvvfVariants.TOYO_2100), "The native Create value setting selects a researched IGBT series");
        var safe = new CompoundTag();
        equipment.writeSafe(safe, h.getLevel().registryAccess());
        h.assertTrue(safe.getString("SoundProfile").equals(VvvfVariants.TOYO_2100), "Create safe structure NBT retains the stable profile ID");
        var drops = Block.getDrops(equipment.getBlockState(), h.getLevel(), h.absolutePos(pos), equipment);
        var dropped = drops.stream().filter(item -> item.is(CTBlocks.UNDERFLOOR_IGBT.get().asItem())).findFirst().orElseThrow();
        h.assertTrue(dropped.get(DataComponents.CUSTOM_DATA).copyTag().getString("SoundProfile").equals(VvvfVariants.TOYO_2100),
            "The real loot table retains manufacturer selection");
        equipment.soundProfile("sic");
        h.assertTrue(equipment.soundProfile().equals("igbt"), "A sound setting cannot convert an IGBT into a different hardware generation");
        CTBlocks.UNDERFLOOR_IGBT.get().setPlacedBy(h.getLevel(), h.absolutePos(pos), equipment.getBlockState(), null, dropped);
        h.assertTrue(equipment.soundProfile().equals(VvvfVariants.TOYO_2100), "Placing the recovered item restores its selection");
        var player = h.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
        var hit = new net.minecraft.world.phys.BlockHitResult(h.absolutePos(pos).getCenter(), net.minecraft.core.Direction.NORTH, h.absolutePos(pos), false);
        var pickedMaterial = equipment.getBlockState().getCloneItemStack(hit, h.getLevel(), h.absolutePos(pos), player);
        h.assertTrue(pickedMaterial.is(Blocks.OAK_PLANKS.asItem()) && !pickedMaterial.has(DataComponents.CUSTOM_DATA),
            "Normal Copycat pick-block still returns unmodified floor material");
        player.setShiftKeyDown(true);
        var pickedUnit = equipment.getBlockState().getCloneItemStack(hit, h.getLevel(), h.absolutePos(pos), player);
        h.assertTrue(pickedUnit.is(CTBlocks.UNDERFLOOR_IGBT.get().asItem())
            && pickedUnit.get(DataComponents.CUSTOM_DATA).copyTag().getString("SoundProfile").equals(VvvfVariants.TOYO_2100),
            "Shift-picking the equipment retains its profile without changing Copycat controls");
        var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState());
        var blocks = rig.entities().getFirst().getContraption().getBlocks();
        var original = blocks.entrySet().stream().filter(e -> e.getValue().state().is(CTBlocks.UNDERFLOOR_IGBT.get())).findFirst().orElseThrow();
        var nbt = equipment.saveWithFullMetadata(h.getLevel().registryAccess());
        blocks.put(original.getKey(), new StructureBlockInfo(original.getKey(), original.getValue().state(), nbt));
        var selected = TrainAssembly.capture(h.getLevel(), rig.train());
        h.assertTrue(selected.soundProfile().equals(VvvfVariants.TOYO_2100)
            && TrainAssembly.load(selected.save()).soundProfile().equals(selected.soundProfile()), "Assembly and SavedData preserve the sound ID");
        nbt.putString("SoundProfile", "igbt");
        var generic = TrainAssembly.capture(h.getLevel(), rig.train());
        h.assertTrue(selected.performance().kilograms() == generic.performance().kilograms()
            && selected.ratedElectric() == generic.ratedElectric() && selected.efficiency() == generic.efficiency(),
            "Manufacturer sound changes neither mass nor installed electrical capability");
        h.assertTrue(VvvfVariants.choose(VvvfVariants.TOYO_2100, "sic").equals("sic"), "Mixed trains retain generation priority");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void profileIdAndFreshnessSurviveNetworkCodec(GameTestHelper h) {
        var id = UUID.randomUUID();
        var packet = new TrainSoundPacket(id, 20, new DriveSoundState(DriveSoundState.TRACTION, 20, 32), VvvfVariants.TOYO_2100);
        var wire = new RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), h.getLevel().registryAccess());
        try {
            TrainSoundPacket.CODEC.encode(wire, packet);
            h.assertTrue(wire.readableBytes() < 132 && TrainSoundPacket.CODEC.decode(wire).equals(packet), "The bounded control packet carries the selected profile and speed, not PCM");
        } finally {
            wire.release();
        }
        TrainSoundPacket.accept(packet);
        TrainSoundPacket.accept(new TrainSoundPacket(id, 19, DriveSoundState.SILENT, "igbt"));
        h.assertTrue(TrainSoundPacket.profile(id, "igbt").equals(VvvfVariants.TOYO_2100), "An older packet cannot roll back manufacturer selection");
        boolean rejected = false;
        try {
            new TrainSoundPacket(id, 21, DriveSoundState.SILENT, "unresearched_drive");
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        h.assertTrue(rejected, "Unresearched placeholders cannot become selectable via the sound payload");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void e235Mt79IsASiCOnlyAudioSelection(GameTestHelper h) {
        var id = VvvfVariants.MITSUBISHI_E235_MT79;
        h.assertTrue(VvvfVariants.generation(id).equals("sic")
            && VvvfVariants.choices(net.createtraincontrol.train.UnderfloorKind.SIC).contains(id),
            "SC104/MT79 is a selectable SiC sound profile");
        h.assertTrue(VvvfVariants.normalize(net.createtraincontrol.train.UnderfloorKind.IGBT, id).equals("igbt")
            && VvvfVariants.normalize(net.createtraincontrol.train.UnderfloorKind.GTO, id).equals("gto"),
            "The MT79 sound cannot upgrade an IGBT or GTO power converter");
        h.assertTrue(VvvfVariants.choose("sic", id).equals(id),
            "An explicitly selected MT79 profile takes precedence over generic SiC in mixed consists");
        var pos = new BlockPos(3, 2, 3);
        h.setBlock(pos, CTBlocks.UNDERFLOOR_SIC.get());
        var equipment = (UnderfloorBlockEntity)h.getBlockEntity(pos);
        equipment.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
        equipment.soundProfile(id);
        var tag = new CompoundTag();
        equipment.writeSafe(tag, h.getLevel().registryAccess());
        h.assertTrue(equipment.soundProfile().equals(id) && tag.getString("SoundProfile").equals(id),
            "Create Value Settings and structure NBT preserve the SC104/MT79 selection");
        var packet = new TrainSoundPacket(UUID.randomUUID(), 27,
            new DriveSoundState(DriveSoundState.BRAKE, 20, 32), id);
        var wire = new RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), h.getLevel().registryAccess());
        try {
            TrainSoundPacket.CODEC.encode(wire, packet);
            h.assertTrue(TrainSoundPacket.CODEC.decode(wire).equals(packet),
                "Existing compact sound packet carries the MT79 profile while braking");
        } finally {
            wire.release();
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void measuredProfilesHaveSeparateBrakeTablesAndContinuousBoundedPcm(GameTestHelper h) {
        for (String id : java.util.List.of(VvvfVariants.TOYO_2100, VvvfVariants.MITSUBISHI_E233, VvvfVariants.TOYO_GTO_1500,
            VvvfVariants.MITSUBISHI_E231, VvvfVariants.TOSHIBA_313, VvvfVariants.SIEMENS_GTO_1000, VvvfVariants.SIEMENS_GTO_1000_TABLE,
            VvvfVariants.MITSUBISHI_209, VvvfVariants.SIEMENS_IGBT_1000, VvvfVariants.HITACHI_E231,
            VvvfVariants.HITACHI_GTO)) {
            var profile = profile(id);
            h.assertTrue(!profile.bands().equals(profile.brakingBands()), "Measured patterns keep distinct power/brake tables");
            boolean threeLevel = profile.pwmLevels() == 3;
            var whole = new ConventionalPwmSynth(profile, 17, threeLevel);
            var split = new ConventionalPwmSynth(profile, 17, threeLevel);
            var a = ByteBuffer.allocate(44100 * 2).order(ByteOrder.LITTLE_ENDIAN);
            var b = ByteBuffer.allocate(44100 * 2).order(ByteOrder.LITTLE_ENDIAN);
            for (var control : java.util.List.of(new VvvfSynth.Control(3, .8, true),
                new VvvfSynth.Control(60 / profile.hzPerMps(), .8, true),
                new VvvfSynth.Control(60 / profile.hzPerMps(), .8, true, true),
                new VvvfSynth.Control(6, .8, true, true))) {
                a.clear();
                b.clear();
                whole.render(a, 44100, control);
                for (int frames : new int[] {17, 16367, 27716}) {
                    split.render(b, frames, control);
                }
                h.assertTrue(Arrays.equals(a.array(), b.array()), "Changing audio buffer sizes does not reset phase, switching state or brake selection");
                int peak = 0;
                for (int offset = 0; offset < a.position(); offset += 2) {
                    peak = Math.max(peak, Math.abs(a.getShort(offset)));
                }
                h.assertTrue(peak > 200 && peak < 32767, "Named profile PCM is audible and bounded");
            }
        }
        var toyo = profile(VvvfVariants.TOYO_2100);
        var motor = new ConventionalPwmSynth(toyo, 11, false);
        var scratch = ByteBuffer.allocate(44100 * 2).order(ByteOrder.LITTLE_ENDIAN);
        motor.render(scratch, 44100, new VvvfSynth.Control(60 / toyo.hzPerMps(), .8, true));
        h.assertTrue(toyo.bands().get(motor.band()).pulses() == 1, "Toyo power operation reaches the observed one-pulse region");
        scratch.clear();
        motor.render(scratch, 44100, new VvvfSynth.Control(60 / toyo.hzPerMps(), .8, true, true));
        h.assertTrue(toyo.brakingBands().get(motor.band()).pulses() == 9, "At the same speed the measured brake pattern remains nine-pulse");
        h.assertTrue(VvvfVariants.choices(net.createtraincontrol.train.UnderfloorKind.GTO).contains(VvvfVariants.TOYO_GTO_1500)
            && VvvfVariants.generation(VvvfVariants.TOYO_GTO_1500).equals("gto")
            && VvvfVariants.choose("gto", VvvfVariants.TOYO_GTO_1500).equals(VvvfVariants.TOYO_GTO_1500), "The GTO series is selectable and outranks generic GTO");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void recreatedPatternsKeepTheirCharacteristicRegions(GameTestHelper h) {
        var siemens = profile(VvvfVariants.SIEMENS_GTO_1000_TABLE);
        h.assertTrue(VvvfVariants.choices(net.createtraincontrol.train.UnderfloorKind.GTO).contains(VvvfVariants.SIEMENS_GTO_1000_TABLE)
            && VvvfVariants.choices(net.createtraincontrol.train.UnderfloorKind.GTO).contains(VvvfVariants.SIEMENS_GTO_1000)
            && VvvfVariants.generation(VvvfVariants.SIEMENS_GTO_1000_TABLE).equals("gto"),
            "The 0.3.53 table sound is selectable next to the V23 sound");
        double[] scale = {170.6, 191.6, 217.4, 227.7, 255.4, 287.6, 304.2, 341.2, 390};
        for (int i = 0; i < scale.length; i++) {
            h.assertTrue(siemens.bands().get(i).pulses() == 0 && siemens.bands().get(i).carrier(1) == scale[i],
                "The Siemens start-up keeps the nine-step carrier scale");
        }
        h.assertTrue(siemens.brakingBands().getFirst().carrier(3) == 390, "Siemens braking stops on the 390 Hz carrier, not the scale");
        // V8 switch points in q = 2.27 speed: power 11.5/13.3/15.3/19.1/26.7, brake 11.2/13.1/14.9/21.2/26.2/28.8.
        // Weak catenary supply must not move them.
        double[][] points = {{12.4, 17}, {14.3, 15}, {17, 11}, {23, 9}, {30, 1}};
        double[][] brakePoints = {{12.1, 17}, {14, 15}, {18, 11}, {23.7, 9}, {27.5, 5}, {32, 1}};
        for (double supply : new double[] {1, .5}) {
            for (boolean braking : new boolean[] {false, true}) {
                for (double[] point : braking ? brakePoints : points) {
                    var synth = new ConventionalPwmSynth(siemens, 3, false);
                    synth.render(ByteBuffer.allocate(44100 * 2), 44100,
                        new VvvfSynth.Control(point[0] / 2.27, 1, true, braking, supply));
                    h.assertTrue(siemens.bands(braking).get(synth.band()).pulses() == point[1],
                        "Siemens switches at the V8 speeds: " + point[0] + (braking ? " brake" : " power") + " supply " + supply);
                }
            }
        }
        var tokyu = profile(VvvfVariants.HITACHI_GTO);
        int[] powerPulses = {0, 45, 27, 15, 9, 5, 3, 3, 1}, brakePulses = {0, 45, 27, 15, 9, 5, 3, 3, 1};
        h.assertTrue(java.util.Arrays.equals(tokyu.bands().stream().mapToInt(VvvfProfile.Band::pulses).toArray(), powerPulses)
            && java.util.Arrays.equals(tokyu.brakingBands().stream().mapToInt(VvvfProfile.Band::pulses).toArray(), brakePulses)
            && tokyu.bands().getFirst().carrier(3) == 200 && tokyu.bands().get(7).modulationAt(50, 0) > 1,
            "Hitachi GTO: async 200 Hz, 45-27-15-9-5-3P, overmodulated wide 3P, then 1P");
        for (double[] point : new double[][] {{5, 0}, {6.5, 45}, {10, 27}, {20, 15}, {30, 9}, {40, 5}, {45, 3}, {55, 1}}) {
            var synth = new ConventionalPwmSynth(tokyu, 3, false);
            synth.render(ByteBuffer.allocate(44100 * 2), 44100, new VvvfSynth.Control((point[0] - tokyu.slipHz()) / tokyu.hzPerMps(), 1, true));
            h.assertTrue(tokyu.bands().get(synth.band()).pulses() == point[1], "Hitachi GTO powering mode at " + point[0] + " Hz");
        }
        h.assertTrue(VvvfVariants.canonical("siemens_gto_keikyu_1000_original").equals(VvvfVariants.SIEMENS_GTO_1000)
            && VvvfVariants.normalize(net.createtraincontrol.train.UnderfloorKind.IGBT, "mitsubishi_igbt_e231_0_original")
                .equals(VvvfVariants.MITSUBISHI_E231), "IDs saved before the rename keep their selection");
        var hitachi = profile(VvvfVariants.HITACHI_E231);
        h.assertTrue(hitachi.bands().get(1).carrier(40) < hitachi.bands().get(1).carrier(25)
            && hitachi.bands().get(2).carrier(59) > 1600, "The Hitachi carrier falls while accelerating, then climbs before three-pulse");
        var mitsubishi = profile(VvvfVariants.MITSUBISHI_209);
        h.assertTrue(mitsubishi.pwmLevels() == 3 && mitsubishi.bands().getFirst().pulses() == 57,
            "The 209 three-level GTO starts synchronous at 57 pulses");
        h.assertTrue(VvvfVariants.generation(VvvfVariants.SIEMENS_IGBT_1000).equals("igbt")
            && VvvfVariants.choices(net.createtraincontrol.train.UnderfloorKind.GTO).contains(VvvfVariants.MITSUBISHI_209),
            "New series are selectable on their own generation");
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void dipolarLowSpeedBandChangesThreeLevelSwitching(GameTestHelper h) {
        for (String id : java.util.List.of(VvvfVariants.MITSUBISHI_E231, VvvfVariants.TOSHIBA_313)) {
            var profile = profile(id);
            h.assertTrue(profile.bands().getFirst().dipolar() > 0 && profile.bands().get(2).dipolar() == -1,
                "Start-up is dipolar and the later asynchronous region unipolar");
            var unipolar = new VvvfProfile(profile.hzPerMps(), profile.slipHz(), profile.attackSeconds(), profile.releaseSeconds(),
                profile.slewHzPerSecond(), profile.gain(), profile.motorGain(), profile.carrierGain(), profile.sidebandGain(),
                profile.hysteresisHz(), profile.startHz(), profile.carrierJitterHz(),
                profile.bands().stream().map(b -> new VvvfProfile.Band(b.fromHz(), b.carrierHz(), b.slope(), b.pulses(),
                    b.modulation(), b.modulationSlope())).toList(), 3, profile.brakingBands(), true, profile.carrierResponseSeconds());
            var a = ByteBuffer.allocate(8820 * 2).order(ByteOrder.LITTLE_ENDIAN);
            var b = ByteBuffer.allocate(8820 * 2).order(ByteOrder.LITTLE_ENDIAN);
            var control = new VvvfSynth.Control(1, .8, true);
            new ConventionalPwmSynth(profile, 5, true).render(a, 8820, control);
            new ConventionalPwmSynth(unipolar, 5, true).render(b, 8820, control);
            h.assertFalse(Arrays.equals(a.array(), b.array()), "The dipolar carrier amplitude reaches the synthesized waveform");
        }
        h.succeed();
    }

    @GameTest(template = "test_empty")
    public static void compressorChoosesTheBrakeReleaseSound(GameTestHelper h) {
        var compressor = net.createtraincontrol.train.UnderfloorKind.COMPRESSOR;
        h.assertTrue(VvvfVariants.choices(compressor).equals(net.createtraincontrol.train.sound.BrakeReleaseSounds.ALL)
            && VvvfVariants.normalize(compressor, "").equals(net.createtraincontrol.train.sound.BrakeReleaseSounds.E235)
            && VvvfVariants.normalize(compressor, "release_whistle").equals(net.createtraincontrol.train.sound.BrakeReleaseSounds.E235)
            && VvvfVariants.normalize(compressor, net.createtraincontrol.train.sound.BrakeReleaseSounds.EXHAUST)
                .equals(net.createtraincontrol.train.sound.BrakeReleaseSounds.EXHAUST),
            "A compressor offers the release sounds and defaults to the E235's, also for the old whistle");
        var car = new net.createtraincontrol.train.TrainAssembly.Car(30_000, 0, 0, 0, 0, 0, 0, 0, 1, 0, "");
        h.assertTrue(car.releaseSound().equals(net.createtraincontrol.train.sound.BrakeReleaseSounds.E235)
            && net.createtraincontrol.train.sound.BrakeReleaseSounds.event(net.createtraincontrol.train.sound.BrakeReleaseSounds.EXHAUST)
                == net.createtraincontrol.registry.CTTrains.BRAKE_RELEASE.get()
            && net.createtraincontrol.train.sound.BrakeReleaseSounds.event("") == net.createtraincontrol.registry.CTTrains.BRAKE_RELEASE_E235.get()
            && net.createtraincontrol.train.sound.BrakeReleaseSounds.event(net.createtraincontrol.train.sound.BrakeReleaseSounds.E235)
                == net.createtraincontrol.registry.CTTrains.BRAKE_RELEASE_E235.get(),
            "Each release sound maps to its sound event");
        h.succeed();
    }
}
