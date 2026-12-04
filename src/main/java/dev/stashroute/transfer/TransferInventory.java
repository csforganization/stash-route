package dev.stashroute.transfer;

import dev.stashroute.storage.StackEquivalence;
import dev.stashroute.panel.TransferOrder;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Inventory;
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
        if (!entry.scanned()) return direction == TransferOrder.Direction.DEPOSIT ? 1 : -1;
        return direction == TransferOrder.Direction.DEPOSIT ? (entry.hasRoom(item) ? 0 : 2) : (entry.hasStock(item) ? 0 : -1);
    }

    static boolean playerHasSpace(LocalPlayer player, ItemStack item) {
        return playerHasSpace(player, item, -1);
    }

    static boolean playerHasSpace(LocalPlayer player, ItemStack item, int onlySlot) {
        return playerHasSpace(player, item, onlySlot, InventoryProfilesSlots.Policy.VANILLA);
    }

    static boolean playerHasSpace(LocalPlayer player, ItemStack item, int onlySlot, InventoryProfilesSlots.Policy policy) {
        return playerHasSpace(player.getInventory(), item, onlySlot, policy);
    }

    static boolean playerHasSpace(Inventory inventory, ItemStack item, int onlySlot, InventoryProfilesSlots.Policy policy) {
        for (int index = 0; index < TransferMenu.PLAYER_SLOTS; index++) {
            if (!withdrawalSlot(index, onlySlot, policy)) continue;
            ItemStack slot = inventory.getItem(index);
            if (slot.isEmpty() || sameItem(item, slot) && slot.getCount() < item.getMaxStackSize()) return true;
        }
        return false;
    }

    static Move deposit(TransferMenu binding, LocalPlayer player, int inventorySlot, ItemStack item, long amount) {
        return deposit(binding, player, inventorySlot, item, amount, InventoryProfilesSlots.Policy.VANILLA);
    }

    /** A deposit never substitutes any other player slot for the explicitly selected source. */
    static Move deposit(TransferMenu binding, LocalPlayer player, int inventorySlot, ItemStack item, long amount,
                        InventoryProfilesSlots.Policy policy) {
        return deposit(binding, binding.items, player, inventorySlot, item, amount, policy);
    }

    static Move deposit(TransferMenu binding, ItemStack[] items, LocalPlayer player, int inventorySlot, ItemStack item,
                        long amount, InventoryProfilesSlots.Policy policy) {
        if (policy.isLocked(inventorySlot)) return null;
        int source = binding.playerSlots[inventorySlot];
        if (!sameItem(items[source], item)) return null;
        Move best = null;
        for (int dest = 0; dest < binding.storageSlots; dest++) {
            best = better(best, plan(binding, items, player, source, dest, item, amount, policy.compact()));
        }
        return best;
    }

    static Move withdraw(TransferMenu binding, LocalPlayer player, ItemStack item, long amount) {
        return withdraw(binding, player, item, amount, -1);
    }

    static Move withdraw(TransferMenu binding, LocalPlayer player, ItemStack item, long amount, int onlySlot) {
        return withdraw(binding, player, item, amount, onlySlot, InventoryProfilesSlots.Policy.VANILLA);
    }

    static Move withdraw(TransferMenu binding, LocalPlayer player, ItemStack item, long amount, int onlySlot,
                         InventoryProfilesSlots.Policy policy) {
        return withdraw(binding, binding.items, player, item, amount, onlySlot, policy);
    }

    static Move withdraw(TransferMenu binding, ItemStack[] items, LocalPlayer player, ItemStack item, long amount,
                         int onlySlot, InventoryProfilesSlots.Policy policy) {
        int selected = onlySlot < 0 ? player.getInventory().getSelectedSlot() : -1;
        return withdraw(binding, items, player, item, amount, onlySlot, policy, selected, false);
    }

    /** Prefer the captured hand only while it still contains this exact item, then use ordinary overflow slots. */
    static Move withdrawToHand(TransferMenu binding, LocalPlayer player, ItemStack item, long amount,
                               int hand, InventoryProfilesSlots.Policy policy) {
        if (!sameItem(binding.items[binding.playerSlots[hand]], item)) return null;
        return withdraw(binding, binding.items, player, item, amount, -1, policy, hand, true);
    }

    private static Move withdraw(TransferMenu binding, ItemStack[] items, LocalPlayer player, ItemStack item, long amount,
                                 int onlySlot, InventoryProfilesSlots.Policy policy, int selected, boolean preferHand) {
        Move best = null;
        Move handMove = null;
        if (onlySlot >= 0 && !withdrawalSlot(onlySlot, onlySlot, policy)) return null;
        for (int source = 0; source < binding.storageSlots; source++) {
            if (!sameItem(items[source], item)) continue;
            if (onlySlot >= 0) {
                best = better(best, plan(binding, items, player, source, binding.playerSlots[onlySlot], item, amount, policy.compact()));
                continue;
            }
            // Prefer leaving the player’s active hand unchanged when there is another compatible slot.
            for (int i = 0; i < binding.playerSlots.length; i++) {
                int playerSlot = (i + 9) % TransferMenu.PLAYER_SLOTS;
                if (!withdrawalSlot(playerSlot, onlySlot, policy)) continue;
                if (preferHand && (!binding.menu.getSlot(source).isActive()
                        || !binding.menu.getSlot(binding.playerSlots[playerSlot]).isActive())) continue;
                Move candidate = plan(binding, items, player, source, binding.playerSlots[playerSlot], item, amount, policy.compact());
                if (playerSlot == selected) handMove = better(handMove, candidate);
                else best = better(best, candidate);
            }
        }
        if (preferHand && handMove != null) return handMove;
        return best == null ? handMove : best;
    }

    private static boolean withdrawalSlot(int index, int onlySlot, InventoryProfilesSlots.Policy policy) {
        return index >= 0 && index < TransferMenu.PLAYER_SLOTS && (onlySlot < 0 || onlySlot == index) && !policy.isLocked(index);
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

    private static Move plan(TransferMenu binding, ItemStack[] items, LocalPlayer player, int source, int target,
                             ItemStack item, long amount, boolean compact) {
        ItemStack sourceItem = items[source];
        ItemStack targetItem = items[target];
        if (!targetItem.isEmpty() && !sameItem(item, targetItem)) return null;
        Slot sourceSlot = binding.menu.getSlot(source);
        if (!sourceSlot.mayPickup(player)) return null;
        int sourceLimit = limit(sourceSlot, item);
        int targetLimit = limit(binding.menu.getSlot(target), item);
        return PickupPlanner.plan(sourceItem.getCount(), sourceLimit, targetItem.getCount(), targetLimit, amount)
                .map(p -> new Move(source, target, compact && !item.has(DataComponents.BUNDLE_CONTENTS)
                        ? PickupPlanner.compact(p, sourceLimit, targetLimit) : p)).orElse(null);
    }

    private static Move better(Move old, Move candidate) {
        if (candidate == null) return old;
        if (old == null || candidate.plan().amount() > old.plan().amount()
                || candidate.plan().amount() == old.plan().amount()
                        && candidate.plan().steps().size() < old.plan().steps().size()) return candidate;
        return old;
    }
}
