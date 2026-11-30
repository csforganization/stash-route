package dev.stashroute.mixin;

import dev.stashroute.client.StashRouteClient;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
abstract class ClientCommonPacketListenerMixin {
    @Inject(method = "send", at = @At("HEAD"))
    private void stashroute$actualUse(Packet<?> packet, CallbackInfo ci) {
        if ((Object)this instanceof ClientPacketListener listener) StashRouteClient.interactionSent(listener, packet);
    }
}
