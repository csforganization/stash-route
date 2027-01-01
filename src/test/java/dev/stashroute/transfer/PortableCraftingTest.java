package dev.stashroute.transfer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.stashroute.storage.VanillaTestBootstrap;
import dev.stashroute.transfer.PortableCrafting.Evidence;
import dev.stashroute.transfer.PortableCrafting.Input;
import java.util.List;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PortableCraftingTest {
    @BeforeAll
    static void bootstrap() {
        VanillaTestBootstrap.initialize();
        for (var item : List.of(Items.OAK_LOG, Items.OAK_PLANKS, Items.STICK, Items.OAK_BUTTON, Items.HONEY_BOTTLE,
                Items.SUGAR, Items.GLASS_BOTTLE, Items.FILLED_MAP)) {
            var holder = BuiltInRegistries.ITEM.get(BuiltInRegistries.ITEM.getKey(item)).orElseThrow();
            // Plain JVM tests don't load the game's item component defaults for these fixture items.
            if (!holder.areComponentsBound()) holder.bindComponents(DataComponentMap.builder()
                    .set(DataComponents.MAX_STACK_SIZE, item == Items.HONEY_BOTTLE ? 16 : 64).build());
        }
    }

    @Test
    void inputRetainsItsExactComponentsAndCountAcrossCopies() {
        var stack = new ItemStack(Items.STONE);
        var name = Component.literal("marked");
        stack.set(DataComponents.CUSTOM_NAME, name);
        var input = new Input(8, stack);
        stack.setCount(4);
        input.item().remove(DataComponents.CUSTOM_NAME);
        assertEquals(1, input.item().getCount());
        assertEquals(name, input.item().get(DataComponents.CUSTOM_NAME));
    }

    @Test
    void vanillaMenuMapsPhysicalInventoryBijectivelyAndRejectsDuplicateSlots() {
        var inventory = new Inventory(null, new EntityEquipment());
        var menu = new CraftingMenu(1, inventory);
        var expected = new int[36];
        for (int i = 0; i < expected.length; i++) expected[i] = i < 9 ? 37 + i : 1 + i;
        assertArrayEquals(expected, PortableCrafting.playerMapping(menu, inventory));
        menu.slots.set(45, menu.getSlot(44));
        assertNull(PortableCrafting.playerMapping(menu, inventory));
    }

    @Test
    void intermediatePreviewCanBeAnotherRecipeButNeedsExactlyOneGridDeltaAndCursor() {
        var ingredient = new ItemStack(Items.CHEST);
        var evidence = Evidence.place(32767, 1, ingredient, new ItemStack(Items.CHEST, 31), null);
        assertTrue(evidence.slot(0, 0, new ItemStack(Items.STONE, 4)));
        assertTrue(evidence.slot(1, 1, ingredient));
        assertTrue(evidence.cursor(new ItemStack(Items.CHEST, 31)));
        assertFalse(evidence.cursor(new ItemStack(Items.CHEST, 31)));
    }

    @Test
    void finalPlacementRejectsAnApproximateOrMissingResult() {
        var plank = new ItemStack(Items.STONE);
        var expected = new ItemStack(Items.DIAMOND, 4);
        assertFalse(Evidence.place(4, 4, plank, ItemStack.EMPTY, expected).slot(5, 0, ItemStack.EMPTY));
        assertFalse(Evidence.place(4, 4, plank, ItemStack.EMPTY, expected).slot(5, 0, new ItemStack(Items.DIAMOND, 3)));
        var wrong = expected.copy();
        wrong.set(DataComponents.CUSTOM_NAME, Component.literal("different"));
        assertFalse(Evidence.place(4, 4, plank, ItemStack.EMPTY, expected).slot(5, 0, wrong));
        var evidence = Evidence.place(4, 4, plank, ItemStack.EMPTY, expected);
        assertTrue(evidence.slot(5, 0, expected));
        assertFalse(evidence.cursor(ItemStack.EMPTY));
        assertFalse(evidence.slot(6, 4, plank)); // rejection is irreversible
    }

    @Test
    void takeRequiresEachSpecialResultDeltaAndEachConsumedCellBeforeCursor() {
        var plank = new ItemStack(Items.STONE);
        var inputs = List.of(new Input(0, plank), new Input(3, plank));
        var batch = new ItemStack(Items.DIAMOND, 4);
        var evidence = Evidence.take(7, inputs, batch);
        assertTrue(evidence.slot(8, 0, ItemStack.EMPTY));
        assertTrue(evidence.slot(9, 0, ItemStack.EMPTY));
        assertTrue(evidence.slot(10, 1, ItemStack.EMPTY));
        assertTrue(evidence.slot(11, 4, ItemStack.EMPTY));
        assertTrue(evidence.cursor(batch));

        var earlyCursor = Evidence.take(7, inputs, batch);
        assertTrue(earlyCursor.slot(8, 0, ItemStack.EMPTY));
        assertTrue(earlyCursor.slot(9, 0, ItemStack.EMPTY));
        assertTrue(earlyCursor.slot(10, 1, ItemStack.EMPTY));
        assertFalse(earlyCursor.cursor(batch));

        var missingPreview = Evidence.take(7, inputs, batch);
        assertTrue(missingPreview.slot(8, 0, ItemStack.EMPTY));
        assertFalse(missingPreview.slot(9, 1, ItemStack.EMPTY));

        var wrongPreview = Evidence.take(7, inputs, batch);
        assertTrue(wrongPreview.slot(8, 0, ItemStack.EMPTY));
        assertFalse(wrongPreview.slot(9, 0, batch));
    }

    @Test
    void containerReturnsRequireTheExactGridStackBeforePickupAndDeposit() {
        var sugar = new ItemStack(Items.SUGAR, 3);
        var inputs = List.of(new Input(0, new ItemStack(Items.HONEY_BOTTLE)));
        var bottle = new ItemStack(Items.GLASS_BOTTLE);
        var take = Evidence.take(12, inputs, sugar);
        assertTrue(take.slot(13, 0, ItemStack.EMPTY));
        assertTrue(take.slot(14, 0, ItemStack.EMPTY));
        assertTrue(take.slot(15, 1, bottle));
        assertTrue(take.cursor(sugar));
        assertTrue(take.complete());
        var wrong = Evidence.take(12, inputs, sugar);
        assertTrue(wrong.slot(13, 0, ItemStack.EMPTY));
        assertTrue(wrong.slot(14, 0, ItemStack.EMPTY));
        assertFalse(wrong.slot(15, 1, ItemStack.EMPTY));
        var pickup = Evidence.pickupContainer(16, 1, bottle);
        assertTrue(pickup.slot(17, 0, ItemStack.EMPTY));
        assertTrue(pickup.slot(18, 0, ItemStack.EMPTY));
        assertTrue(pickup.slot(19, 1, ItemStack.EMPTY));
        assertFalse(pickup.cursor(new ItemStack(Items.STONE)));
        assertFalse(pickup.complete());
    }

    @Test
    void aReturnedBottleMayShowANewPreviewButOnlyTheOriginalResultCanBeCarried() {
        var inputs = List.of(new Input(0, new ItemStack(Items.HONEY_BOTTLE)));
        var sugar = new ItemStack(Items.SUGAR, 3);
        var bottle = new ItemStack(Items.GLASS_BOTTLE);
        var other = new ItemStack(Items.DIAMOND);
        for (var cursor : List.of(sugar, other)) {
            var take = Evidence.take(4, inputs, sugar);
            assertTrue(take.slot(5, 0, ItemStack.EMPTY));
            assertTrue(take.slot(6, 0, other));
            assertTrue(take.slot(7, 1, bottle));
            assertEquals(cursor == sugar, take.cursor(cursor));
            assertEquals(cursor == sugar, take.complete());
        }
    }

    @Test
    void takeRejectsRemainderAndOutOfSequencePackets() {
        var inputs = List.of(new Input(8, new ItemStack(Items.STONE)));
        var batch = new ItemStack(Items.EMERALD);
        var evidence = Evidence.take(12, inputs, batch);
        assertTrue(evidence.slot(13, 0, ItemStack.EMPTY));
        assertFalse(evidence.slot(14, 9, new ItemStack(Items.ENDER_PEARL)));
        assertFalse(Evidence.take(12, inputs, batch).slot(14, 0, ItemStack.EMPTY));
    }

    @Test
    void depositNeedsExactInventorySlotIncreaseAndCursorUpdate() {
        var stack = new ItemStack(Items.DIAMOND, 64);
        var carried = new ItemStack(Items.DIAMOND, 2);
        assertFalse(Evidence.inventory(2, 14, stack, carried).slot(3, 15, stack));
        assertFalse(Evidence.inventory(2, 14, stack, carried).slot(3, 14, stack.copyWithCount(63)));
        var evidence = Evidence.inventory(2, 14, stack, carried);
        assertTrue(evidence.slot(3, 14, stack));
        assertFalse(evidence.cursor(ItemStack.EMPTY));
    }

    @Test
    void largeIngredientPickReturnsExcessToTheSameWorkSlot() {
        var source = new ItemStack(Items.STONE, 64);
        var pick = PickupPlanner.plan(64, 64, 0, 64, 1).orElseThrow();
        var clicks = PortableCrafting.ingredientClicks(23, 6, source, pick);
        assertEquals(List.of(23, 6, 23), clicks.stream().map(PortableCrafting.Placement::slot).toList());
        assertEquals(List.of(32, 1, 63), clicks.stream().map(click -> click.after().getCount()).toList());
        assertEquals(List.of(32, 31, 0), clicks.stream().map(click -> click.carried().getCount()).toList());
        assertEquals(64, source.getCount());
    }

    @Test
    void compactionReducesClicksWithoutChangingAnyGridOrInventoryCount() {
        var input = new ItemStack(Items.STONE, 64);
        var run = List.of(move(23, 1, input), move(23, 5, input.copyWithCount(63)), move(23, 9, input.copyWithCount(62)));
        var baseline = PortableCrafting.fillClicks(run, false);
        var compact = PortableCrafting.fillClicks(run, true);
        assertEquals(9, baseline.size());
        assertEquals(5, compact.size());
        assertEquals(List.of(23, 1, 5, 9, 23), compact.stream().map(PortableCrafting.Placement::slot).toList());
        assertEquals(List.of(1, 1, 1, 1, 0), compact.stream().map(PortableCrafting.Placement::button).toList());
        assertEquals(List.of(32, 31, 30, 29, 0), compact.stream().map(c -> c.carried().getCount()).toList());
        int[] before = new int[46];
        before[23] = 64;
        before[22] = 15;
        int[] expected = before.clone();
        expected[23] = 61;
        expected[1] = expected[5] = expected[9] = 1;
        assertArrayEquals(expected, countsAfter(before, baseline));
        assertArrayEquals(expected, countsAfter(before, compact));
        assertEquals(64, input.getCount());
    }

    @Test
    void compactionUsesWholeStackIfHalfIsInsufficientAndNeverCombinesDifferentSources() {
        var stone = new ItemStack(Items.STONE);
        var run = List.of(move(23, 1, stone.copyWithCount(3)), move(23, 2, stone.copyWithCount(2)),
                move(23, 4, stone), move(24, 7, stone));
        var compact = PortableCrafting.fillClicks(run, true);
        assertEquals(List.of(23, 1, 2, 4, 24, 7), compact.stream().map(PortableCrafting.Placement::slot).toList());
        assertEquals(List.of(0, 1, 1, 0, 0, 0), compact.stream().map(PortableCrafting.Placement::button).toList());
        int[] before = new int[46];
        before[23] = 3;
        before[24] = 1;
        int[] expected = before.clone();
        expected[23] = expected[24] = 0;
        expected[1] = expected[2] = expected[4] = expected[7] = 1;
        assertArrayEquals(expected, countsAfter(before, compact));
    }

    @Test
    void preflightLoadsEqualCountsAndDoesNotMutateTheSnapshot() {
        var stock = craftingStock();
        stock[10] = new ItemStack(Items.OAK_PLANKS, 4);
        stock[45] = ItemStack.EMPTY;
        var plank = new ItemStack(Items.OAK_PLANKS);
        var grid = List.of(new Input(0, plank), new Input(3, plank));
        var plan = CraftBatch.plan(stock, 10, new int[]{10, 45}, grid, new ItemStack(Items.STICK, 4),
                2, input -> 64, i -> 64, i -> 64);
        assertEquals(2, plan.repetitions());
        assertEquals(List.of(10, 1, 10, 4), plan.fill().stream().map(PortableCrafting.Placement::slot).toList());
        assertEquals(List.of(2, 2, 0, 2), plan.fill().stream().map(move -> move.after().getCount()).toList());
        assertTrue(plan.fill().getLast().carried().isEmpty());
        assertEquals(4, stock[10].getCount());
        assertTrue(stock[1].isEmpty());
        assertTrue(stock[45].isEmpty());
    }

    @Test
    void batchSizeIsBoundedAndShrinksToFitOutputWithoutTakingAnUnreservedSlot() {
        var stock = craftingStock();
        stock[10] = new ItemStack(Items.OAK_LOG, 64);
        stock[45] = new ItemStack(Items.OAK_PLANKS, 52);
        var inputs = List.of(new Input(0, new ItemStack(Items.OAK_LOG)));
        var output = new ItemStack(Items.OAK_PLANKS, 4);
        int[] work = {10, 45};
        var fit = CraftBatch.plan(stock, 10, work, inputs, output, 50, input -> 64, i -> 64, i -> 64);
        assertEquals(3, fit.repetitions());
        stock[45] = ItemStack.EMPTY;
        var bounded = CraftBatch.plan(stock, 10, work, inputs, output, 50, input -> 64, i -> 64, i -> 64);
        assertEquals(16, bounded.repetitions());
        stock[45] = new ItemStack(Items.OAK_PLANKS, 60);
        assertNull(CraftBatch.plan(stock, 10, work, inputs, output, 50, input -> 64, i -> 64, i -> 64));
    }

    @Test
    void seedEnablesFullBatchWithSplitIngredientsButNeverWritesProtectedMatchingStack() {
        var stock = craftingStock();
        var log = new ItemStack(Items.OAK_LOG);
        var output = new ItemStack(Items.OAK_PLANKS, 4);
        stock[10] = log.copyWithCount(7);
        stock[11] = log.copyWithCount(9);
        stock[45] = ItemStack.EMPTY; // selected hotbar slot, excluded from work
        var plan = CraftBatch.plan(stock, 10, new int[]{10, 11}, List.of(new Input(0, log)), output,
                16, input -> 64, i -> 64, i -> 64);
        assertEquals(16, plan.repetitions());
        assertEquals(List.of(new PortableCrafting.Deposit(11, 4)), plan.collection().takes().getFirst().deposits());
        assertEquals(List.of(11, 1, 10, 1), plan.fill().stream().map(PortableCrafting.Placement::slot).toList());
        assertEquals(16, plan.fill().getLast().after().getCount());
        assertTrue(plan.fill().getLast().carried().isEmpty());
        stock[45] = output.copyWithCount(60);
        var exact = CraftBatch.plan(stock, 10, new int[]{10, 11}, List.of(new Input(0, log)), output,
                16, input -> 64, i -> 64, i -> 64);
        assertEquals(16, exact.repetitions());
        assertEquals(0, exact.collection().shiftRuns());
        assertEquals(List.of(new CraftBatch.Take(16, List.of(new PortableCrafting.Deposit(10, 64)))),
                exact.collection().takes());
        var unchanged = stock[45];
        exact.forecastInventory(stock, 10, output);
        assertTrue(ItemStack.matches(unchanged, stock[45]));
        assertEquals(64, stock[10].getCount());
    }

    @Test
    void seedMergesInReverseOrderBeforeAProtectedPartialStack() {
        var stock = craftingStock();
        var log = new ItemStack(Items.OAK_LOG);
        var output = new ItemStack(Items.OAK_PLANKS, 4);
        stock[10] = log.copyWithCount(16);
        stock[11] = output.copyWithCount(60); // protected merge target
        stock[12] = ItemStack.EMPTY;
        stock[45] = ItemStack.EMPTY; // protected empty target
        var plan = CraftBatch.plan(stock, 10, new int[]{10, 12}, List.of(new Input(0, log)), output,
                16, input -> 64, i -> 64, i -> 64);
        assertEquals(16, plan.repetitions());
        assertEquals(List.of(new PortableCrafting.Deposit(12, 4)), plan.collection().takes().getFirst().deposits());
        assertEquals(60, stock[11].getCount());
    }

    @Test
    void seedSeveralWorkSlotsBeforeOneShiftMove() {
        var stock = craftingStock();
        var log = new ItemStack(Items.OAK_LOG);
        var output = new ItemStack(Items.OAK_PLANKS, 4);
        stock[10] = log.copyWithCount(48);
        stock[11] = stock[12] = stock[45] = ItemStack.EMPTY;
        var plan = CraftBatch.plan(stock, 10, new int[]{10, 11, 12}, List.of(new Input(0, log)), output,
                48, input -> 64, i -> 64, i -> 64);
        assertEquals(48, plan.repetitions());
        assertEquals(45, plan.collection().shiftRuns());
        assertEquals(List.of(12, 11, 10), plan.collection().takes().stream().map(t -> t.deposits().getFirst().slot()).toList());
        plan.forecastInventory(stock, 10, output);
        assertEquals(64, stock[10].getCount());
        assertEquals(64, stock[11].getCount());
        assertEquals(64, stock[12].getCount());
        assertTrue(stock[45].isEmpty());
    }

    @Test
    void gridSplitPlacesSixteenFromFullSourceInFourExactClicks() {
        var ordinary = PickupPlanner.plan(64, 64, 0, 64, 16).orElseThrow();
        var compact = CraftBatch.compactFill(ordinary, 64);
        assertEquals(4, compact.steps().size());
        assertEquals(new PickupPlanner.Counts(48, 16, 0), compact.steps().getLast().after());
        assertEquals(List.of(1, 0, 1, 0), compact.steps().stream().map(PickupPlanner.Step::button).toList());
        assertEquals(ordinary, CraftBatch.compactFill(ordinary, 16));
    }

    @Test
    void preparationForecastFitsSixteenRunsWithOnlyOneWorkSlot() {
        var stock = craftingStock();
        var log = new ItemStack(Items.OAK_LOG);
        var output = new ItemStack(Items.OAK_PLANKS, 4);
        stock[10] = log.copyWithCount(16);
        stock[45] = ItemStack.EMPTY;
        var step = new CraftPlan.Step(output, 16, List.of(new Input(0, log)), CraftPlan.State.READY, List.of());
        var plan = new CraftPlan.Plan(java.util.Map.of(), java.util.Map.of(), List.of(step), 64);
        assertTrue(PreparationInventory.fitsBatches(plan, stock, new int[]{10}));
        stock[10] = log.copyWithCount(17);
        assertFalse(PreparationInventory.fitsBatches(plan, stock, new int[]{10}));
        assertEquals(17, stock[10].getCount());
        assertTrue(stock[45].isEmpty());
    }

    @Test
    void tightStonecuttingBatchUsesTheFreedInputSlotButNeverAPersonalSlot() {
        var stock = craftingStock();
        var input = new ItemStack(Items.STONE);
        stock[10] = input.copyWithCount(16);
        var step = new CraftPlan.Step(new ItemStack(Items.OAK_PLANKS, 2), 16, List.of(new Input(0, input)),
                CraftPlan.State.READY, List.of(), CraftStation.STONECUTTER);
        var plan = new CraftPlan.Plan(java.util.Map.of(), java.util.Map.of(), List.of(step), 32);
        assertTrue(PreparationInventory.fitsBatches(plan, stock, new int[]{10}));
        stock[10] = input.copyWithCount(17);
        assertFalse(PreparationInventory.fitsBatches(plan, stock, new int[]{10}));
        assertEquals(17, stock[10].getCount());
    }

    @Test
    void batchRejectsRemaindersAndUsesExactPickupForPostProcessedOutput() {
        var stock = craftingStock();
        stock[10] = new ItemStack(Items.HONEY_BOTTLE, 2);
        stock[45] = ItemStack.EMPTY;
        assertNull(CraftBatch.plan(stock, 10, new int[]{10, 45}, List.of(new Input(0, stock[10].copyWithCount(1))),
                new ItemStack(Items.SUGAR, 3), 2, input -> 64, i -> 64, i -> 64));
        stock[10] = new ItemStack(Items.OAK_PLANKS, 2);
        var output = new ItemStack(Items.FILLED_MAP);
        assertFalse(VanillaItemClicks.craftQuickMove(output));
        var exact = CraftBatch.plan(stock, 10, new int[]{10, 45}, List.of(new Input(0, new ItemStack(Items.OAK_PLANKS))),
                output, 2, input -> 64, i -> 64, i -> 64);
        assertEquals(2, exact.repetitions());
        assertEquals(0, exact.collection().shiftRuns());
    }

    @Test
    void batchDestinationProofMatchesReverseMergeThenFirstEmptyAndRejectsPartialResult() {
        var stock = craftingStock();
        var output = new ItemStack(Items.STICK, 4);
        stock[45] = ItemStack.EMPTY;
        stock[42] = new ItemStack(Items.STICK, 62);
        var route = CraftBatch.destinations(stock, 10, new int[]{45, 42}, output, 2, i -> 64, i -> true);
        assertEquals(List.of(42, 45), route.stream().map(CraftBatch.Destination::slot).toList());
        assertEquals(List.of(64, 6), route.stream().map(dest -> dest.after().getCount()).toList());
        assertEquals(62, stock[42].getCount());
        assertTrue(stock[45].isEmpty());
        assertNull(CraftBatch.destinations(stock, 10, new int[]{45}, output, 2, i -> 64, i -> true));
        assertNull(CraftBatch.destinations(stock, 10, new int[]{42}, output, 2, i -> 64, i -> true));
        assertNull(CraftBatch.destinations(stock, 10, new int[]{45, 42}, output, 2, i -> i == 45 ? 3 : 64, i -> true));
    }

    @Test
    void predictedOutputRouteAgreesWithTheRealVanillaMergeHelper() {
        var inventory = new Inventory(null, new EntityEquipment());
        var menu = new CraftingMenu(1, inventory) {
            boolean insertResult(ItemStack item) { return moveItemStackTo(item, 10, 46, true); }
        };
        var stock = craftingStock();
        var result = new ItemStack(Items.STICK, 4);
        stock[45] = ItemStack.EMPTY;
        stock[44] = new ItemStack(Items.STICK, 62);
        stock[23] = new ItemStack(Items.STICK, 63);
        for (int i = 10; i < stock.length; i++) menu.getSlot(i).set(stock[i].copy());
        var route = CraftBatch.destinations(stock, 10, new int[]{23, 44, 45}, result, 4,
                i -> menu.getSlot(i).getMaxStackSize(result), i -> menu.getSlot(i).mayPlace(result));
        for (int i = 0; i < 4; i++) {
            var out = result.copy();
            assertTrue(menu.insertResult(out));
            assertTrue(out.isEmpty());
        }
        var expected = stock.clone();
        route.forEach(dest -> expected[dest.slot()] = dest.after());
        for (int i = 10; i < stock.length; i++) assertTrue(ItemStack.matches(expected[i], menu.getSlot(i).getItem()), "slot " + i);
    }

    @Test
    void batchEvidenceNeedsEveryPreviewGridAndOutputDeltaWithoutCursorPacket() {
        var plan = batchEvidence(32766);
        var output = new ItemStack(Items.STICK, 4);
        assertTrue(plan.slot(32767, 0, output));
        assertTrue(plan.slot(0, 0, output));
        // Last repetition can briefly show a different recipe, but must end with empty preview.
        assertTrue(plan.slot(1, 0, new ItemStack(Items.OAK_BUTTON)));
        assertTrue(plan.slot(2, 0, ItemStack.EMPTY));
        assertTrue(plan.slot(3, 1, ItemStack.EMPTY));
        assertTrue(plan.slot(4, 4, ItemStack.EMPTY));
        assertFalse(plan.complete());
        assertTrue(plan.slot(5, 45, new ItemStack(Items.STICK, 8)));
        assertTrue(plan.complete());
        assertFalse(plan.slot(6, 44, new ItemStack(Items.STICK)));
    }

    @Test
    void batchEvidenceRejectsDifferentPreviewPrematureCursorAndWrongFinalStacks() {
        var output = new ItemStack(Items.STICK, 4);
        assertFalse(batchEvidence(1).slot(2, 0, new ItemStack(Items.STICK, 3)));
        assertFalse(batchEvidence(1).cursor(ItemStack.EMPTY));
        var plan = batchEvidence(1);
        assertTrue(plan.slot(2, 0, output));
        assertTrue(plan.slot(3, 0, output));
        assertTrue(plan.slot(4, 0, ItemStack.EMPTY));
        assertTrue(plan.slot(5, 0, ItemStack.EMPTY));
        assertTrue(plan.slot(6, 1, ItemStack.EMPTY));
        assertTrue(plan.slot(7, 4, ItemStack.EMPTY));
        assertFalse(plan.slot(8, 45, new ItemStack(Items.STICK, 7)));
        assertFalse(plan.complete());
        assertFalse(plan.slot(8, 45, new ItemStack(Items.STICK, 8)));
    }

    private static Evidence batchEvidence(int state) {
        var plank = new ItemStack(Items.OAK_PLANKS);
        return Evidence.batch(state, List.of(new Input(0, plank), new Input(3, plank)), new ItemStack(Items.STICK, 4), 2,
                List.of(new CraftBatch.Destination(45, new ItemStack(Items.STICK, 8))));
    }

    private static ItemStack[] craftingStock() {
        var stock = new ItemStack[46];
        java.util.Arrays.fill(stock, ItemStack.EMPTY);
        for (int i = 10; i < 46; i++) stock[i] = new ItemStack(Items.DIAMOND, 64);
        return stock;
    }

    private static PortableCrafting.IngredientMove move(int source, int cell, ItemStack stack) {
        var plan = PickupPlanner.plan(stack.getCount(), 64, 0, 64, 1).orElseThrow();
        return new PortableCrafting.IngredientMove(source, cell, stack, plan);
    }

    private static int[] countsAfter(int[] before, List<PortableCrafting.Placement> clicks) {
        int[] current = before.clone();
        int sum = java.util.Arrays.stream(before).sum();
        for (var click : clicks) {
            current[click.slot()] = click.after().getCount();
            assertEquals(sum, java.util.Arrays.stream(current).sum() + click.carried().getCount());
        }
        assertTrue(clicks.getLast().carried().isEmpty());
        return current;
    }

    @Test
    void combinedCapacityUsesOnlyWorkSlotsAndExactVanillaMergeIdentity() {
        var named = new ItemStack(Items.DIAMOND, 62);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("different"));
        var items = new ItemStack[]{ItemStack.EMPTY, new ItemStack(Items.DIAMOND, 62), named, ItemStack.EMPTY};
        var output = new ItemStack(Items.DIAMOND, 4);
        assertNull(PortableCrafting.deposits(items, new int[]{1, 2}, output, i -> 64));
        assertEquals(List.of(new PortableCrafting.Deposit(1, 2), new PortableCrafting.Deposit(3, 2)),
                PortableCrafting.deposits(items, new int[]{3, 2, 1}, output, i -> 64));
        assertTrue(items[3].isEmpty());
        assertEquals(62, items[1].getCount());
    }
}
