package dev.stashroute.transfer;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.panel.TransferOrder;
import dev.stashroute.storage.StackEquivalence;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import java.util.HashSet;

/** Pinned player-inventory slots. Personal items, both hands and IPN locks are never staging. */
final class PreparationInventory {
    record Load(List<TransferOrder> orders, List<Integer> slots, Map<Integer, ItemStack> after) {}
    private final LocalPlayer player;
    private final List<Integer> reserved;
    private final int hand;
    private final ItemStack[] expected;
    private final Set<Integer> toolSlots = new HashSet<>();

    PreparationInventory(LocalPlayer player, Set<Integer> locked) {
        this.player = player;
        hand = player.getInventory().getSelectedSlot();
        expected = new ItemStack[TransferMenu.PLAYER_SLOTS];
        var slots = new ArrayList<Integer>();
        for (int i = 0; i < expected.length; i++) {
            int slot = (i + 9) % expected.length;
            expected[slot] = live(slot).copy();
            if (slot != hand && expected[slot].isEmpty() && !locked.contains(slot)) slots.add(slot);
        }
        reserved = List.copyOf(slots);
    }

    int stationSlot(CraftStation station) {
        boolean physical = !QuickOpen.available();
        var locks = physical ? InventoryProfilesSlots.locked() : Set.<Integer>of();
        for (int i = 0; i < expected.length; i++) {
            if (i != hand && expected[i].is(station.item()) && (!reserved.contains(i) || toolSlots.contains(i))
                    && !locks.contains(i) && (!physical || PlacedBlockUse.placeable(expected[i]))) return i;
        }
        return -1;
    }

    boolean hasPickaxe() {
        return PlacementInventory.pickaxe(player, InventoryProfilesSlots.locked(), reserved) >= 0;
    }
    void holdTool(int slot) { toolSlots.add(slot); }

    List<Integer> work(int box) { return work(box, List.of()); }

    List<Integer> work(int box, java.util.Collection<Integer> reservedTools) {
        return reserved.stream().filter(i -> i != box && !toolSlots.contains(i) && !reservedTools.contains(i)).toList();
    }

    int newBoxSlot() { return work(-1).stream().filter(i -> expected[i].isEmpty()).findFirst().orElse(-1); }
    List<ItemStack> snapshot() { return java.util.Arrays.asList(expected); }
    ItemStack at(int slot) { return expected[slot].copy(); }
    private ItemStack live(int slot) { return player.getInventory().getItem(slot); }

    boolean acceptTool(int slot) {
        if (slot < 0) return true;
        if (!PlacementInventory.toolReturned(expected[slot], live(slot))) return false;
        expected[slot] = live(slot).copy();
        return true;
    }

    boolean usable(boolean placing) {
        var locked = InventoryProfilesSlots.locked();
        return player.getInventory().getSelectedSlot() == hand && (placing || player.getMainHandItem().isEmpty())
                && player.getOffhandItem().isEmpty()
                && reserved.stream().noneMatch(locked::contains);
    }

    boolean matches() { return matches(Map.of()); }
    boolean matches(Map<Integer, ItemStack> changes) {
        for (int i = 0; i < expected.length; i++) {
            if (!StackEquivalence.matches(live(i), changes.getOrDefault(i, expected[i]))) return false;
        }
        changes.forEach((slot, stack) -> expected[slot] = stack.copy());
        return true;
    }

    Map<ItemIdentity, Long> counts(int box) { return counts(work(box), Map.of(), false); }

    /** After a confirmed craft, verify the entire allowed work footprint and adopt the real slot layout. */
    boolean adoptCraft(int box, CraftPlan.Step step, int runs) {
        var slots = work(box);
        var required = new HashMap<>(counts(box));
        for (var input : step.inputs()) {
            if (required.merge(ItemIdentity.of(input.item()), -(long) runs, Long::sum) < 0) return false;
        }
        if (step.station() == CraftStation.TABLE) for (var input : step.inputs()) {
            var remainder = input.remainder();
            if (!remainder.isEmpty()) required.merge(ItemIdentity.of(remainder), (long) runs * remainder.getCount(), Long::sum);
        }
        required.merge(ItemIdentity.of(step.output()), (long) runs * step.output().getCount(), Long::sum);
        required.values().removeIf(n -> n == 0);
        if (!required.equals(counts(slots, Map.of(), true))) return false;
        var changed = new HashMap<Integer, ItemStack>();
        for (int slot : slots) changed.put(slot, live(slot));
        return matches(changed);
    }

    Map<ItemIdentity, Long> liveContents() { return counts(reserved, Map.of(), true); }

    /** Simulate exact loads into compatible stacks, preferring a full merge to using another slot. */
    Load load(Map<ItemIdentity, Long> wanted, int box, boolean partial) {
        return load(wanted, work(box), partial);
    }

    Load load(Map<ItemIdentity, Long> wanted, List<Integer> work, boolean partial) {
        var after = new LinkedHashMap<Integer, ItemStack>();
        var orders = new ArrayList<TransferOrder>();
        var slots = new ArrayList<Integer>();
        for (var entry : wanted.entrySet()) {
            ItemStack item = entry.getKey().stack();
            long left = entry.getValue();
            for (int pass = 0; pass < 2 && left > 0; pass++) {
                for (int slot : work) {
                    if (left <= 0) break;
                    var old = after.getOrDefault(slot, expected[slot]);
                    if (pass == 0 ? !entry.getKey().matches(old) : !old.isEmpty()) continue;
                    int amount = (int) Math.min(left, item.getMaxStackSize() - old.getCount());
                    if (amount <= 0) continue;
                    orders.add(new TransferOrder(TransferOrder.Direction.WITHDRAW, -1, item, amount));
                    slots.add(slot);
                    after.put(slot, item.copyWithCount(old.getCount() + amount));
                    left -= amount;
                }
            }
            if (left > 0 && !partial) return null;
        }
        return new Load(List.copyOf(orders), List.copyOf(slots), Map.copyOf(after));
    }

    boolean fit(CraftPlan.Plan plan, Load load, List<Integer> slots, boolean fast) {
        var simulated = new ArrayList<ItemStack>();
        for (int slot : slots) simulated.add(load.after().getOrDefault(slot, expected[slot]).copy());
        if (fitsIndividually(plan, simulated)) return true;
        if (!fast) return false;
        var menu = new ItemStack[46];
        java.util.Arrays.fill(menu, ItemStack.EMPTY);
        for (int slot = 0; slot < expected.length; slot++) {
            menu[craftingMenuSlot(slot)] = load.after().getOrDefault(slot, expected[slot]);
        }
        return fitsBatches(plan, menu, slots.stream().mapToInt(PreparationInventory::craftingMenuSlot).toArray());
    }

    private static int craftingMenuSlot(int slot) { return slot < 9 ? slot + 37 : slot + 1; }

    /** Forecast tight layouts with the same vanilla seed and merge planner used by the live bench. */
    static boolean fitsBatches(CraftPlan.Plan plan, ItemStack[] emptyMenu, int[] work) {
        var menu = emptyMenu.clone();
        long actions = 0;
        for (var step : plan.steps()) {
            if (step.state() != CraftPlan.State.READY) continue;
            if (step.runs() <= 0 || step.runs() > 192 - actions) return false;
            actions += step.runs();
            var inputs = step.inputs();
            var output = step.output();
            for (int left = (int) step.runs(); left > 0;) {
                var batch = step.station() == CraftStation.STONECUTTER
                        ? CraftBatch.stone(menu, 10, work, inputs.getFirst(), output, left, 1,
                                Math.min(64, inputs.getFirst().item().getMaxStackSize()),
                                slot -> Math.min(64, menu[slot].getMaxStackSize()), slot -> Math.min(64, output.getMaxStackSize()))
                        : CraftBatch.plan(menu, 10, work, inputs, output, left, input -> Math.min(64, input.item().getMaxStackSize()),
                                slot -> Math.min(64, menu[slot].getMaxStackSize()), slot -> Math.min(64, output.getMaxStackSize()));
                if (batch == null) return false;
                batch.forecastInventory(menu, 10, output);
                left -= batch.repetitions();
            }
        }
        return actions > 0;
    }

    private static boolean fitsIndividually(CraftPlan.Plan plan, List<ItemStack> simulated) {
        long actions = 0;
        for (var step : plan.steps()) {
            if (step.state() != CraftPlan.State.READY) continue;
            if (step.runs() <= 0 || step.runs() > 192 - actions) return false;
            actions += step.runs();
            for (int i = 0; i < step.runs(); i++) {
                for (var input : step.inputs()) {
                    boolean consumed = false;
                    for (var stack : simulated) if (StackEquivalence.sameItem(input.item(), stack)) {
                        stack.shrink(1);
                        consumed = true;
                        break;
                    }
                    if (!consumed) return false;
                }
                if (!fitOutput(simulated, step.output())) return false;
                if (step.station() == CraftStation.TABLE) for (var input : step.inputs()) {
                    var remainder = input.remainder();
                    if (!remainder.isEmpty() && !fitOutput(simulated, remainder)) return false;
                }
            }
        }
        return actions > 0;
    }

    private static boolean fitOutput(List<ItemStack> simulated, ItemStack out) {
        int best = -1;
        for (int slot = 0; slot < simulated.size(); slot++) {
            var live = simulated.get(slot);
            if (live.isEmpty() && best < 0) best = slot;
            else if (StackEquivalence.sameItem(live, out) && live.getCount() + out.getCount() <= out.getMaxStackSize()) {
                best = slot;
                break;
            }
        }
        if (best < 0) return false;
        simulated.set(best, out.copyWithCount(simulated.get(best).getCount() + out.getCount()));
        return true;
    }

    private Map<ItemIdentity, Long> counts(List<Integer> slots, Map<Integer, ItemStack> changes, boolean live) {
        var counts = new LinkedHashMap<ItemIdentity, Long>();
        for (int slot : slots) {
            var stack = live ? live(slot) : changes.getOrDefault(slot, expected[slot]);
            if (!stack.isEmpty()) counts.merge(ItemIdentity.of(stack), (long) stack.getCount(), Long::sum);
        }
        return counts;
    }
}
