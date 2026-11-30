package dev.stashroute.panel;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Component-exact cache aggregation. Inputs contain one slot list per classified logical container. */
public final class WarehouseCatalog {
    private static final Pattern SEARCH_TERM = Pattern.compile("\\S+", Pattern.UNICODE_CHARACTER_CLASS);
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
        List<String> terms = SEARCH_TERM.matcher(query.toLowerCase(Locale.ROOT)).results()
                .map(MatchResult::group).toList();
        if (terms.isEmpty()) return entries;
        return entries.stream().filter(entry -> matches(entry.stack(), terms)).toList();
    }

    List<Entry> view(String query, StockSort order, Locale locale) {
        return view(query, order, locale, Map.of());
    }

    List<Entry> view(String query, StockSort order, Locale locale, Map<net.minecraft.resources.Identifier, Integer> creativeRanks) {
        return order.order(search(query), locale, creativeRanks);
    }

    private static boolean matches(ItemStack stack, List<String> terms) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        String hoverName = stack.getHoverName().getString().toLowerCase(Locale.ROOT);
        Component itemName = stack.get(DataComponents.ITEM_NAME);
        String baseName = itemName == null ? "" : itemName.getString().toLowerCase(Locale.ROOT);
        for (String term : terms) {
            if (!id.contains(term) && !hoverName.contains(term) && !baseName.contains(term)) return false;
        }
        return true;
    }

    int scanned() {
        return scanned;
    }

    int unscanned() {
        return unscanned;
    }

    public record Entry(ItemIdentity item, long amount) {
        /** A defensive icon copy; the aggregate count is exposed by amount(). */
        public ItemStack stack() {
            return item.stack();
        }
    }
}
