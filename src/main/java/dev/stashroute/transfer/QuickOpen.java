package dev.stashroute.transfer;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Quick Shulker's normal menu entry point; compatibility is determined by runtime behavior, not version. */
public final class QuickOpen {
    private static final Identifier CHANNEL = Identifier.fromNamespaceAndPath("quickshulker", "open_shulker_packet");

    private static boolean opening;

    private QuickOpen() {}

    static boolean installed() { return FabricLoader.getInstance().isModLoaded("quickshulker"); }
    public static boolean available() { return installed() && Api.OPEN != null && ClientPlayNetworking.canSend(CHANNEL); }
    static int menuSlot(int playerSlot) { return playerSlot < 9 ? 36 + playerSlot : playerSlot; }
    static void open(int inventoryMenuSlot) throws ReflectiveOperationException {
        opening = true;
        try { Api.OPEN.invoke(null, inventoryMenuSlot); } finally { opening = false; }
    }

    public static boolean externalRequest(Packet<?> packet) {
        return !opening && packet instanceof ServerboundCustomPayloadPacket custom && CHANNEL.equals(custom.payload().type().id());
    }

    static Method opener(Class<?> packet) throws ReflectiveOperationException {
        if (!CustomPacketPayload.class.isAssignableFrom(packet)) return null;
        var method = packet.getMethod("sendOpenPacket", int.class);
        if (!Modifier.isStatic(method.getModifiers()) || method.getReturnType() != void.class) return null;
        var field = packet.getField("OPEN_SHULKER_PACKET_ID");
        if (!Modifier.isStatic(field.getModifiers()) || !Modifier.isFinal(field.getModifiers())
                || field.getType() != CustomPacketPayload.Type.class) return null;
        var type = (CustomPacketPayload.Type<?>) field.get(null);
        return type != null && CHANNEL.equals(type.id()) ? method : null;
    }

    private static final class Api {
        private static final Method OPEN = find();
        private static Method find() {
            try {
                return opener(Class.forName("net.kyrptonaught.quickshulker.network.OpenShulkerPacket", false,
                        QuickOpen.class.getClassLoader()));
            } catch (ReflectiveOperationException | LinkageError | RuntimeException unsupported) {
                return null;
            }
        }
    }
}
