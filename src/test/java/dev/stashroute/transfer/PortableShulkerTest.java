package dev.stashroute.transfer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PortableShulkerTest {
    @BeforeAll
    static void bootstrap() {
        VanillaTestBootstrap.initialize();
    }

    @Test
    void theBoxComponentMustMatchExactPositionsAndStackCounts() {
        var stone = new ItemStack(Items.STONE, 12);
        var diamond = new ItemStack(Items.DIAMOND, 4);
        // Use a fixture stack as the component carrier; this helper compares storage, not its shell.
        var carrier = new ItemStack(Items.STONE);
        carrier.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(stone, ItemStack.EMPTY, diamond)));
        ItemStack[] seen = new ItemStack[27];
        Arrays.fill(seen, ItemStack.EMPTY);
        seen[0] = stone.copy();
        seen[2] = diamond.copy();
        assertTrue(PortableShulker.contentsMatch(carrier, seen));
        seen[2] = diamond.copyWithCount(3);
        assertFalse(PortableShulker.contentsMatch(carrier, seen));
        seen[1] = diamond.copy();
        seen[2] = ItemStack.EMPTY;
        assertFalse(PortableShulker.contentsMatch(carrier, seen));
    }

    @Test
    void thePortableInventoryCannotContainNonEmptySlotsPastItsEnd() {
        var carrier = new ItemStack(Items.STONE);
        ItemStack[] surplus = new ItemStack[28];
        Arrays.fill(surplus, ItemStack.EMPTY);
        surplus[27] = new ItemStack(Items.DIAMOND);
        carrier.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(Arrays.asList(surplus)));
        assertFalse(PortableShulker.contentsMatch(carrier, null));
    }
}
