package dev.stashroute.panel;

import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.Region;
import dev.stashroute.storage.StoredContainer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;

/** Shared policy for the displayed catalog and eligible execution keys. */
public record WarehouseScope(Mode mode, Region region, List<Region> choices, List<Region> excludedRegions) {
    public enum Mode { INACTIVE, LOADED, CHOOSE, REGION }

    public static WarehouseScope resolve(BlockPos position, List<Region> regions, String activeRegionId) {
        if (position == null) return new WarehouseScope(Mode.INACTIVE, null, List.of(), List.of());
        List<Region> containing = regions.stream().filter(r -> r.contains(position)).toList();
        if (containing.isEmpty()) return new WarehouseScope(Mode.LOADED, null, List.of(), List.copyOf(regions));
        if (containing.size() == 1) return new WarehouseScope(Mode.REGION, containing.getFirst(), containing, List.of());
        for (Region candidate : containing) {
            if (candidate.id().equals(activeRegionId)) return new WarehouseScope(Mode.REGION, candidate, containing, List.of());
        }
        return new WarehouseScope(Mode.CHOOSE, null, containing, List.of());
    }

    public boolean allows(ContainerKey key, Predicate<ContainerKey> loaded) {
        return switch (mode) {
            case LOADED -> excludedRegions.stream().noneMatch(r -> r.contains(key)) && loaded.test(key);
            case REGION -> region.contains(key);
            default -> false;
        };
    }

    public Map<ContainerKey, StoredContainer> included(Map<ContainerKey, StoredContainer> entries, Predicate<ContainerKey> loaded) {
        if (!active()) return Map.of();
        var included = new LinkedHashMap<ContainerKey, StoredContainer>();
        entries.forEach((key, entry) -> { if (allows(key, loaded)) included.put(key, entry); });
        return included;
    }

    public boolean active() {
        return mode == Mode.LOADED || mode == Mode.REGION;
    }
}
