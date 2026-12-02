package dev.stashroute.panel;

import dev.stashroute.client.SearchQuery;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;

/** Snapshot of real client creative tab contents, with component-exact entries. */
public final class PreparationCatalog {
    private static final System.Logger LOG = System.getLogger(PreparationCatalog.class.getName());
    private static final List<String> VANILLA_ORDER = List.of("building_blocks", "colored_blocks", "natural_blocks",
            "functional_blocks", "redstone_blocks", "tools_and_utilities", "combat", "food_and_drinks", "ingredients", "spawn_eggs");

    record Category(Identifier id, Component title, ItemStack icon, List<ItemIdentity> items) {
        Category {
            title = title.copy();
            icon = icon.copy();
            items = List.copyOf(items);
        }
        @Override public Component title() { return title.copy(); }
        @Override public ItemStack icon() { return icon.copy(); }
    }

    private final List<Category> categories;
    private final List<ItemIdentity> all;

    private PreparationCatalog(List<Category> categories, Collection<ItemIdentity> all) {
        this.categories = List.copyOf(categories);
        this.all = List.copyOf(new LinkedHashSet<>(all));
    }

    /** Capture on the client thread while the connection's registry and component defaults are current. */
    public static PreparationCatalog capture(ClientPacketListener listener) {
        FeatureFlagSet features = listener == null ? null : listener.enabledFeatures();
        if (listener != null) {
            try {
                CreativeModeTabs.tryRebuildTabContents(features, false, listener.registryAccess());
                var tabs = new ArrayList<Category>();
                for (var registered : BuiltInRegistries.CREATIVE_MODE_TAB.entrySet()) {
                    var tab = registered.getValue();
                    if (tab.getType() != CreativeModeTab.Type.CATEGORY) continue;
                    var items = entries(tab.getDisplayItems(), features);
                    if (!items.isEmpty()) tabs.add(new Category(registered.getKey().identifier(),
                            tab.getDisplayName(), tab.getIconItem(), items));
                }
                tabs.sort(Comparator.comparingInt((Category category) -> vanillaRank(category.id()))
                        .thenComparing(Category::id));
                if (!tabs.isEmpty()) {
                    var all = new LinkedHashSet<ItemIdentity>();
                    tabs.forEach(tab -> all.addAll(tab.items()));
                    all.addAll(entries(CreativeModeTabs.searchTab().getDisplayItems(), features));
                    return new PreparationCatalog(tabs, all);
                }
            } catch (RuntimeException | LinkageError badTab) {
                // A broken external creative tab is not grounds to disable the editor.
                LOG.log(System.Logger.Level.WARNING, "Could not read creative tabs for preparation", badTab);
            }
        }
        var defaults = new ArrayList<ItemIdentity>();
        BuiltInRegistries.ITEM.entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().identifier()))
                .forEach(entry -> {
                    var item = entry.getValue();
                    try {
                        if (features == null || item.isEnabled(features)) {
                            var stack = item.getDefaultInstance();
                            if (!stack.isEmpty()) defaults.add(ItemIdentity.of(stack));
                        }
                    } catch (RuntimeException | LinkageError badItem) {
                        // Skip a malformed modded default without losing the searchable registry list.
                    }
                });
        return new PreparationCatalog(List.of(), defaults);
    }

    List<Category> categories() { return categories; }

    /** Category and query compose; a query never changes the stored material identities. */
    List<ItemIdentity> search(Category category, String query) {
        return filter(category == null ? all : category.items(), query);
    }

    static List<ItemIdentity> filter(List<ItemIdentity> source, String query) {
        var search = new SearchQuery(query);
        if (search.isEmpty()) return source;
        return source.stream().filter(identity -> {
            var stack = identity.stack();
            var base = stack.get(DataComponents.ITEM_NAME);
            return search.matches(BuiltInRegistries.ITEM.getKey(identity.itemType()).toString(),
                    stack.getHoverName().getString(), base == null ? "" : base.getString());
        }).toList();
    }

    static List<ItemIdentity> entries(Collection<ItemStack> items, FeatureFlagSet features) {
        return items.stream().filter(stack -> !stack.isEmpty() && (features == null || stack.getItem().isEnabled(features)))
                .map(ItemIdentity::of).distinct().toList();
    }

    private static int vanillaRank(Identifier id) {
        if (!Identifier.DEFAULT_NAMESPACE.equals(id.getNamespace())) return VANILLA_ORDER.size() + 1;
        int known = VANILLA_ORDER.indexOf(id.getPath());
        return known < 0 ? VANILLA_ORDER.size() : known;
    }
}
