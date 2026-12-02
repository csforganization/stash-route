package dev.stashroute.panel;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Immutable list and independent options, from either manual editing or an imported file. */
public record ProjectionRequest(String name, Map<ItemIdentity, Long> targets, boolean singleItem, boolean craft,
                                String warehouseId) {
    public ProjectionRequest(String name, Map<ItemIdentity, Long> targets, boolean singleItem, boolean craft) {
        this(name, targets, singleItem, craft, "");
    }

    public ProjectionRequest {
        Objects.requireNonNull(name);
        Objects.requireNonNull(warehouseId);
        var copy = new LinkedHashMap<ItemIdentity, Long>();
        targets.forEach((item, amount) -> {
            if (item == null || amount == null || amount <= 0) throw new IllegalArgumentException("Invalid material count");
            copy.put(item, amount);
        });
        targets = Collections.unmodifiableMap(copy);
    }
}
