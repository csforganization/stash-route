package dev.stashroute.transfer;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.fabricmc.loader.api.FabricLoader;

/** IPN's documented access facade exposes active locks as backing player-inventory indices. */
final class InventoryProfilesSlots {
    /** One read of the optional bridge: empty-but-available locks still enable compaction. */
    record Policy(boolean compact, Set<Integer> locked) {
        static final Policy VANILLA = new Policy(false, Set.of());
        // An installed but unreadable lock provider is not permission to move player items.
        static final Policy UNVERIFIED = new Policy(false, IntStream.range(0, TransferMenu.PLAYER_SLOTS)
                .boxed().collect(Collectors.toUnmodifiableSet()));

        Policy { locked = Set.copyOf(locked); }

        boolean isLocked(int playerSlot) { return locked.contains(playerSlot); }
    }

    private InventoryProfilesSlots() {}

    static Policy policy() {
        if (!FabricLoader.getInstance().isModLoaded("inventoryprofilesnext")) return Policy.VANILLA;
        if (Api.BINDING == null) return Policy.UNVERIFIED;
        try {
            var binding = Api.BINDING;
            return fromLocks(binding.locks.invoke(binding.instance.invoke(null)));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return Policy.UNVERIFIED;
        }
    }

    static boolean optimizationAvailable() { return policy().compact(); }

    static Set<Integer> locked() { return policy().locked(); }

    static Policy fromLocks(Object raw) {
        if (!(raw instanceof List<?> slots)) return Policy.UNVERIFIED;
        var result = new HashSet<Integer>();
        for (var slot : slots) {
            if (!(slot instanceof Integer i) || i < 0 || i >= TransferMenu.PLAYER_SLOTS) return Policy.UNVERIFIED;
            result.add(i);
        }
        return new Policy(true, result);
    }

    private record Api(Method instance, Method locks) {
        private static final Api BINDING = bind();
        private static Api bind() {
            try {
                var type = Class.forName("org.anti_ad.mc.ipn.api.access.IPN", false, InventoryProfilesSlots.class.getClassLoader());
                var instance = type.getMethod("getInstance");
                var locks = type.getMethod("getLockedSlots");
                if (!Modifier.isStatic(instance.getModifiers()) || !type.isAssignableFrom(instance.getReturnType())
                        || Modifier.isStatic(locks.getModifiers()) || !List.class.isAssignableFrom(locks.getReturnType())) return null;
                return new Api(instance, locks);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }
}
