package dev.stashroute.transfer;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;

/** IPN's documented access facade exposes active locks as backing player-inventory indices. */
final class InventoryProfilesSlots {
    /** One read of the optional bridge: empty-but-available locks still enable compaction. */
    record Policy(boolean compact, Set<Integer> locked) {
        static final Policy VANILLA = new Policy(false, Set.of());

        Policy { locked = Set.copyOf(locked); }

        boolean isLocked(int playerSlot) { return locked.contains(playerSlot); }
    }

    private InventoryProfilesSlots() {}

    static Policy policy() {
        var slots = readLocks();
        return slots == null ? Policy.VANILLA : new Policy(true, slots);
    }

    static boolean optimizationAvailable() { return readLocks() != null; }

    static Set<Integer> locked() {
        var slots = readLocks();
        return slots == null ? Set.of() : slots;
    }

    private static Set<Integer> readLocks() {
        var mod = FabricLoader.getInstance().getModContainer("inventoryprofilesnext");
        if (mod.isEmpty() || !mod.get().getMetadata().getVersion().getFriendlyString().equals("2.3.8")
                || Api.INSTANCE == null || Api.LOCKS == null) return null;
        try {
            var slots = (List<?>) Api.LOCKS.invoke(Api.INSTANCE.invoke(null));
            var result = new HashSet<Integer>();
            for (var slot : slots) if (slot instanceof Integer i && i >= 0 && i < TransferMenu.PLAYER_SLOTS) result.add(i);
            return Set.copyOf(result);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static final class Api {
        private static final Method INSTANCE = bind("getInstance");
        private static final Method LOCKS = bind("getLockedSlots");
        private static Method bind(String name) {
            try {
                return Class.forName("org.anti_ad.mc.ipn.api.access.IPN", false, InventoryProfilesSlots.class.getClassLoader())
                        .getMethod(name);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }
}
