package dev.stashroute.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.stashroute.panel.TransferOrder.Direction;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.List;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TransferInventoryTest {
    private static final Rule STONE_ONLY = new Rule(Rule.Mode.WHITELIST,
            Set.of(Identifier.withDefaultNamespace("stone")), 0);
    private static final Rule EXCLUDE_STONE = new Rule(Rule.Mode.BLACKLIST,
            Set.of(Identifier.withDefaultNamespace("stone")), 0);

    @BeforeAll
    static void bootstrap() {
        VanillaTestBootstrap.initialize();
    }

    @Test
    void selectsWithdrawalsFromMatchingCachedStockRegardlessOfDepositRule() {
        var stone = new ItemStack(Items.STONE, 34);
        var renamed = stone.copy();
        renamed.set(DataComponents.CUSTOM_NAME, Component.literal("Do not combine"));
        var cached = new StoredContainer(EXCLUDE_STONE, List.of(stone), 1);
        assertEquals(0, TransferInventory.cacheRank(Direction.WITHDRAW, cached, stone.copyWithCount(1)));
        assertEquals(-1, TransferInventory.cacheRank(Direction.WITHDRAW, cached, renamed));
        assertEquals(-1, TransferInventory.cacheRank(Direction.DEPOSIT, cached, stone));
        assertFalse(TransferInventory.sameItem(renamed, stone));
        assertTrue(TransferInventory.sameItem(stone.copyWithCount(1), stone));
    }

    @Test
    void cachedCapacityOnlyRanksWhatStillRequiresARealOpen() {
        var stone = new ItemStack(Items.STONE, 64);
        var unknown = new StoredContainer(STONE_ONLY, null, 0);
        var full = new StoredContainer(STONE_ONLY, List.of(stone), 1);
        var room = new StoredContainer(STONE_ONLY, List.of(stone.copyWithCount(63)), 1);
        var empty = new StoredContainer(STONE_ONLY, List.of(ItemStack.EMPTY), 1);
        assertEquals(1, TransferInventory.cacheRank(Direction.DEPOSIT, unknown, stone));
        assertEquals(-1, TransferInventory.cacheRank(Direction.WITHDRAW, unknown, stone));
        assertEquals(2, TransferInventory.cacheRank(Direction.DEPOSIT, full, stone));
        assertEquals(0, TransferInventory.cacheRank(Direction.DEPOSIT, room, stone));
        assertEquals(0, TransferInventory.cacheRank(Direction.DEPOSIT, empty, stone));
        assertEquals(-1, TransferInventory.cacheRank(Direction.WITHDRAW, empty, stone));
    }

    @Test
    void multiCategoryRulesAdmitEitherCategoryForDepositsButNeverFilterWithdrawal() {
        Identifier building = Identifier.withDefaultNamespace("building_blocks");
        Identifier functional = Identifier.withDefaultNamespace("functional_blocks");
        Identifier combat = Identifier.withDefaultNamespace("combat");
        var catalog = java.util.Map.of(building, Set.of(Identifier.withDefaultNamespace("stone")),
                functional, Set.of(Identifier.withDefaultNamespace("ender_pearl")));
        Rule.CategoryMembership membership = (category, item) -> catalog.getOrDefault(category, Set.of()).contains(item);
        var pearl = new ItemStack(Items.ENDER_PEARL, 2);
        var stone = new ItemStack(Items.STONE);
        var wrong = new ItemStack(Items.DIAMOND);
        var cached = new StoredContainer(new Rule(Rule.Mode.CATEGORY, Set.of(building, functional), 0),
                List.of(pearl, wrong, ItemStack.EMPTY), 1);
        assertEquals(0, TransferInventory.cacheRank(Direction.DEPOSIT, cached, stone, membership));
        assertEquals(0, TransferInventory.cacheRank(Direction.DEPOSIT, cached, pearl, membership));
        assertEquals(-1, TransferInventory.cacheRank(Direction.DEPOSIT, cached, wrong, membership));
        assertEquals(0, TransferInventory.cacheRank(Direction.WITHDRAW, cached, wrong, membership));
        var missing = new StoredContainer(new Rule(Rule.Mode.CATEGORY, Set.of(combat), 0),
                List.of(ItemStack.EMPTY), 1);
        assertEquals(-1, TransferInventory.cacheRank(Direction.DEPOSIT, missing, pearl, membership));
        assertFalse(cached.rule().accepts(stone));
        assertFalse(cached.rule().accepts(ItemStack.EMPTY, membership));
    }

    @Test
    void actualSlotConstraintWinsOverItemStackLimit() {
        var stone = new ItemStack(Items.STONE);
        var inventory = new SimpleContainer(1);
        var limited = new Slot(inventory, 0, 0, 0) {
            @Override public int getMaxStackSize() { return 7; }
        };
        var rejected = new Slot(inventory, 0, 0, 0) {
            @Override public boolean mayPlace(ItemStack stack) { return false; }
        };
        assertEquals(7, TransferInventory.limit(limited, stone));
        assertEquals(1, TransferInventory.limit(limited, new ItemStack(Items.IRON_PICKAXE)));
        assertEquals(0, TransferInventory.limit(rejected, stone));
    }
}
