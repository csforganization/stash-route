package dev.stashroute.client;

import dev.stashroute.storage.Rule;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;

/** Snapshot of the real creative tabs for the current server's registries and enabled features. */
final class CreativeCategoryCatalog implements Rule.CategoryMembership {
    static final CreativeCategoryCatalog EMPTY = new CreativeCategoryCatalog(List.of(), Map.of());
    private static final List<String> PRIMARY_VANILLA = List.of(
            "building_blocks", "functional_blocks", "tools_and_utilities", "combat");

    record Entry(Identifier id, Component name, ItemStack icon, int itemCount) {}

    private final List<Entry> entries;
    private final Map<Identifier, Set<Identifier>> members;

    private CreativeCategoryCatalog(List<Entry> entries, Map<Identifier, Set<Identifier>> members) {
        this.entries = List.copyOf(entries);
        this.members = Map.copyOf(members);
    }

    static CreativeCategoryCatalog capture(ClientPacketListener listener) {
        var features = listener.enabledFeatures();
        CreativeModeTabs.tryRebuildTabContents(features, false, listener.registryAccess());
        List<Entry> entries = new ArrayList<>();
        Map<Identifier, Set<Identifier>> members = new HashMap<>();
        Set<String> namespacesWithTabs = new HashSet<>();
        BuiltInRegistries.CREATIVE_MODE_TAB.entrySet().forEach(registered -> {
            CreativeModeTab tab = registered.getValue();
            if (tab.getType() != CreativeModeTab.Type.CATEGORY) return;
            Identifier id = registered.getKey().identifier();
            // A registered but presently empty tab is not permission to widen that mod's category.
            namespacesWithTabs.add(id.getNamespace());
            Set<Identifier> items = new HashSet<>();
            for (ItemStack stack : tab.getDisplayItems()) {
                if (!stack.isEmpty() && stack.getItem().isEnabled(features)) {
                    items.add(BuiltInRegistries.ITEM.getKey(stack.getItem()));
                }
            }
            if (items.isEmpty()) return;
            members.put(id, Set.copyOf(items));
            entries.add(new Entry(id, tab.getDisplayName(), tab.getIconItem().copy(), items.size()));
        });
        entries.sort(Comparator.comparingInt((Entry entry) -> tabOrder(entry.id()))
                .thenComparing(entry -> entry.id().toString()));

        // Some mods contribute to vanilla tabs but do not register a tab of their own.
        // Give those namespaces a real, stable item group rather than relying on translations as IDs.
        Map<String, Set<Identifier>> extras = new java.util.TreeMap<>();
        BuiltInRegistries.ITEM.entrySet().forEach(registered -> {
            Identifier item = registered.getKey().identifier();
            String namespace = item.getNamespace();
            if (!namespace.equals(Identifier.DEFAULT_NAMESPACE) && !namespacesWithTabs.contains(namespace)
                    && registered.getValue().isEnabled(features)) {
                extras.computeIfAbsent(namespace, ignored -> new HashSet<>()).add(item);
            }
        });
        extras.forEach((namespace, items) -> {
            Identifier id = Identifier.fromNamespaceAndPath("stashroute", "mod_namespace/" + namespace);
            if (members.putIfAbsent(id, Set.copyOf(items)) != null) return;
            String label = FabricLoader.getInstance().getModContainer(namespace)
                    .map(mod -> mod.getMetadata().getName()).orElse(namespace);
            Identifier first = items.stream().min(Comparator.comparing(Identifier::toString)).orElseThrow();
            entries.add(new Entry(id, Component.literal(label),
                    new ItemStack(BuiltInRegistries.ITEM.getValue(first)), items.size()));
        });
        return new CreativeCategoryCatalog(entries, members);
    }

    private static int tabOrder(Identifier id) {
        if (!id.getNamespace().equals(Identifier.DEFAULT_NAMESPACE)) return PRIMARY_VANILLA.size() + 1;
        int preferred = PRIMARY_VANILLA.indexOf(id.getPath());
        return preferred < 0 ? PRIMARY_VANILLA.size() : preferred;
    }

    List<Entry> entries() { return entries; }

    @Override public boolean contains(Identifier category, Identifier item) {
        return members.getOrDefault(category, Set.of()).contains(item);
    }
}
