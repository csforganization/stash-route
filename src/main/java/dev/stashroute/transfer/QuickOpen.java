package dev.stashroute.transfer;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;

/** Quick Shulker's normal menu entry point; compatibility is determined by runtime behavior, not version. */
public final class QuickOpen {
    private static final Identifier CHANNEL = Identifier.fromNamespaceAndPath("quickshulker", "open_shulker_packet");

    private static boolean opening;

    private QuickOpen() {}

    static boolean installed() { return FabricLoader.getInstance().isModLoaded("quickshulker"); }
    static boolean available() { return installed() && Api.OPEN != null && ClientPlayNetworking.canSend(CHANNEL); }
    static int menuSlot(int playerSlot) { return playerSlot < 9 ? 36 + playerSlot : playerSlot; }
    static void open(int inventoryMenuSlot) throws ReflectiveOperationException {
        opening = true;
        try { Api.OPEN.invoke(null, inventoryMenuSlot); } finally { opening = false; }
    }

    public static boolean externalRequest(Packet<?> packet) {
        return !opening && packet instanceof ServerboundCustomPayloadPacket custom && CHANNEL.equals(custom.payload().type().id());
    }

    private static final class Api {
        private static final Method OPEN = find();
        private static Method find() {
            try {
                var method = Class.forName("net.kyrptonaught.quickshulker.network.OpenShulkerPacket", false,
                        QuickOpen.class.getClassLoader()).getMethod("sendOpenPacket", int.class);
                return Modifier.isStatic(method.getModifiers()) && method.getReturnType() == void.class ? method : null;
            } catch (ReflectiveOperationException | LinkageError | RuntimeException unsupported) {
                return null;
            }
        }
    }
}
