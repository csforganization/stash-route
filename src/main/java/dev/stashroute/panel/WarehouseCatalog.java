package dev.stashroute.panel;

import dev.stashroute.client.SearchQuery;
import dev.stashroute.storage.ShulkerStacks;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Component-exact cache aggregation. Inputs contain one slot list per classified logical container. */
public final class WarehouseCatalog {
    private final Map<ItemIdentity, Long> totals;
    private final List<Entry> entries;
    private final int scanned;
    private final int unscanned;

    private WarehouseCatalog(Map<ItemIdentity, Long> totals, int scanned, int unscanned) {
        this.totals = Map.copyOf(totals);
        this.entries = totals.entrySet().stream().map(e -> new Entry(e.getKey(), e.getValue())).toList();
        this.scanned = scanned;
        this.unscanned = unscanned;
    }

    /** A null list denotes never scanned; an empty list denotes scanned and empty. */
    public static WarehouseCatalog fromSlots(Iterable<? extends List<ItemStack>> containers) {
        Map<ItemIdentity, Long> totals = new LinkedHashMap<>();
        int scanned = 0;
        int unscanned = 0;
        for (List<ItemStack> slots : containers) {
            if (slots == null) {
                unscanned++;
                continue;
            }
            scanned++;
            for (ItemStack slot : slots) {
                if (!slot.isEmpty()) {
                    totals.merge(ItemIdentity.of(slot), (long) slot.getCount(), WarehouseCatalog::saturatedSum);
                }
            }
        }
        return new WarehouseCatalog(totals, scanned, unscanned);
    }

    private static long saturatedSum(long a, long b) {
        return a > Long.MAX_VALUE - b ? Long.MAX_VALUE : a + b;
    }

    long amount(ItemIdentity item) {
        return totals.getOrDefault(item, 0L);
    }

    public List<Entry> entries() {
        return entries;
    }

    /** A view over the aggregate: every term must match a name or the registry ID. */
    List<Entry> search(String query) {
        var search = new SearchQuery(query);
        if (search.isEmpty()) return entries;
        return entries.stream().filter(entry -> {
            var boxOrItem = entry.stack();
            return matches(boxOrItem, search) || ShulkerStacks.items(boxOrItem).anyMatch(item -> matches(item, search));
        }).toList();
    }

    List<Entry> view(String query, StockSort order, Locale locale) {
        return view(query, order, locale, Map.of());
    }

    List<Entry> view(String query, StockSort order, Locale locale, Map<net.minecraft.resources.Identifier, Integer> creativeRanks) {
        return order.order(search(query), locale, creativeRanks);
    }

    private static boolean matches(ItemStack stack, SearchQuery query) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        String hoverName = stack.getHoverName().getString();
        Component itemName = stack.get(DataComponents.ITEM_NAME);
        String baseName = itemName == null ? "" : itemName.getString();
        return query.matches(id, hoverName, baseName);
    }

    int scanned() {
        return scanned;
    }

    int unscanned() {
        return unscanned;
    }

    public record Entry(ItemIdentity item, long amount) {
        /** The actual box or item; search, tooltip and transfer identity use this stack. */
        public ItemStack stack() {
            return item.stack();
        }

        public ItemStack contentBadge() { return ShulkerStacks.contentBadge(stack()); }
    }
}
