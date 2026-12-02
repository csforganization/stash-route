package dev.stashroute.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.panel.TransferOrder;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CraftedSurplusTest {
    @BeforeAll static void bootstrap() { VanillaTestBootstrap.initialize(); }

    @Test void debitsEachConsumedCellAndCreditsConfirmedRepetitionsOnly() {
        var surplus = new CraftedSurplus();
        var raw = stack("raw", 8);
        var intermediate = stack("intermediate", 4);
        var output = stack("output", 3);
        surplus.crafted(step(intermediate, 10, raw), 2); // 8 produced, not the planned 40
        surplus.crafted(step(output, 10, intermediate, intermediate, raw), 3); // 6 crafted consumed
        surplus.remove(ItemIdentity.of(output), 7); // confirmed boxed output
        assertEquals(Map.of(ItemIdentity.of(intermediate), 2L, ItemIdentity.of(output), 2L),
                surplus.carried(Map.of(ItemIdentity.of(raw), 5L, ItemIdentity.of(intermediate), 15L,
                        ItemIdentity.of(output), 19L)));
    }

    @Test void pinsOrdersToWorkSlotsAndSharesOneIdentityBudgetAcrossThem() {
        var surplus = new CraftedSurplus();
        var output = stack("output", 4);
        var ingredient = stack("unused raw", 1);
        var similar = stack("different components", 8);
        surplus.crafted(step(output, 2, ingredient), 2);
        surplus.remove(ItemIdentity.of(output), 3);
        // Slot 0 is personal, slot 11 has raw, slot 13 has a different component identity.
        var live = Map.of(0, output.copyWithCount(63), 9, output.copyWithCount(3), 10, output.copyWithCount(6),
                11, ingredient.copyWithCount(30), 13, similar);
        var orders = surplus.deposits(List.of(9, 10, 11, 12, 13), slot -> live.getOrDefault(slot, ItemStack.EMPTY));
        assertEquals(List.of(9, 10), orders.stream().map(TransferOrder::inventorySlot).toList());
        assertEquals(List.of(3L, 2L), orders.stream().map(TransferOrder::amount).toList());
        assertTrue(orders.stream().allMatch(order -> order.direction() == TransferOrder.Direction.DEPOSIT
                && ItemIdentity.of(output).matches(order.item())));
        assertEquals(5L, surplus.carried(Map.of(ItemIdentity.of(output), 9L)).get(ItemIdentity.of(output)));
    }

    @Test void consumingMoreThanCraftedNeverCreatesProvenanceForUnusedWarehouseStock() {
        var surplus = new CraftedSurplus();
        var intermediate = stack("intermediate", 4);
        var next = stack("next", 1);
        surplus.crafted(step(intermediate, 1, stack("raw", 1)), 1);
        surplus.crafted(step(next, 6, intermediate), 6);
        surplus.remove(ItemIdentity.of(next), 6);
        assertTrue(surplus.isEmpty());
        assertTrue(surplus.deposits(List.of(9), slot -> intermediate.copyWithCount(4)).isEmpty());
    }

    @Test void laterProductionCanReestablishProvenanceAndReceiptDebitsOnlyCreditedAmount() {
        var surplus = new CraftedSurplus();
        var output = stack("output", 4);
        var key = ItemIdentity.of(output);
        var recipe = step(output, 10, stack("raw", 1));
        surplus.crafted(recipe, 0);
        assertTrue(surplus.isEmpty());
        surplus.crafted(recipe, 1);
        surplus.remove(key, 10); // packing can use a combined crafted/uncrafted stack
        surplus.crafted(recipe, 2);
        surplus.remove(key, 3); // partial deposit receipt
        assertEquals(Map.of(key, 5L), surplus.carried(Map.of(key, 64L)));
        surplus.clear();
        assertTrue(surplus.isEmpty());
    }

    private static CraftPlan.Step step(ItemStack result, long planned, ItemStack... ingredients) {
        var inputs = new ArrayList<PortableCrafting.Input>();
        for (int cell = 0; cell < ingredients.length; cell++) inputs.add(new PortableCrafting.Input(cell, ingredients[cell]));
        return new CraftPlan.Step(result, planned, inputs, CraftPlan.State.READY, List.of());
    }

    private static ItemStack stack(String name, int count) {
        var stack = new ItemStack(Items.STONE, count);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }
}
