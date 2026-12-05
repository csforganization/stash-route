package dev.stashroute.storage;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Optional;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Observes Carpet's existing rule sync, without sending commands or owning its network channel. */
public final class CarpetLargeBarrel {
    private static final Identifier CHANNEL = Identifier.fromNamespaceAndPath("carpet", "hello");
    private static final String RULE = "largeBarrel";
    // TIS registers this rule on Carpet's primary settings manager.
    private static final Field LOCAL_RULE = optionalLocalRule();
    private static final Method NETWORK_DATA = optionalNetworkData();
    private static ClientLevel enabledLevel;

    private CarpetLargeBarrel() {}

    public static boolean enabled(ClientLevel level) {
        return level != null && level == enabledLevel;
    }

    public static void bind(ClientLevel level, boolean enabled) {
        enabledLevel = enabled ? level : null;
    }

    public static Boolean integratedRule() {
        if (LOCAL_RULE == null) return null;
        try {
            return LOCAL_RULE.getBoolean(null);
        } catch (IllegalAccessException | LinkageError incompatible) {
            return null;
        }
    }

    public static Optional<Boolean> remoteRule(CustomPacketPayload payload) {
        if (NETWORK_DATA == null || !CHANNEL.equals(payload.type().id())
                || !NETWORK_DATA.getDeclaringClass().isInstance(payload)) return Optional.empty();
        try {
            return ruleFromTag((CompoundTag) NETWORK_DATA.invoke(payload));
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            return Optional.empty();
        }
    }

    static Optional<Boolean> ruleFromTag(CompoundTag data) {
        if (data == null || !(data.get("Rules") instanceof CompoundTag rules)) return Optional.empty();
        String value = null;
        for (String key : rules.keySet()) {
            if (!(rules.get(key) instanceof CompoundTag entry)
                    || !"carpet".equals(entry.getString("Manager").orElse(null))
                    || !RULE.equals(entry.getString("Rule").orElse(null))) continue;
            if (value != null) return Optional.empty();
            value = entry.getString("Value").orElse("");
        }
        return "true".equals(value) ? Optional.of(true) : "false".equals(value) ? Optional.of(false) : Optional.empty();
    }

    private static Field optionalLocalRule() {
        if (!FabricLoader.getInstance().isModLoaded("carpet-tis-addition")) return null;
        try {
            var field = Class.forName("carpettisaddition.CarpetTISAdditionSettings", false, CarpetLargeBarrel.class.getClassLoader())
                    .getField(RULE);
            return Modifier.isStatic(field.getModifiers()) && field.getType() == boolean.class ? field : null;
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            return null;
        }
    }

    private static Method optionalNetworkData() {
        if (!FabricLoader.getInstance().isModLoaded("carpet")) return null;
        try {
            var method = Class.forName("carpet.network.CarpetClient$CarpetPayload", false, CarpetLargeBarrel.class.getClassLoader())
                    .getMethod("data");
            return !Modifier.isStatic(method.getModifiers()) && method.getReturnType() == CompoundTag.class ? method : null;
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            return null;
        }
    }
}
