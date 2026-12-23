package net.createtraincontrol.computer.client;

import java.util.Map;
import java.util.WeakHashMap;

import net.createtraincontrol.computer.ControlComputerEntity;
import net.createtraincontrol.computer.RackFan;
import net.createtraincontrol.computer.RackSoundMix;
import net.createtraincontrol.computer.ComputerSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/** Plays the sounds of the server racks in view: each rack's {@link RackSoundMix} says what is audible, this plays and fades it. */
public final class RackSounds {
    /** The loudness of a rack at full level; the sound reaches about 12 blocks. */
    private static final float VOLUME = .75f;
    /**
     * Racks running within {@link #CROWD_RANGE} blocks of each other make a server room: each adds {@link #CROWD_STEP} to the volume of
     * the others, up to {@link #CROWD_MAX} times. Above 1 Minecraft does not play a sound louder but lets it carry further, so a row of
     * racks fills the room and is heard from further away, the more the louder.
     */
    private static final double CROWD_RANGE = 12;
    private static final float CROWD_STEP = .4f, CROWD_MAX = 8;
    private static final RackSoundMix.Layer[] LAYERS = RackSoundMix.Layer.values();
    private static final Map<ControlComputerEntity, Rack> RACKS = new WeakHashMap<>();

    private RackSounds() { }

    /** Called every client tick of a server rack's terminal. */
    public static void tick(ControlComputerEntity entity) {
        if (entity.isRemoved()) {
            RACKS.remove(entity);
            return;
        }
        RACKS.computeIfAbsent(entity, Rack::new).tick();
    }

    /** The loudness factor of a rack for the other running racks around it. */
    static float crowd(ControlComputerEntity entity) {
        int others = 0;
        var at = entity.getBlockPos();
        for (var other : RACKS.keySet()) {
            if (other != entity && !other.isRemoved() && other.frontRunning() && other.getLevel() == entity.getLevel()
                    && other.getBlockPos().closerThan(at, CROWD_RANGE)) {
                others++;
            }
        }
        return Math.min(CROWD_MAX, 1 + CROWD_STEP * others);
    }

    private static final class Rack {
        private final ControlComputerEntity entity;
        private final RackSoundMix mix = new RackSoundMix();
        private final Sound[] playing = new Sound[LAYERS.length];
        private RackFan.Level level = RackFan.Level.IDLE;
        private float crowd = 1;

        Rack(ControlComputerEntity entity) {
            this.entity = entity;
        }

        void tick() {
            crowd = crowd(entity);
            level = RackFan.level(entity.cooling().celsius(), entity.load(), level);
            mix.update(entity.frontRunning(), level);
            var manager = Minecraft.getInstance().getSoundManager();
            for (var layer : LAYERS) {
                int i = layer.ordinal();
                boolean oneShot = !layer.loop();
                if (mix.takeBegin(layer) || !oneShot && mix.share(layer) > 0 && playing[i] == null) {
                    playing[i] = new Sound(entity, ComputerSounds.of(layer).get(), !oneShot);
                    manager.play(playing[i]);
                }
                var sound = playing[i];
                if (sound == null) {
                    continue;
                }
                if (sound.isStopped() || mix.share(layer) <= 0) {
                    sound.halt();
                    playing[i] = null;
                } else {
                    sound.volume(mix.volume(layer) * VOLUME * crowd);
                }
            }
        }
    }

    private static final class Sound extends AbstractTickableSoundInstance {
        private final ControlComputerEntity entity;

        Sound(ControlComputerEntity entity, SoundEvent event, boolean loop) {
            super(event, SoundSource.BLOCKS, RandomSource.create());
            this.entity = entity;
            BlockPos pos = entity.getBlockPos();
            x = pos.getX() + .5;
            y = pos.getY() + .5;
            z = pos.getZ() + .5;
            looping = loop;
            volume = 1;
        }

        void volume(float value) {
            volume = value;
        }

        void halt() {
            stop();
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            if (entity.isRemoved() || Minecraft.getInstance().level != entity.getLevel()) {
                stop();
            }
        }
    }
}
