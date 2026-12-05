package dev.stashroute.qa.mixin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** QA only: keep Carpet's handshake intact, but omit largeBarrel=true on the guest's second login. */
@Mixin(ClientCommonPacketListenerImpl.class)
abstract class LargeBarrelRecoveryMixin {
    @Inject(method = "handleCustomPayload(Lnet/minecraft/network/protocol/common/ClientboundCustomPayloadPacket;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientCommonPacketListenerImpl;handleCustomPayload(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V"))
    private void stashrouteQA$omitLargeBarrelRule(ClientboundCustomPayloadPacket packet, CallbackInfo ci) throws Exception {
        var payload = packet.payload();
        if (!"guest".equals(System.getenv("QA_LOOPBACK_ROLE")) || !payload.type().id().toString().equals("carpet:hello")) return;
        var stage = Path.of(System.getenv("QA_LOOPBACK_DIR"));
        if (!Files.isRegularFile(stage.resolve("large-barrel-recovery"))) return;
        if (!(payload.getClass().getMethod("data").invoke(payload) instanceof CompoundTag data)
                || !(data.get("Rules") instanceof CompoundTag rules)) return;
        for (String name : List.copyOf(rules.keySet())) {
            if (rules.get(name) instanceof CompoundTag entry && "carpet".equals(entry.getString("Manager").orElse(""))
                    && "largeBarrel".equals(entry.getString("Rule").orElse(""))
                    && "true".equals(entry.getString("Value").orElse(""))) {
                rules.remove(name);
                Files.writeString(stage.resolve("large-barrel-rule-omitted"), "true");
            }
        }
    }
}
