package dev.stashroute.mixin;

import dev.stashroute.client.StashRouteClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Handle batch selection before either hand can open the container or use its held item. */
@Mixin(Minecraft.class)
abstract class MinecraftUseMixin {
    // Vanilla releases an unattended attack every tick. Only retain a dig started for our
    // confirmed temporary block. Real attack input always takes priority.
    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void stashroute$recover(boolean attack, CallbackInfo callback) {
        if (!attack && StashRouteClient.recoveringBlock()) callback.cancel();
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void stashroute$selectContainer(CallbackInfo callback) {
        if (StashRouteClient.batchSneakUse()) callback.cancel();
    }
}
