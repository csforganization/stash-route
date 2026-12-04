package dev.stashroute.qa.mixin;

import dev.stashroute.qa.TransferClickProbe;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
abstract class TransferClickMixin {
    @Inject(method = "send", at = @At("HEAD"), require = 1)
    private void stashrouteQA$count(Packet<?> packet, CallbackInfo ci) {
        if ((Object) this instanceof ClientPacketListener && packet instanceof ServerboundContainerClickPacket click) {
            var player = net.minecraft.client.Minecraft.getInstance().player;
            var menu = player == null ? null : player.containerMenu;
            boolean matchingMenu = menu != null && menu.containerId == click.containerId();
            int resultSlot = matchingMenu && menu instanceof net.minecraft.world.inventory.CraftingMenu
                    ? net.minecraft.world.inventory.CraftingMenu.RESULT_SLOT
                    : matchingMenu && menu instanceof net.minecraft.world.inventory.StonecutterMenu
                            ? net.minecraft.world.inventory.StonecutterMenu.RESULT_SLOT : -1;
            TransferClickProbe.sent(click, resultSlot, matchingMenu && menu instanceof net.minecraft.world.inventory.ShulkerBoxMenu);
        }
    }
}
