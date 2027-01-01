package dev.stashroute.transfer;

import dev.stashroute.panel.TransferOrder;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import net.minecraft.world.item.ItemStack;

/** Reserve each warehouse slot at most once per wave, including piles combined in one player slot. */
final class UnpackCapacity {
    private final Map<ContainerKey, StoredContainer> destinations;
    private final Rule.CategoryMembership categories;
    private final Map<ContainerKey, List<ItemStack>> simulated = new HashMap<>();
    private final Set<ContainerKey> stale = new HashSet<>();

    UnpackCapacity(Map<ContainerKey, StoredContainer> destinations, Rule.CategoryMembership categories) {
        this.destinations = destinations;
        this.categories = categories;
    }

    Set<ContainerKey> toRefresh(Set<ContainerKey> checked) {
        var pending = new HashSet<>(stale);
        pending.removeAll(checked);
        return pending;
    }

    int reserve(ItemStack stack) {
        int limit = Math.min(stack.getCount(), stack.getMaxStackSize());
        int reserved = 0;
        for (var target : destinations.entrySet()) {
            var entry = target.getValue();
            int rank = TransferInventory.cacheRank(TransferOrder.Direction.DEPOSIT, entry, stack, categories);
            if (rank < 0) continue;
            if (rank > 0) {
                // An unknown or cached-full destination warrants a read, never a speculative pickup.
                stale.add(target.getKey());
                continue;
            }
            var slots = simulated.computeIfAbsent(target.getKey(), k -> new ArrayList<>(entry.slots()));
            int amount = Math.min(limit - reserved, PackCapacity.room(stack, slots));
            if (amount == 0) continue;
            PackCapacity.reserve(stack, slots, amount);
            reserved += amount;
            if (reserved == limit) break;
        }
        return reserved;
    }
}
