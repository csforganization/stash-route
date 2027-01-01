package dev.stashroute.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.Tool;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class PlacementInventoryTest {
    @BeforeAll static void bootstrap() { VanillaTestBootstrap.initialize(); }

    private static ItemStack box(String color) {
        return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(color + "_shulker_box")));
    }

    private static ItemStack[] storage() {
        var slots = new ItemStack[27];
        Arrays.fill(slots, ItemStack.EMPTY);
        return slots;
    }

    @Test void physicalPlacementIsConfinedToRoundTrippableStacks() {
        var table = new ItemStack(Items.CRAFTING_TABLE, 3);
        assertTrue(PlacedBlockUse.placeable(table));
        table.set(DataComponents.CUSTOM_NAME, Component.literal("keepsake"));
        assertFalse(PlacedBlockUse.placeable(table));
        assertFalse(PlacedBlockUse.placeable(new ItemStack(Items.CHEST)));
        assertFalse(PlacedBlockUse.placeable(new ItemStack(Items.SHULKER_BOX, 2)));
        var box = box("red");
        box.set(DataComponents.CUSTOM_NAME, Component.literal("parts"));
        assertTrue(PlacedBlockUse.placeable(box));
        box.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        assertFalse(PlacedBlockUse.placeable(box));
    }

    @Test void recoveringABoxRequiresItsExactShellAndAllIndexedContents() {
        var box = box("blue");
        box.set(DataComponents.CUSTOM_NAME, Component.literal("glass"));
        var contents = storage();
        contents[26] = new ItemStack(Items.DIAMOND, 3);
        var drop = box.copy();
        drop.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(Arrays.asList(contents)));
        assertTrue(PlacementInventory.matchesDrop(box, contents, drop));
        assertFalse(PlacementInventory.matchesDrop(box("blue"), contents, drop));
        assertFalse(PlacementInventory.matchesDrop(new ItemStack(Items.SHULKER_BOX), contents, drop));
        contents[0] = contents[26];
        contents[26] = ItemStack.EMPTY;
        assertFalse(PlacementInventory.matchesDrop(box, contents, drop));
    }

    @Test void aMergedWorkstationMayOnlyIncreaseOneMatchingStackByOne() {
        var table = new ItemStack(Items.CRAFTING_TABLE, 3);
        ItemStack[] before = {table, ItemStack.EMPTY, new ItemStack(Items.EMERALD)};
        var after = before.clone();
        assertEquals(-1, PlacementInventory.dropSlot(before, after, -1, table, null));
        after[0] = table.copyWithCount(4);
        assertEquals(0, PlacementInventory.dropSlot(before, after, -1, table, null));
        after[1] = table.copyWithCount(1);
        assertEquals(-2, PlacementInventory.dropSlot(before, after, -1, table, null));
        after[0] = table;
        assertEquals(1, PlacementInventory.dropSlot(before, after, -1, table, null));
        after[2] = ItemStack.EMPTY;
        assertEquals(-2, PlacementInventory.dropSlot(before, after, -1, table, null));
    }

    @Test void rejectLastDurabilityAndNonstandardWear() {
        var pick = new ItemStack(Items.IRON_PICKAXE);
        pick.set(DataComponents.TOOL, new Tool(List.of(), 1, 1, true));
        pick.setDamageValue(pick.getMaxDamage() - 2);
        assertTrue(PlacementInventory.safeTool(pick));
        pick.setDamageValue(pick.getMaxDamage() - 1);
        assertFalse(PlacementInventory.safeTool(pick));
        pick.setDamageValue(0);
        pick.set(DataComponents.TOOL, new Tool(List.of(), 1, 2, true));
        assertFalse(PlacementInventory.safeTool(pick));
    }

    @Test void checkTheFirstPickupSlotForLocksBeforePlacing() {
        // Slot zero might be locked. A merge wins over a hole. A pick in hand frees its slot.
        var slots = new ItemStack[] {ItemStack.EMPTY, ItemStack.EMPTY, new ItemStack(Items.SHULKER_BOX)};
        assertEquals(0, PlacementInventory.predictedPickup(slots, 2, 1, -1));
        slots[2] = new ItemStack(Items.CRAFTING_TABLE, 64);
        assertEquals(2, PlacementInventory.predictedPickup(slots, 2, 1, -1));
        slots[0] = new ItemStack(Items.CRAFTING_TABLE, 63);
        assertEquals(0, PlacementInventory.predictedPickup(slots, 2, 1, -1));
        slots[0] = ItemStack.EMPTY;
        slots[1] = new ItemStack(Items.IRON_PICKAXE);
        slots[2] = new ItemStack(Items.STONECUTTER);
        assertEquals(1, PlacementInventory.predictedPickup(slots, 2, 0, 1));
    }

    @Test void onlyTheSelectedPickCanWearDuringRecovery() {
        var pick = new ItemStack(Items.IRON_PICKAXE);
        var cutter = new ItemStack(Items.STONECUTTER);
        var before = new ItemStack[] {pick, ItemStack.EMPTY, pick.copy()};
        var after = new ItemStack[] {pick.copy(), cutter, pick.copy()};
        assertEquals(1, PlacementInventory.dropSlot(before, after, 0, cutter, null));
        after[0].setDamageValue(1);
        assertEquals(1, PlacementInventory.dropSlot(before, after, 0, cutter, null));
        after[0].setDamageValue(2);
        assertEquals(-2, PlacementInventory.dropSlot(before, after, 0, cutter, null));
        after[0].setDamageValue(0);
        after[2].setDamageValue(1);
        assertEquals(-2, PlacementInventory.dropSlot(before, after, 0, cutter, null));
        after[2].setDamageValue(0);
        after[0].set(DataComponents.CUSTOM_NAME, Component.literal("not the selected pick"));
        assertEquals(-2, PlacementInventory.dropSlot(before, after, 0, cutter, null));
    }
}
