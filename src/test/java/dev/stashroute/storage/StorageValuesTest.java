package dev.stashroute.storage;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class StorageValuesTest {
    private static final Identifier CHEST = Identifier.withDefaultNamespace("chest");

    @BeforeAll
    static void bootstrap() {
        VanillaTestBootstrap.initialize();
    }

    @Test
    void canonicalizesAndCopiesDoubleChestPositions() {
        var left = new BlockPos.MutableBlockPos(-16, 64, 0);
        var right = new BlockPos(-17, 64, 0);
        var key = new ContainerKey(left, right, CHEST);
        assertEquals(new ContainerKey(right, left, CHEST), key);
        left.set(500, 64, 500);
        assertEquals(new BlockPos(-17, 64, 0), key.first());
        assertEquals(new BlockPos(-16, 64, 0), key.second());
    }

    @Test
    void normalizesRegionAndIncludesEitherHalfOnTheInclusiveBoundary() {
        var region = new Region("a", "Test", 8, 2, -4, -2);
        var boundary = new BlockPos(-4, 500, -2);
        assertEquals(-4, region.minX());
        assertEquals(8, region.maxX());
        assertTrue(region.contains(boundary));
        assertTrue(region.contains(new ContainerKey(boundary.west(), boundary, CHEST)));
        assertFalse(region.contains(boundary.west()));
    }

    @Test
    void rulesMatchIdsOrActualStackSizeAndRejectEmptyStacks() {
        var diamond = new ItemStack(Items.DIAMOND);
        var pearl = new ItemStack(Items.ENDER_PEARL);
        var ids = Set.of(Identifier.withDefaultNamespace("diamond"));
        assertTrue(new Rule(Rule.Mode.WHITELIST, ids, 0).accepts(diamond));
        assertFalse(new Rule(Rule.Mode.WHITELIST, ids, 0).accepts(pearl));
        assertFalse(new Rule(Rule.Mode.BLACKLIST, ids, 0).accepts(diamond));
        assertTrue(new Rule(Rule.Mode.BLACKLIST, ids, 0).accepts(pearl));
        assertFalse(new Rule(Rule.Mode.BLACKLIST, Set.of(), 0).accepts(ItemStack.EMPTY));
        assertTrue(new Rule(Rule.Mode.STACK_SIZE, Set.of(), 16).accepts(pearl));
        assertFalse(new Rule(Rule.Mode.STACK_SIZE, Set.of(), 16).accepts(diamond));
    }
}
