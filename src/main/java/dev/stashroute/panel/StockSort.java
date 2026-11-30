package dev.stashroute.panel;

import java.text.Collator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import static dev.stashroute.panel.PanelText.text;

/** Display-only order for the stock grid. Stable sorts preserve encounter order for identical keys. */
enum StockSort {
    ORIGINAL, COUNT_DESC, COUNT_ASC, NAME_ASC, NAME_DESC, MOD, CREATIVE;

    Component label() {
        return switch (this) {
            case ORIGINAL -> text("sort_original", "Original order", "原始顺序");
            case COUNT_DESC -> text("sort_count_desc", "Quantity: high to low", "数量：从多到少");
            case COUNT_ASC -> text("sort_count_asc", "Quantity: low to high", "数量：从少到多");
            case NAME_ASC -> text("sort_name_asc", "Name: ascending", "名称：升序");
            case NAME_DESC -> text("sort_name_desc", "Name: descending", "名称：降序");
            case MOD -> text("sort_mod", "Mod, then name", "按模组分组，再按名称");
            case CREATIVE -> text("sort_creative", "Creative tab order", "创造栏顺序");
        };
    }

    List<WarehouseCatalog.Entry> order(List<WarehouseCatalog.Entry> entries, Locale locale, Map<Identifier, Integer> creativeRanks) {
        if (this == ORIGINAL || entries.size() < 2) return entries;
        if (this == CREATIVE) {
            if (creativeRanks.isEmpty()) return entries;
            return entries.stream().sorted(Comparator.comparingInt(entry -> creativeRanks.getOrDefault(
                    BuiltInRegistries.ITEM.getKey(entry.item().itemType()), Integer.MAX_VALUE))).toList();
        }
        var collator = Collator.getInstance(locale);
        Comparator<Row> name = Comparator.comparing(Row::name, collator);
        Comparator<Row> id = Comparator.comparing(Row::id);
        Comparator<Row> count = Comparator.comparingLong(row -> row.entry().amount());
        Comparator<Row> order = switch (this) {
            case COUNT_DESC -> count.reversed().thenComparing(name).thenComparing(id);
            case COUNT_ASC -> count.thenComparing(name).thenComparing(id);
            case NAME_ASC -> name.thenComparing(id);
            case NAME_DESC -> name.reversed().thenComparing(id);
            case MOD -> Comparator.comparing((Row row) -> row.id().getNamespace()).thenComparing(name).thenComparing(id);
            case ORIGINAL, CREATIVE -> throw new AssertionError("Special order returned above");
        };
        return entries.stream().map(entry -> {
            var stack = entry.stack();
            return new Row(entry, stack.getHoverName().getString(), BuiltInRegistries.ITEM.getKey(stack.getItem()));
        }).sorted(order).map(Row::entry).toList();
    }

    private record Row(WarehouseCatalog.Entry entry, String name, Identifier id) {}
}
