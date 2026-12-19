package net.createtraincontrol.announce;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.simibubi.create.content.equipment.wrench.IWrenchable;

import net.createtraincontrol.registry.CTAnnounce;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

/**
 * A speaker on a station platform. It is set to a station and a platform (or every platform of the station); the
 * approach, arrival and departure broadcasts of a train play from the speakers set to where it stops, and the idle
 * broadcasts from those set to the station. A speaker set to no station (as placed before 0.1.55) belongs to the
 * station nearest it and says its own platform name. Empty hand: set it.
 */
public class PlatformSpeakerBlock extends Block implements EntityBlock, IWrenchable {
    /** The loaded platform speakers of each dimension. */
    private static final Map<ResourceKey<Level>, Set<BlockPos>> LOADED = new ConcurrentHashMap<>();

    public PlatformSpeakerBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(Speakers.FACING, Direction.UP));
    }

    /** The positions of the loaded platform speakers in {@code level}. */
    public static Set<BlockPos> loaded(Level level) {
        return LOADED.getOrDefault(level.dimension(), Set.of());
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(Speakers.FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(Speakers.FACING, context.getNearestLookingDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(Speakers.FACING, rotation.rotate(state.getValue(Speakers.FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(Speakers.FACING, mirror.mirror(state.getValue(Speakers.FACING)));
    }

    /** With the broadcast console in hand the console sets a broadcast here (its useOn), instead of the settings opening. */
    @Override
    protected net.minecraft.world.ItemInteractionResult useItemOn(net.minecraft.world.item.ItemStack stack, BlockState state, Level level,
            BlockPos pos, net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand,
            net.minecraft.world.phys.BlockHitResult hit) {
        return stack.getItem() instanceof BroadcastConsoleItem ? net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION
            : super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
            net.minecraft.world.entity.player.Player player, net.minecraft.world.phys.BlockHitResult hit) {
        if (!level.isClientSide && player instanceof net.minecraft.server.level.ServerPlayer server && level.getBlockEntity(pos) instanceof Entity speaker) {
            var names = StationNames.all();
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(server, new Open(pos, speaker.station, speaker.label,
                names.stream().map(StationNames.Name::station).toList(), names.stream().map(StationNames.Name::platform).toList(),
                assignedLines(speaker)));
        }
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** "kind\tfirst words" of each broadcast set to the speaker with the console, for its screen; "kind\t\toff" for a kind it does not play. */
    private static java.util.List<String> assignedLines(Entity speaker) {
        var rules = BroadcastRules.snapshot();
        return speaker.assigned().entrySet().stream().map(e -> e.getKey().name().toLowerCase(java.util.Locale.ROOT) + "\t"
            + (Entity.NONE.equals(e.getValue()) ? "\toff"
            : rules.stream().filter(r -> r.id().equals(e.getValue())).findFirst().map(BroadcastConsoleItem::summary).orElse("?"))).toList();
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Entity(pos, state);
    }

    /** Server → client: shows the speaker's settings, with every station and platform it can be set to (parallel lists). */
    public record Open(BlockPos pos, String station, String platform, java.util.List<String> stations, java.util.List<String> platforms,
                       java.util.List<String> assigned)
            implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(net.createtraincontrol.CreateTrainControl.location("platform_speaker_open"));
        private static final net.minecraft.network.codec.StreamCodec<io.netty.buffer.ByteBuf, java.util.List<String>> NAMES =
            net.minecraft.network.codec.ByteBufCodecs.stringUtf8(512).apply(net.minecraft.network.codec.ByteBufCodecs.list(4096));
        public static final net.minecraft.network.codec.StreamCodec<io.netty.buffer.ByteBuf, Open> CODEC = net.minecraft.network.codec.StreamCodec.composite(
            BlockPos.STREAM_CODEC, Open::pos, net.minecraft.network.codec.ByteBufCodecs.stringUtf8(512), Open::station,
            net.minecraft.network.codec.ByteBufCodecs.stringUtf8(512), Open::platform, NAMES, Open::stations, NAMES, Open::platforms, NAMES, Open::assigned, Open::new);

        @Override
        public Type<Open> type() {
            return TYPE;
        }
    }

    /** Client → server: set the speaker to this station ("" for the nearest, as before) and platform ("" for all). */
    public record Assign(BlockPos pos, String station, String platform) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {
        public static final Type<Assign> TYPE = new Type<>(net.createtraincontrol.CreateTrainControl.location("platform_speaker_set"));
        public static final net.minecraft.network.codec.StreamCodec<io.netty.buffer.ByteBuf, Assign> CODEC = net.minecraft.network.codec.StreamCodec.composite(
            BlockPos.STREAM_CODEC, Assign::pos, net.minecraft.network.codec.ByteBufCodecs.stringUtf8(512), Assign::station,
            net.minecraft.network.codec.ByteBufCodecs.stringUtf8(512), Assign::platform, Assign::new);

        @Override
        public Type<Assign> type() {
            return TYPE;
        }
    }

    /** Client → server: this speaker no longer has a broadcast of {@code kind} (a {@link BroadcastRule.Kind} name) set. */
    public record Unassign(BlockPos pos, String kind) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {
        public static final Type<Unassign> TYPE = new Type<>(net.createtraincontrol.CreateTrainControl.location("platform_speaker_unassign"));
        public static final net.minecraft.network.codec.StreamCodec<io.netty.buffer.ByteBuf, Unassign> CODEC = net.minecraft.network.codec.StreamCodec.composite(
            BlockPos.STREAM_CODEC, Unassign::pos, net.minecraft.network.codec.ByteBufCodecs.stringUtf8(64), Unassign::kind, Unassign::new);

        @Override
        public Type<Unassign> type() {
            return TYPE;
        }
    }

    /** Set by the client side: shows the speaker's settings. */
    public static java.util.function.Consumer<Open> opener = open -> { };

    public static void register(net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("3");
        registrar.playToClient(Open.TYPE, Open.CODEC, (payload, context) -> opener.accept(payload));
        registrar.playToServer(Assign.TYPE, Assign.CODEC, (payload, context) -> {
            var player = context.player();
            if (player.level().isLoaded(payload.pos()) && player.position().distanceToSqr(payload.pos().getCenter()) <= 64
                && player.level().getBlockEntity(payload.pos()) instanceof Entity speaker) {
                speaker.set(payload.station(), payload.platform());
            }
        });
        registrar.playToServer(Unassign.TYPE, Unassign.CODEC, (payload, context) -> {
            if (context.player() instanceof net.minecraft.server.level.ServerPlayer player
                && net.createtraincontrol.announce.audio.AudioPackets.mayEdit(player)
                && player.level().isLoaded(payload.pos()) && player.position().distanceToSqr(payload.pos().getCenter()) <= 64
                && player.level().getBlockEntity(payload.pos()) instanceof Entity speaker) {
                for (BroadcastRule.Kind kind : BroadcastRule.Kind.values()) {
                    if (kind.name().equalsIgnoreCase(payload.kind())) {
                        speaker.unassign(kind);
                        // what it is saying now stops too, not only what it would say next (a looping approach melody)
                        TrainBroadcasts.hush(player.server, payload.pos(), speaker.assigned());
                    }
                }
            }
        });
    }

    /** Keeps itself in {@link #loaded}, the station and platform it is set to, and (unset speakers) its platform name. */
    public static class Entity extends BlockEntity implements ChannelHolder {
        private String station = "";
        private String label = "";

        public Entity(BlockPos pos, BlockState state) {
            super(CTAnnounce.PLATFORM_SPEAKER_ENTITY.get(), pos, state);
        }

        /** The platform it is set to (empty: every platform), or for a speaker set to no station its platform's name. */
        public String label() {
            return label;
        }

        /** The station it is set to (empty: the nearest one). */
        public String station() {
            return station;
        }

        public void set(String station, String platform) {
            this.station = clip(station);
            label = clip(platform);
            setChanged();
            if (level != null) {
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
            }
        }

        /** Broadcasts set to this speaker with the console, one a kind: of that kind it says only this one. */
        private final java.util.EnumMap<BroadcastRule.Kind, java.util.UUID> assigned = new java.util.EnumMap<>(BroadcastRule.Kind.class);

        public java.util.Map<BroadcastRule.Kind, java.util.UUID> assigned() {
            return java.util.Collections.unmodifiableMap(new java.util.EnumMap<>(assigned));
        }

        /** Sets the broadcast of its kind this speaker says, or with null clears every one set. */
        public void assign(BroadcastRule.Kind kind, java.util.UUID rule) {
            if (rule == null) {
                assigned.clear();
            } else {
                assigned.put(kind, rule);
            }
            setChanged();
        }

        /** Clears the broadcast set for {@code kind}: the speaker says every one of that kind for its station again. */
        /** Set for a kind in {@link #assigned}: the speaker plays no broadcast of that kind. */
        public static final java.util.UUID NONE = new java.util.UUID(0, 0);

        /**
         * Removes the broadcast set for {@code kind}: the speaker then plays none of that kind (else it would go back to
         * playing all of them, the removed one too). Removing that again lets it play all of them.
         */
        public void unassign(BroadcastRule.Kind kind) {
            java.util.UUID was = assigned.get(kind);
            if (was == null) {
                return;
            }
            if (NONE.equals(was)) {
                assigned.remove(kind);
            } else {
                assigned.put(kind, NONE);
            }
            setChanged();
        }

        /**
         * Whether this speaker says the rule: a speaker with a broadcast set for the kind says only that one (none for
         * {@link #NONE}). The terminal approach and arrival share the approach and arrival tabs, so with nothing set of
         * their own they fall silent along with the approach or arrival removed from the speaker.
         */
        public static boolean says(java.util.Map<BroadcastRule.Kind, java.util.UUID> assigned, BroadcastRule rule) {
            java.util.UUID only = assigned.get(rule.kind());
            if (only == null) {
                BroadcastRule.Kind tab = tabOf(rule.kind());
                return tab == rule.kind() || !NONE.equals(assigned.get(tab));
            }
            return only.equals(rule.id());
        }

        /** The kind whose console tab {@code kind} is shown on. */
        static BroadcastRule.Kind tabOf(BroadcastRule.Kind kind) {
            return kind == BroadcastRule.Kind.TERMINAL_APPROACH ? BroadcastRule.Kind.APPROACH
                : kind == BroadcastRule.Kind.TERMINAL_ARRIVAL ? BroadcastRule.Kind.ARRIVAL : kind;
        }

        private static String clip(String text) {
            String clean = text == null ? "" : text.replaceAll("\\p{Cntrl}", "").strip();
            return clean.length() > 128 ? clean.substring(0, 128) : clean;
        }

        /** Sets the platform's name; the channel of a {@link ChannelHolder} is this speaker's. */
        @Override
        public void setChannel(String channel) {
            label = TrainSignals.normalize(channel);
            setChanged();
        }

        @Override
        protected void saveAdditional(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putString("Platform", label);
            tag.putString("Station", station);
            if (!assigned.isEmpty()) {
                var set = new net.minecraft.nbt.CompoundTag();
                assigned.forEach((kind, id) -> set.putUUID(kind.name(), id));
                tag.put("Assigned", set);
            }
        }

        @Override
        protected void loadAdditional(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            label = clip(tag.getString("Platform"));
            station = clip(tag.getString("Station"));
            assigned.clear();
            var set = tag.getCompound("Assigned");
            for (BroadcastRule.Kind kind : BroadcastRule.Kind.values()) {
                if (set.hasUUID(kind.name())) {
                    assigned.put(kind, set.getUUID(kind.name()));
                }
            }
        }

        /** The name is shown in the client's screen. */
        @Override
        public net.minecraft.nbt.CompoundTag getUpdateTag(net.minecraft.core.HolderLookup.Provider registries) {
            return saveWithoutMetadata(registries);
        }

        @Override
        public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
            return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        public void onLoad() {
            super.onLoad();
            if (level != null && !level.isClientSide) {
                LOADED.computeIfAbsent(level.dimension(), key -> ConcurrentHashMap.newKeySet()).add(worldPosition.immutable());
            }
        }

        @Override
        public void setRemoved() {
            super.setRemoved();
            if (level != null && !level.isClientSide) {
                Set<BlockPos> set = LOADED.get(level.dimension());
                if (set != null) {
                    set.remove(worldPosition);
                }
            }
        }
    }
}
