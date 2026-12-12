package net.createtraincontrol.item;

import net.createtraincontrol.registry.CTItems;
import net.createtraincontrol.registry.CTWires;

import com.george_vi.electroenergetics.CEEDataComponents;
import com.george_vi.electroenergetics.CEEItems;
import com.george_vi.electroenergetics.config.CEEConfigs;
import com.george_vi.electroenergetics.content.railway_electrification.catenary.CatenaryConnection;
import com.george_vi.electroenergetics.content.railway_electrification.catenary.CatenaryHolderBlock;
import com.george_vi.electroenergetics.content.wire_spool.WireSpoolItem;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNode;
import com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData;
import com.simibubi.create.AllSoundEvents;
import net.createfrontier.registry.FSWires;
import net.createtraincontrol.train.HighCapacityCatenary;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

public final class HighCapacitySpoolItem extends WireSpoolItem {
    public HighCapacitySpoolItem(Properties properties) {
        super(properties, CTWires.HIGH_CAPACITY);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void recover(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.getEntity().isShiftKeyDown()
            || !event.getItemStack().is(CEEItems.EMPTY_SPOOL.get())) {
            return;
        }
        var first = event.getItemStack().get(CEEDataComponents.SELECTED_NODE);
        if (first == null || !level.hasChunkAt(first.sourcePos())) {
            return;
        }
        var second = InWorldNode.closestNode(level, event.getPos(), level.getBlockState(event.getPos()), 1.5f, event.getHitVec().getLocation());
        if (second == null) {
            return;
        }
        var sd = InfrastructureSavedData.load(level);
        var key = new CatenaryConnection(first.sourcePos(), second.sourcePos());
        if (!(((HighCapacityCatenary.Access)sd).frontier$catenaryData().get(key) instanceof HighCapacityCatenary.Data)) {
            return;
        }
        var player = event.getEntity();
        if (!player.mayUseItemAt(first.sourcePos(), event.getFace(), event.getItemStack())) {
            return;
        }
        sd.removeCatenary(first.sourcePos(), second.sourcePos());
        sd.setDirty();
        var held = event.getItemStack();
        held.remove(CEEDataComponents.SELECTED_NODE);
        if (!player.isCreative()) {
            if (!CEEConfigs.server().alternateWirePlacement.get()) {
                held.shrink(1);
            }
            player.getInventory().placeItemBackInInventory(CTItems.HIGH_CAPACITY_SPOOL.toStack());
        }
        AllSoundEvents.WRENCH_REMOVE.playOnServer(level, event.getPos());
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, TooltipContext context,
        java.util.List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(net.minecraft.network.chat.Component.translatable("machine.create_train_controlling_systems.train.wire_rating"));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var level = context.getLevel();
        var player = context.getPlayer();
        var held = context.getItemInHand();
        var first = held.get(CEEDataComponents.SELECTED_NODE);
        var pos = context.getClickedPos();
        var state = level.getBlockState(pos);
        if (first == null || player == null || player.isShiftKeyDown()
            || !(state.getBlock() instanceof CatenaryHolderBlock)
            || !(level.getBlockState(first.sourcePos()).getBlock() instanceof CatenaryHolderBlock)) {
            return super.useOn(context);
        }
        if (!(level instanceof ServerLevel server)) {
            return InteractionResult.SUCCESS;
        }
        var second = InWorldNode.closestNode(level, pos, state, 1.5f, context.getClickLocation());
        var sd = InfrastructureSavedData.load(server);
        if (second == null || first.equals(second) || first.id() != 0 || second.id() != 0
            || Math.sqrt(first.sourcePos().distSqr(second.sourcePos())) > CEEConfigs.server().maxCatenaryLength.get()
            || sd.getAllCatenaryConnections().contains(new CatenaryConnection(first.sourcePos(), second.sourcePos()))
            || sd.isConnected(first, second) || !player.mayUseItemAt(first.sourcePos(), context.getClickedFace(), held)) {
            AllSoundEvents.DENY.playOnServer(level, pos);
            return InteractionResult.FAIL;
        }
        ((CatenaryHolderBlock)state.getBlock()).ensureNodesExist(server, pos, state);
        var originalState = level.getBlockState(first.sourcePos());
        ((CatenaryHolderBlock)originalState.getBlock()).ensureNodesExist(server, first.sourcePos(), originalState);
        if (!sd.hasNode(first) || !sd.hasNode(second)) {
            return InteractionResult.FAIL;
        }
        HighCapacityCatenary.connect(sd, first.sourcePos(), second.sourcePos());
        AllSoundEvents.WRENCH_REMOVE.playOnServer(level, pos);
        if (!player.isCreative()) {
            held.shrink(1);
            if (!CEEConfigs.server().alternateWirePlacement.get()) {
                player.getInventory().placeItemBackInInventory(CEEItems.EMPTY_SPOOL.asStack());
            }
        }
        held.remove(CEEDataComponents.SELECTED_NODE);
        return InteractionResult.SUCCESS;
    }
}
