package dev.stashroute.mixin;

import dev.stashroute.client.StashRouteClient;
import dev.stashroute.compat.GameDataAccess;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAwardStatsPacket;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetCursorItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Taps applied, client-thread packet updates. None of the inbound packets are changed. */
@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
    private ClientPacketListener stashroute$listener() { return (ClientPacketListener) (Object) this; }

    @Inject(method = "handleOpenScreen", at = @At("TAIL"))
    private void stashroute$opened(ClientboundOpenScreenPacket packet, CallbackInfo ci) {
        StashRouteClient.opened(stashroute$listener(), packet.getContainerId());
    }

    @Inject(method = "handleContainerContent", at = @At("TAIL"))
    private void stashroute$content(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
        StashRouteClient.fullContent(stashroute$listener(), packet);
    }

    @Inject(method = "handleContainerSetSlot", at = @At("TAIL"))
    private void stashroute$slot(ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
        StashRouteClient.slotContent(stashroute$listener(), packet);
    }

    @Inject(method = "handleSetCursorItem", at = @At("TAIL"))
    private void stashroute$cursor(ClientboundSetCursorItemPacket packet, CallbackInfo ci) {
        StashRouteClient.cursorContent(stashroute$listener(), packet);
    }

    @Inject(method = "handleSetPlayerInventory", at = @At("TAIL"))
    private void stashroute$inventory(ClientboundSetPlayerInventoryPacket packet, CallbackInfo ci) {
        StashRouteClient.inventoryContent(stashroute$listener(), packet);
    }

    @Inject(method = "handleContainerClose", at = @At("TAIL"))
    private void stashroute$closed(ClientboundContainerClosePacket packet, CallbackInfo ci) {
        StashRouteClient.closed(stashroute$listener(), packet.getContainerId());
    }

    @Inject(method = "handleBlockChangedAck", at = @At("TAIL"))
    private void stashroute$useAck(ClientboundBlockChangedAckPacket packet, CallbackInfo ci) {
        StashRouteClient.useAcknowledged(stashroute$listener(), packet.sequence());
    }

    @Inject(method = "handleAwardStats", at = @At("TAIL"))
    private void stashroute$stats(ClientboundAwardStatsPacket packet, CallbackInfo ci) {
        StashRouteClient.statsReceived(stashroute$listener());
    }

    @Inject(method = "handleBlockUpdate", at = @At("TAIL"))
    private void stashroute$block(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        StashRouteClient.blockChanged(stashroute$listener(), packet.getPos(), packet.getBlockState());
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("TAIL"))
    private void stashroute$section(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        ClientPacketListener listener = stashroute$listener();
        packet.runUpdates((pos, state) -> StashRouteClient.blockChanged(listener, pos, state));
    }

    @Inject(method = "handleLevelChunkWithLight", at = @At("TAIL"))
    private void stashroute$chunk(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        StashRouteClient.chunkReceived(stashroute$listener(), GameDataAccess.chunkX(packet), GameDataAccess.chunkZ(packet));
    }
}
