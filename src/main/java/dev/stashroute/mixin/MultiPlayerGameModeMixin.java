package dev.stashroute.mixin;

import dev.stashroute.client.StashRouteClient;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
    @Shadow @Final private ClientPacketListener connection;

    @Inject(method = "handleContainerInput", at = @At("HEAD"), cancellable = true)
    private void stashroute$unpredicted(int id, int slot, int button, ContainerInput type, Player player,
                                        CallbackInfo ci) {
        if (StashRouteClient.manualClick(connection, player, id, slot, button, type)) ci.cancel();
    }
}
