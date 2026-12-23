package net.createtraincontrol.compat.media;

import java.util.Optional;

import org.haruyq.createmediasystems.stream.Emitter;
import org.haruyq.createmediasystems.stream.EmitterRange;
import org.haruyq.createmediasystems.stream.PlaybackClock;
import org.haruyq.createmediasystems.stream.Streams;
import org.haruyq.createmediasystems.stream.VideoSource;

import net.createtraincontrol.displayboard.BoardMedia;
import net.createtraincontrol.displayboard.DisplayBoardBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** CMS 1.6 source/relay adapter. Kept separate so ordinary Display Links work without CMS installed. */
public final class MediaBoardBlockEntity extends DisplayBoardBlockEntity implements VideoSource, Emitter {
    private final PlaybackClock clock = PlaybackClock.unattended();
    private PlaybackClock relayedClock;
    private String activeUrl = "";

    public MediaBoardBlockEntity(BlockPos pos, BlockState state) {
        super(pos, state);
    }

    private MediaBoardBlockEntity mediaStorage() {
        return this;
    }

    @Override
    public Streams.Source nowPlaying() {
        return isController() && powered() && activeMedia() == VIDEO && !paused() && !mediaUrl().isEmpty() && BoardMedia.allowed(mediaUrl())
            ? new Streams.Source(mediaUrl(), mediaStorage().clock.position(), new Streams.Video(worldPosition, 720, Optional.empty())) : null;
    }

    @Override
    protected void tickMedia() {
        if (!(level instanceof ServerLevel server)) {
            return;
        }
        if (nowPlaying() == null) {
            stopMedia();
            return;
        }
        var store = mediaStorage();
        var clock = store.clock;
        if (relayedClock != clock) {
            stopMedia();
            if (!store.activeUrl.equals(mediaUrl())) {
                clock.start(0);
                store.activeUrl = mediaUrl();
            } else {
                clock.resume();
            }
            relayedClock = clock;
            Streams.loading(this, null, clock, level.getGameTime());
            relay(server);
        }
        Streams.tick(this, clock, level.getGameTime());
        if (level.getGameTime() % 20 == 0) {
            store.setChanged();
        }
        if (clock.ended(mediaUrl(), level.getGameTime())) {
            clock.start(0);
            Streams.loading(this, null, clock, level.getGameTime());
            relay(server);
        } else if (Streams.relayDue(level)) {
            relay(server);
        }
    }

    @Override
    public void relay(ServerLevel server) {
        if (nowPlaying() == null) {
            Streams.stop(this);
            return;
        }
        Vec3 center = Vec3.atCenterOf(worldPosition).add(Vec3.atLowerCornerOf(facing().getCounterClockWise().getNormal()).scale((width() - 1) / 2.0))
            .add(0, (height() - 1) / 2.0, 0);
        Streams.relay(server, this, new Streams.Sound(center, Optional.of(Vec3.atLowerCornerOf(facing().getNormal())), Streams.Channel.MIX, worldPosition),
            new EmitterRange(Optional.empty(), 1, 64));
    }

    @Override
    protected void stopMedia() {
        if (relayedClock != null && level != null && !level.isClientSide) {
            relayedClock.pause(level.getGameTime());
            Streams.stop(this);
            relayedClock = null;
            mediaStorage().setChanged();
        }
    }

    @Override
    protected void resetMediaPosition() {
        var store = mediaStorage();
        store.clock.stop();
        store.activeUrl = "";
    }

    @Override
    public void downloaded(ServerPlayer player, String url, float fraction) { }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider lookup, boolean packet) {
        super.write(tag, lookup, packet);
        if (!packet) {
            tag.putLong("MediaTicks", clock.position());
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider lookup, boolean packet) {
        super.read(tag, lookup, packet);
        if (!packet) {
            clock.load(Math.max(0, tag.getLong("MediaTicks")), false);
            activeUrl = videoUrl();
            relayedClock = null;
        }
    }
}
