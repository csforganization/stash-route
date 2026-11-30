package dev.stashroute.panel;

import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.WarehouseStore;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Client-thread inputs. No remote inventory reads are performed here. */
public record PanelContext(
        Supplier<?> scope,
        Supplier<WarehouseStore.Bucket> bucket,
        Supplier<String> activeRegionId,
        Consumer<String> chooseRegion,
        Predicate<ContainerKey> loaded) {

    /**
     * Scope values are equality-comparable world/dimension identities (null while disconnected).
     * The active-region supplier and writer are for that scope only; null means no explicit choice.
     * The bucket supplier may return null while unavailable.
     */
    public PanelContext {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(bucket, "bucket");
        Objects.requireNonNull(activeRegionId, "activeRegionId");
        Objects.requireNonNull(chooseRegion, "chooseRegion");
        Objects.requireNonNull(loaded, "loaded");
    }
}
