package dev.stashroute.transfer;

import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.Region;
import dev.stashroute.storage.StoredContainer;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Snapshots the eligible, already classified logical containers in one explicit region. */
public final class RegionScan {
    public enum Mode { MISSING, ALL }

    private RegionScan() {}

    public static Set<ContainerKey> targets(Region region, Map<ContainerKey, StoredContainer> entries, Mode mode) {
        if (region == null) return Set.of();
        var keys = new HashSet<ContainerKey>();
        entries.forEach((key, entry) -> {
            if (region.contains(key) && (mode == Mode.ALL || !entry.scanned())) keys.add(key);
        });
        return Set.copyOf(keys);
    }
}
