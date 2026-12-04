package dev.stashroute.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.stashroute.panel.TransferOrder;
import dev.stashroute.panel.TransferOrder.Direction;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.client.gui.screens.Screen;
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
    void locksArePhysicalInventorySlotsForPreflightAndFixedWithdrawal() throws ReflectiveOperationException {
        var inventory = new Inventory(null, new EntityEquipment());
        inventory.setItem(18, new ItemStack(Items.STONE, 63));
        var locks = new HashSet<Integer>();
        for (int i = 0; i < TransferMenu.PLAYER_SLOTS; i++) locks.add(i);
        var policy = new InventoryProfilesSlots.Policy(true, locks);
        locks.clear(); // A subsequent IPN lock change must not mutate this planning snapshot.
        var item = new ItemStack(Items.STONE);
        var storage = new SimpleContainer(27);
        storage.setItem(0, new ItemStack(Items.STONE, 64));
        var binding = chestSnapshot(inventory, storage);

        assertTrue(TransferInventory.playerHasSpace(inventory, item, 18, InventoryProfilesSlots.Policy.VANILLA));
        assertFalse(TransferInventory.playerHasSpace(inventory, item, 18, policy));
        assertFalse(TransferInventory.playerHasSpace(inventory, item, -1, policy));
        assertNull(TransferInventory.withdraw(binding, null, item, 1, 18, policy));
    }

    @Test
    void exactCompactionParticipatesInWithdrawalCandidateRanking() throws ReflectiveOperationException {
        var inventory = new Inventory(null, new EntityEquipment());
        var storage = new SimpleContainer(27);
        storage.setItem(0, new ItemStack(Items.STONE, 34));
        storage.setItem(1, new ItemStack(Items.STONE, 64));
        var binding = chestSnapshot(inventory, storage);
        var item = new ItemStack(Items.STONE);
        var baseline = TransferInventory.withdraw(binding, null, item, 30, 18);
        var ipn = TransferInventory.withdraw(binding, null, item, 30, 18, new InventoryProfilesSlots.Policy(true, Set.of()));

        assertEquals(0, baseline.source());
        assertEquals(32, baseline.plan().steps().size());
        assertEquals(1, ipn.source());
        assertEquals(binding.playerSlots[18], ipn.target());
        assertEquals(4, ipn.plan().steps().size());
        assertEquals(new PickupPlanner.Counts(34, 30, 0), ipn.plan().steps().getLast().after());
        assertEquals(30, ipn.plan().steps().stream().mapToInt(PickupPlanner.Step::credit).sum());
        assertTrue(inventory.getItem(18).isEmpty());
        assertEquals(64, storage.getItem(1).getCount());
    }

    @Test
    void depositCompactsOnlyTheSelectedSourceAndPreservesExactQuantity() throws ReflectiveOperationException {
        var inventory = new Inventory(null, new EntityEquipment());
        inventory.setItem(18, new ItemStack(Items.STONE, 64));
        inventory.setItem(19, new ItemStack(Items.STONE, 30));
        var storage = new SimpleContainer(27);
        var binding = chestSnapshot(inventory, storage);
        var item = new ItemStack(Items.STONE);
        var ipn = new InventoryProfilesSlots.Policy(true, Set.of(19));

        var normal = TransferInventory.deposit(binding, null, 18, item, 30);
        var optimized = TransferInventory.deposit(binding, null, 18, item, 30, ipn);
        assertEquals(binding.playerSlots[18], optimized.source());
        assertEquals(normal.target(), optimized.target());
        assertEquals(32, normal.plan().steps().size());
        assertEquals(4, optimized.plan().steps().size());
        assertEquals(new PickupPlanner.Counts(34, 30, 0), optimized.plan().steps().getLast().after());
        assertEquals(64, inventory.getItem(18).getCount());
        assertEquals(30, inventory.getItem(19).getCount());
        assertTrue(storage.isEmpty());
    }

    private static TransferMenu chestSnapshot(Inventory inventory, SimpleContainer storage) throws ReflectiveOperationException {
        var menu = ChestMenu.threeRows(1, inventory, storage);
        var mapping = new int[TransferMenu.PLAYER_SLOTS];
        var items = new ArrayList<ItemStack>();
        for (int i = 0; i < menu.slots.size(); i++) {
            var slot = menu.getSlot(i);
            items.add(slot.getItem());
            if (slot.container == inventory) mapping[slot.getContainerSlot()] = i;
        }
        // The fixture uses a genuine vanilla menu shape without starting a client or altering production visibility.
        var constructor = TransferMenu.class.getDeclaredConstructor(AbstractContainerMenu.class, Screen.class,
                int.class, int[].class, int.class, List.class, ItemStack.class);
        constructor.setAccessible(true);
        return constructor.newInstance(menu, null, storage.getContainerSize(), mapping, menu.getStateId(), items, ItemStack.EMPTY);
    }

    @Test
    void findChecksActualStorageContentsEvenWhenPlayerHoldsTheSample() throws ReflectiveOperationException {
        var sample = new ItemStack(Items.STONE);
        var inventory = new Inventory(null, new EntityEquipment());
        inventory.setItem(0, sample.copy());
        var storage = new SimpleContainer(27);
        var other = sample.copy();
        other.set(DataComponents.CUSTOM_NAME, Component.literal("Different"));
        storage.setItem(0, other);
        assertFalse(TransferInventory.hasStock(chestSnapshot(inventory, storage), sample));
        storage.setItem(26, sample.copyWithCount(2));
        assertTrue(TransferInventory.hasStock(chestSnapshot(inventory, storage), sample));
    }

    @Test
    void handWithdrawalFillsHeldStackBeforeOverflowAndCapsTotal() throws ReflectiveOperationException {
        var inventory = new Inventory(null, new EntityEquipment());
        var storage = new SimpleContainer(27);
        var item = new ItemStack(Items.STONE);
        inventory.setItem(3, item.copyWithCount(62));
        storage.setItem(0, item.copyWithCount(40));
        var binding = chestSnapshot(inventory, storage);
        var policy = InventoryProfilesSlots.Policy.VANILLA;
        var first = TransferInventory.withdrawToHand(binding, null, item, 7, 3, policy);
        assertEquals(binding.playerSlots[3], first.target());
        assertEquals(2, first.plan().amount());
        inventory.setItem(3, item.copyWithCount(64));
        storage.setItem(0, item.copyWithCount(38));
        binding = chestSnapshot(inventory, storage);
        var overflow = TransferInventory.withdrawToHand(binding, null, item, 5, 3, policy);
        assertEquals(binding.playerSlots[9], overflow.target());
        assertEquals(5, overflow.plan().amount());
    }

    @Test
    void handWithdrawalRespectsLocksAndComponentIdentity() throws ReflectiveOperationException {
        var inventory = new Inventory(null, new EntityEquipment());
        var storage = new SimpleContainer(27);
        var item = new ItemStack(Items.STONE);
        inventory.setItem(4, item.copyWithCount(10));
        storage.setItem(0, item.copyWithCount(6));
        var binding = chestSnapshot(inventory, storage);
        var locked = new InventoryProfilesSlots.Policy(true, Set.of(4, 9));
        var overflow = TransferInventory.withdrawToHand(binding, null, item, 12, 4, locked);
        assertEquals(binding.playerSlots[10], overflow.target());
        assertEquals(6, overflow.plan().amount());
        var changed = item.copy();
        changed.set(DataComponents.CUSTOM_NAME, Component.literal("Different hand stack"));
        inventory.setItem(4, changed);
        assertNull(TransferInventory.withdrawToHand(chestSnapshot(inventory, storage), null, item, 12, 4, locked));
    }

    @Test
    void handOrderCapturesHotbarSlotWithoutChangingOrdinaryWithdrawal() {
        var sample = new ItemStack(Items.STONE, 17);
        var order = TransferOrder.withdrawToHand(8, sample, 23);
        assertEquals(Direction.WITHDRAW, order.direction());
        assertEquals(8, order.preferredHandSlot());
        assertEquals(-1, order.inventorySlot());
        assertEquals(1, order.item().getCount());
        assertEquals(23, order.amount());
        assertEquals(-1, new TransferOrder(Direction.WITHDRAW, -1, sample, 23).preferredHandSlot());
        assertThrows(IllegalArgumentException.class,
                () -> TransferOrder.withdrawToHand(9, sample, 1));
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
