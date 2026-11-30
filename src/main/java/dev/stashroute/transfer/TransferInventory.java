package dev.stashroute.transfer;

import dev.stashroute.storage.StackEquivalence;
import dev.stashroute.panel.TransferOrder;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import java.util.List;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Local planning over a server-backed menu snapshot. This class does not mutate a slot. */
final class TransferInventory {
    record Move(int source, int target, PickupPlanner.Plan plan) {}

    private TransferInventory() {}

    static boolean sameItem(ItemStack a, ItemStack b) {
        return !a.isEmpty() && !b.isEmpty() && StackEquivalence.sameItem(a, b);
    }

    static ItemStack stack(ItemStack item, int count) {
        return count == 0 ? ItemStack.EMPTY : item.copyWithCount(count);
    }

    /** 0 is preferred, 1 means unknown (deposit only), 2 is a cached-full fallback, -1 is ineligible. */
    static int cacheRank(TransferOrder.Direction direction, StoredContainer entry, ItemStack item) {
        return cacheRank(direction, entry, item, Rule.CategoryMembership.NONE);
    }

    static int cacheRank(TransferOrder.Direction direction, StoredContainer entry, ItemStack item,
                         Rule.CategoryMembership categories) {
        if (direction == TransferOrder.Direction.DEPOSIT && !entry.rule().accepts(item, categories)) return -1;
        List<ItemStack> slots = entry.slots();
        if (slots == null) return direction == TransferOrder.Direction.DEPOSIT ? 1 : -1;
        if (direction == TransferOrder.Direction.DEPOSIT) {
            for (ItemStack slot : slots) {
                if (slot.isEmpty() || sameItem(item, slot) && slot.getCount() < item.getMaxStackSize()) return 0;
            }
            return 2;
        }
        for (ItemStack slot : slots) {
            if (sameItem(item, slot)) return 0;
        }
        return -1;
    }

    static boolean playerHasSpace(LocalPlayer player, ItemStack item) {
        return playerHasSpace(player, item, -1);
    }

    static boolean playerHasSpace(LocalPlayer player, ItemStack item, int onlySlot) {
        if (onlySlot >= 0) {
            var stack = player.getInventory().getItem(onlySlot);
            return stack.isEmpty() || sameItem(item, stack) && stack.getCount() < item.getMaxStackSize();
        }
        for (int index = 0; index < TransferMenu.PLAYER_SLOTS; index++) {
            ItemStack slot = player.getInventory().getItem(index);
            if (slot.isEmpty() || sameItem(item, slot) && slot.getCount() < item.getMaxStackSize()) return true;
        }
        return false;
    }

    static Move deposit(TransferMenu binding, LocalPlayer player, int inventorySlot, ItemStack item, long amount) {
        int source = binding.playerSlots[inventorySlot];
        if (!sameItem(binding.items[source], item)) return null;
        Move best = null;
        for (int dest = 0; dest < binding.storageSlots; dest++) {
            best = better(best, plan(binding, player, source, dest, item, amount));
        }
        return best;
    }

    static Move withdraw(TransferMenu binding, LocalPlayer player, ItemStack item, long amount) {
        return withdraw(binding, player, item, amount, -1);
    }

    static Move withdraw(TransferMenu binding, LocalPlayer player, ItemStack item, long amount, int onlySlot) {
        Move best = null;
        Move selectedFallback = null;
        int selected = player.getInventory().getSelectedSlot();
        for (int source = 0; source < binding.storageSlots; source++) {
            if (!sameItem(binding.items[source], item)) continue;
            if (onlySlot >= 0) {
                best = better(best, plan(binding, player, source, binding.playerSlots[onlySlot], item, amount));
                continue;
            }
            // Prefer leaving the player’s active hand unchanged when there is another compatible slot.
            for (int i = 0; i < binding.playerSlots.length; i++) {
                int playerSlot = (i + 9) % TransferMenu.PLAYER_SLOTS;
                Move candidate = plan(binding, player, source, binding.playerSlots[playerSlot], item, amount);
                if (playerSlot == selected) selectedFallback = better(selectedFallback, candidate);
                else best = better(best, candidate);
            }
        }
        return best == null ? selectedFallback : best;
    }

    static boolean hasStock(TransferMenu binding, ItemStack item) {
        for (int i = 0; i < binding.storageSlots; i++) {
            if (sameItem(binding.items[i], item)) return true;
        }
        return false;
    }

    static int limit(Slot slot, ItemStack item) {
        return slot.mayPlace(item) ? Math.min(item.getMaxStackSize(), slot.getMaxStackSize(item)) : 0;
    }

    private static Move plan(TransferMenu binding, LocalPlayer player, int source, int target, ItemStack item, long amount) {
        ItemStack sourceItem = binding.items[source];
        ItemStack targetItem = binding.items[target];
        if (!targetItem.isEmpty() && !sameItem(item, targetItem)) return null;
        Slot sourceSlot = binding.menu.getSlot(source);
        if (!sourceSlot.mayPickup(player)) return null;
        int sourceLimit = limit(sourceSlot, item);
        int targetLimit = limit(binding.menu.getSlot(target), item);
        return PickupPlanner.plan(sourceItem.getCount(), sourceLimit, targetItem.getCount(), targetLimit, amount)
                .map(p -> new Move(source, target, p)).orElse(null);
    }

    private static Move better(Move old, Move candidate) {
        if (candidate == null) return old;
        if (old == null || candidate.plan().amount() > old.plan().amount()
                || candidate.plan().amount() == old.plan().amount()
                        && candidate.plan().steps().size() < old.plan().steps().size()) return candidate;
        return old;
    }
}
