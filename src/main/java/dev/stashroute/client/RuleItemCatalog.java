package dev.stashroute.client;

import dev.stashroute.storage.Rule;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** Searchable representative stacks; the editable and persisted selection is always a set of exact IDs. */
final class RuleItemCatalog {
    private final Map<Identifier, Entry> entries = new TreeMap<>();
    private final Set<Identifier> selected;

    RuleItemCatalog(Set<Identifier> selected) {
        this.selected = new HashSet<>(selected);
    }

    void index(Stream<ItemStack> icons) {
        entries.clear();
        icons.filter(icon -> !icon.isEmpty()).forEachOrdered(icon -> {
            Identifier id = BuiltInRegistries.ITEM.getKey(icon.getItem());
            entries.computeIfAbsent(id, key -> new Entry(key, icon, icon.getHoverName().getString().toLowerCase(Locale.ROOT)));
        });
    }

    List<Entry> search(String query, boolean selectedOnly) {
        String[] terms = query.strip().toLowerCase(Locale.ROOT).split("(?U)\\s+");
        // Missing saved IDs have no real stack. Show placeholders only in the selected-items view.
        Stream<Entry> source = selectedOnly ? selected.stream().sorted().map(id -> {
            Entry entry = entries.get(id);
            return entry == null ? new Entry(id, ItemStack.EMPTY, "") : entry;
        }) : entries.values().stream();
        return source.filter(entry -> entry.matches(terms)).toList();
    }

    boolean isSelected(Identifier id) { return selected.contains(id); }
    int selectionSize() { return selected.size(); }
    long unavailableCount() { return selected.stream().filter(id -> !entries.containsKey(id)).count(); }

    void toggle(Identifier id) {
        if (!selected.remove(id) && entries.containsKey(id)) selected.add(id);
    }

    Optional<Rule> rule(Rule.Mode mode, int size) {
        if (mode == Rule.Mode.WHITELIST && selected.isEmpty()) return Optional.empty();
        return Optional.of(new Rule(mode, mode == Rule.Mode.STACK_SIZE ? Set.of() : selected, size));
    }

    record Entry(Identifier id, ItemStack icon, String normalizedName) {
        private boolean matches(String[] terms) {
            String key = id.toString();
            for (String term : terms) {
                if (!key.contains(term) && !normalizedName.contains(term)) return false;
            }
            return true;
        }
    }
}
