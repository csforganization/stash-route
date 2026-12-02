package dev.stashroute.transfer;

import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.StoredContainer;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Chooses scan targets from the single current warehouse view (already classified, in scope). */
public final class RegionScan {
    public enum Mode { MISSING, ALL }

    private RegionScan() {}

    public static Set<ContainerKey> targets(Map<ContainerKey, StoredContainer> included, Mode mode) {
        var keys = new HashSet<ContainerKey>();
        included.forEach((key, entry) -> {
            if (mode == Mode.ALL || !entry.scanned()) keys.add(key);
        });
        return Set.copyOf(keys);
    }
}
