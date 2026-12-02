package dev.stashroute.client;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.panel.ProjectionRequest;
import dev.stashroute.storage.Region;
import dev.stashroute.storage.ShulkerStacks;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.storage.WarehouseStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/** Read-only deficit of the saved checklist, independent of any automatic transfer. Client thread. */
final class PreparationTracker {
    enum State { INVENTORY_ONLY, WAREHOUSE_MISSING, NOT_SCANNED, PARTIAL_CACHE, CACHED }
    record Row(ItemIdentity item, long requested, long carried, long cached, long missing) {}
    record Snapshot(ProjectionRequest request, List<Row> rows, String warehouse, State state) {
        Snapshot { rows = List.copyOf(rows); }
    }
    record Stock(Map<ItemIdentity, Long> counts, State state) {}

    private WarehouseStore.Bucket warehouseBucket;
    private ProjectionRequest stockRequest;
    private Region stockRegion;
    private long stockRevision, nextStockRefresh;
    private Stock stock = new Stock(Map.of(), State.INVENTORY_ONLY);
    private Map<ItemIdentity, Long> knownCarried = Map.of();
    private Snapshot snapshot;

    Snapshot view() { return snapshot; }

    void update(WarehouseStore.Bucket bucket, ProjectionRequest request, LocalPlayer player, long tick) {
        if (bucket == null || request == null || request.targets().isEmpty() || player == null) {
            warehouseBucket = null;
            stockRequest = null;
            stockRegion = null;
            stock = new Stock(Map.of(), State.INVENTORY_ONLY);
            knownCarried = Map.of();
            snapshot = null;
            return;
        }
        Region region = request.warehouseId().isEmpty() ? null : bucket.regions().stream()
                .filter(r -> r.id().equals(request.warehouseId())).findFirst().orElse(null);
        var inventory = player.getInventory();
        var carried = new HashMap<ItemIdentity, Long>();
        for (var stack : inventory.getNonEquipmentItems()) count(request, carried, stack);
        count(request, carried, player.getOffhandItem());
        boolean carriedChanged = !carried.equals(knownCarried);
        boolean scopeChanged = bucket != warehouseBucket || request != stockRequest || !java.util.Objects.equals(region, stockRegion);
        // Don't publish newly carried stock alongside the previous version of a changed warehouse.
        boolean stockChanged = scopeChanged || region != null && stockRevision != bucket.revision()
                && (carriedChanged || tick >= nextStockRefresh);
        if (stockChanged) {
            warehouseBucket = bucket;
            stockRequest = request;
            stockRegion = region;
            stockRevision = bucket.revision();
            nextStockRefresh = tick + 4;
            if (region == null) stock = new Stock(Map.of(), request.warehouseId().isEmpty() ? State.INVENTORY_ONLY : State.WAREHOUSE_MISSING);
            else stock = warehouseStock(request, bucket.entries().entrySet().stream()
                    .filter(entry -> region.contains(entry.getKey())).map(Map.Entry::getValue).toList());
        }
        if (stockChanged || snapshot == null || carriedChanged) {
            knownCarried = Map.copyOf(carried);
            snapshot = new Snapshot(request, missing(request, knownCarried, stock.counts()), region == null ? "" : region.name(), stock.state());
        }
    }

    static List<Row> missing(ProjectionRequest request, Map<ItemIdentity, Long> carried, Map<ItemIdentity, Long> cached) {
        var rows = new ArrayList<Row>();
        request.targets().forEach((item, requested) -> {
            long held = carried.getOrDefault(item, 0L), known = cached.getOrDefault(item, 0L);
            long outstanding = Math.max(0, Math.max(0, requested - held) - known);
            if (outstanding > 0) rows.add(new Row(item, requested, held, known, outstanding));
        });
        return List.copyOf(rows);
    }

    static Stock warehouseStock(ProjectionRequest request, List<StoredContainer> entries) {
        var counts = new HashMap<ItemIdentity, Long>();
        int scanned = 0;
        for (var entry : entries) {
            var slots = entry.slots();
            if (slots == null) continue;
            scanned++;
            for (var stack : slots) count(request, counts, stack);
        }
        State state = scanned == 0 ? State.NOT_SCANNED : scanned < entries.size() ? State.PARTIAL_CACHE : State.CACHED;
        return new Stock(Map.copyOf(counts), state);
    }

    private static void count(ProjectionRequest request, Map<ItemIdentity, Long> to, ItemStack stack) {
        if (stack.isEmpty()) return;
        add(request, to, stack, stack.getCount());
        // Count physically stored materials, not search icons. Do not descend into arbitrary or nested containers.
        ShulkerStacks.items(stack).forEach(material -> add(request, to, material, (long) material.getCount() * stack.getCount()));
    }

    private static void add(ProjectionRequest request, Map<ItemIdentity, Long> to, ItemStack stack, long count) {
        var key = ItemIdentity.of(stack);
        // Each ledger can saturate at target; additional stock cannot change any displayed deficit.
        long target = request.targets().getOrDefault(key, 0L);
        if (target == 0) return;
        long old = to.getOrDefault(key, 0L);
        if (old < target) to.put(key, old + Math.min(target - old, count));
    }
}
