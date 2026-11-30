package dev.stashroute.panel;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;

/** Snapshot of the first position of each item in the current creative category tabs. */
final class CreativeStockOrder {
    private static final System.Logger LOGGER = System.getLogger(CreativeStockOrder.class.getName());

    private CreativeStockOrder() {}

    static Map<Identifier, Integer> capture(ClientPacketListener connection) {
        if (connection == null) return Map.of();
        try {
            // Build normal (not operator-only) creative contents for this connection even in Survival.
            CreativeModeTabs.tryRebuildTabContents(connection.enabledFeatures(), false, connection.registryAccess());
            return firstRanks(CreativeModeTabs.tabs().stream()
                    .filter(tab -> tab.getType() == CreativeModeTab.Type.CATEGORY)
                    .flatMap(tab -> tab.getDisplayItems().stream())
                    .filter(stack -> !stack.isEmpty())
                    .map(ItemStack::getItem)
                    .map(BuiltInRegistries.ITEM::getKey).toList());
        } catch (RuntimeException failure) {
            // A mod's creative-tab callback must not prevent access to the warehouse in Survival.
            LOGGER.log(System.Logger.Level.WARNING, "Could not read creative tab order", failure);
            return Map.of();
        }
    }

    static Map<Identifier, Integer> firstRanks(Iterable<Identifier> displayOrder) {
        var ranks = new HashMap<Identifier, Integer>();
        for (var id : displayOrder) ranks.putIfAbsent(id, ranks.size());
        return Map.copyOf(ranks);
    }
}
