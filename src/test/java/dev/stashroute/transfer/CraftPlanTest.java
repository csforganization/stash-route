package dev.stashroute.transfer;

import static dev.stashroute.transfer.CraftPlan.State.BLOCKED_MATERIAL;
import static dev.stashroute.transfer.CraftPlan.State.CYCLE;
import static dev.stashroute.transfer.CraftPlan.State.LIMIT;
import static dev.stashroute.transfer.CraftPlan.State.NO_RECIPE;
import static dev.stashroute.transfer.CraftPlan.State.NOT_RUN;
import static dev.stashroute.transfer.CraftPlan.State.READY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CraftPlanTest {
    @BeforeAll
    static void bootstrap() { VanillaTestBootstrap.initialize(); }

    @Test
    void trialsShareOnlyTheIndexAndNeverSpendAnotherTargetsStock() {
        var log = named("log");
        var planks = named("planks");
        var slab = named("slab");
        var recipes = List.of(recipe(planks, 4, log), recipe(slab, 6, planks, planks, planks));
        var stock = new LinkedHashMap<>(Map.of(id(log), 1L));
        var forecast = new CraftPlan.Forecast(stock, Map.of(), recipes);
        stock.clear();
        assertEquals(0, forecast.trial(id(named("unreachable")), 1).supplied());
        assertEquals(6, forecast.trial(id(slab), 12).supplied());
        assertEquals(4, forecast.trial(id(planks), 4).supplied());
        assertEquals(Map.of(id(log), 1L), forecast.trial(id(slab), 6).withdrawals());
    }

    @Test
    void commitsOnlyExecutablePartialRunsAndReportsTheRemainingRawShortage() {
        var wood = named("wood");
        var planks = named("planks");
        var plan = CraftPlan.plan(planks, 8, Map.of(id(wood), 1L, id(planks), 7L), Map.of(),
                List.of(recipe(planks, 4, wood)));

        assertEquals(4, plan.supplied());
        assertEquals(Map.of(id(wood), 1L), plan.withdrawals());
        assertEquals(Map.of(id(wood), 1L), plan.missing());
        assertEquals(List.of(READY, NO_RECIPE, BLOCKED_MATERIAL), states(plan));
        assertEquals(4, plan.steps().getFirst().output().getCount());
        assertEquals(1, plan.steps().getFirst().runs());
        assertEquals(List.of(1), plan.steps().getLast().requires());
    }

    @Test
    void reservesOneBulkYieldAcrossRepeatedCellsAndLinksTheActualProducer() {
        var wood = named("wood");
        var planks = named("planks");
        var stairs = named("stairs");
        var plan = CraftPlan.plan(stairs, 9, Map.of(id(wood), 2L), Map.of(id(planks), 1L),
                List.of(recipe(planks, 4, wood), recipe(stairs, 4, planks, planks, planks)));

        assertEquals(9, plan.supplied());
        assertEquals(Map.of(id(wood), 2L), plan.withdrawals());
        assertTrue(plan.missing().isEmpty());
        assertEquals(List.of(READY, READY, READY), states(plan));
        assertEquals(3, plan.steps().getLast().runs());
        assertEquals(List.of(0, 1), plan.steps().getLast().requires());
    }

    @Test
    void prioritizesExactHeldStockOverWarehouseAndNeverCreditsComponentMismatch() {
        var held = named("held");
        var stored = named("stored");
        var output = named("output");
        var recipe = new CraftPlan.Recipe(output, List.of(new CraftPlan.Ingredient(5, List.of(stored, held))));
        var plan = CraftPlan.plan(output, 1, Map.of(id(stored), 3L), Map.of(id(held), 1L), List.of(recipe));
        assertTrue(plan.withdrawals().isEmpty());
        assertEquals(5, plan.steps().getFirst().inputs().getFirst().cell());
        assertTrue(id(held).matches(plan.steps().getFirst().inputs().getFirst().item()));

        var wrong = CraftPlan.plan(output, 1, Map.of(id(named("renamed held")), 7L), Map.of(),
                List.of(recipe(output, 1, held)));
        assertEquals(0, wrong.supplied());
        assertEquals(Map.of(id(held), 1L), wrong.missing());
    }

    @Test
    void prefersCompleteHeldOrDirectRecipesBeforeExpandingAnEarlierRecipe() {
        var raw = named("raw");
        var intermediate = named("intermediate");
        var direct = named("direct");
        var held = named("held");
        var goal = named("goal");
        var recipes = List.of(recipe(goal, 1, intermediate), recipe(goal, 1, direct), recipe(goal, 1, held),
                recipe(intermediate, 1, raw));
        var warehouse = Map.of(id(raw), 1L, id(direct), 1L);
        var heldPlan = CraftPlan.plan(goal, 1, warehouse, Map.of(id(held), 1L), recipes);
        assertEquals(1, heldPlan.supplied());
        assertTrue(heldPlan.withdrawals().isEmpty());
        assertEquals(List.of(READY), states(heldPlan));
        assertTrue(id(held).matches(heldPlan.steps().getFirst().inputs().getFirst().item()));

        var directPlan = CraftPlan.plan(goal, 1, warehouse, Map.of(), recipes);
        assertEquals(1, directPlan.supplied());
        assertEquals(Map.of(id(direct), 1L), directPlan.withdrawals());
        assertEquals(List.of(READY), states(directPlan));
    }

    @Test
    void prefersCompleteHeldOrDirectMixBeforeACostlierUniformRecipe() {
        var a = named("a");
        var b = named("b");
        var intermediate = named("intermediate");
        var raw = named("raw");
        var goal = named("goal");
        var recipes = List.of(recipe(goal, 1, intermediate), recipe(goal, 1, a), recipe(goal, 1, b),
                recipe(intermediate, 1, raw));
        var held = Map.of(id(a), 1L, id(b), 1L);
        var warehouse = Map.of(id(a), 2L, id(raw), 2L);
        var heldPlan = CraftPlan.plan(goal, 2, warehouse, held, recipes);
        assertEquals(2, heldPlan.supplied());
        assertTrue(heldPlan.withdrawals().isEmpty());
        assertEquals(List.of(READY, READY), states(heldPlan));

        var direct = Map.of(id(a), 1L, id(b), 1L, id(raw), 2L);
        var directPlan = CraftPlan.plan(goal, 2, direct, Map.of(), recipes);
        assertEquals(2, directPlan.supplied());
        assertEquals(held, directPlan.withdrawals());
        assertEquals(List.of(READY, READY), states(directPlan));
    }

    @Test
    void doesNotCommitAFirstPartialRecipeWhenTwoOtherVariantsCanFinishTheTarget() {
        var a = named("a");
        var b = named("b");
        var c = named("c");
        var goal = named("goal");
        var plan = CraftPlan.plan(goal, 2, Map.of(id(a), 1L, id(b), 2L, id(c), 2L), Map.of(), List.of(
                recipe(goal, 1, a, b, c), recipe(goal, 1, b, b), recipe(goal, 1, c, c)));

        assertEquals(2, plan.supplied());
        assertEquals(Map.of(id(b), 2L, id(c), 2L), plan.withdrawals());
        assertTrue(plan.missing().isEmpty());
        assertEquals(List.of(READY, READY), states(plan));
    }

    @Test
    void mixesDeterministicVariantsAcrossRunsWhenNoSingleVariantCoversTheRequest() {
        var oak = named("oak");
        var spruce = named("spruce");
        var result = named("result");
        var recipe = new CraftPlan.Recipe(result, List.of(new CraftPlan.Ingredient(2, List.of(oak, spruce))));
        var plan = CraftPlan.plan(result, 2, Map.of(id(oak), 1L, id(spruce), 1L), Map.of(), List.of(recipe));

        assertEquals(2, plan.supplied());
        assertEquals(Map.of(id(oak), 1L, id(spruce), 1L), plan.withdrawals());
        assertEquals(List.of(READY, READY), states(plan));
        assertTrue(id(oak).matches(plan.steps().getFirst().inputs().getFirst().item()));
        assertTrue(id(spruce).matches(plan.steps().getLast().inputs().getFirst().item()));
    }

    @Test
    void mixesIngredientsWithinOneRecipeWithoutTakingBothScarceAlternativesInTheFirstRun() {
        var a = named("a");
        var b = named("b");
        var c = named("c");
        var d = named("d");
        var goal = named("goal");
        var recipe = new CraftPlan.Recipe(goal, List.of(new CraftPlan.Ingredient(0, List.of(a, b)),
                new CraftPlan.Ingredient(1, List.of(a, b, c, d))));
        var stock = Map.of(id(a), 1L, id(b), 1L, id(c), 1L, id(d), 1L);
        var plan = CraftPlan.plan(goal, 2, stock, Map.of(), List.of(recipe));

        assertEquals(2, plan.supplied());
        assertEquals(stock, plan.withdrawals());
        assertTrue(plan.missing().isEmpty());
        assertEquals(List.of(READY, READY), states(plan));
    }

    @Test
    void backtracksChildRecipesToAvoidConsumingAnotherChildsOnlyRawStock() {
        var rawA = named("rawA");
        var rawB = named("rawB");
        var partA = named("partA");
        var partB = named("partB");
        var goal = named("goal");
        var plan = CraftPlan.plan(goal, 1, Map.of(id(rawA), 1L, id(rawB), 1L), Map.of(), List.of(
                recipe(goal, 1, partA, partB), recipe(partA, 1, rawA), recipe(partA, 1, rawB), recipe(partB, 1, rawA)));

        assertEquals(1, plan.supplied());
        assertEquals(Map.of(id(rawA), 1L, id(rawB), 1L), plan.withdrawals());
        assertEquals(List.of(READY, READY, READY), states(plan));
        assertTrue(id(rawB).matches(plan.steps().getFirst().inputs().getFirst().item()));
        assertEquals(List.of(0, 1), plan.steps().getLast().requires());
    }

    @Test
    void plansLecternsFromOneReachableWoodFamilyAcrossTwoWideIngredientTags() {
        var logs = new ArrayList<ItemStack>();
        var planks = new ArrayList<ItemStack>();
        var slabs = new ArrayList<ItemStack>();
        var recipes = new ArrayList<CraftPlan.Recipe>();
        for (int i = 0; i < 12; i++) {
            logs.add(named("log" + i));
            planks.add(named("planks" + i));
            slabs.add(named("slab" + i));
            recipes.add(recipe(planks.get(i), 4, logs.get(i)));
            recipes.add(recipe(slabs.get(i), 6, planks.get(i), planks.get(i), planks.get(i)));
        }
        var book = named("book");
        var shelf = named("bookshelf");
        var lectern = named("lectern");
        var shelfGrid = new ArrayList<CraftPlan.Ingredient>();
        for (int i = 0; i < 9; i++) shelfGrid.add(new CraftPlan.Ingredient(i, i / 3 == 1 ? List.of(book) : planks));
        recipes.add(new CraftPlan.Recipe(shelf, shelfGrid));
        recipes.add(new CraftPlan.Recipe(lectern, List.of(new CraftPlan.Ingredient(0, slabs),
                new CraftPlan.Ingredient(1, slabs), new CraftPlan.Ingredient(2, slabs),
                new CraftPlan.Ingredient(4, List.of(shelf)), new CraftPlan.Ingredient(7, slabs))));
        var stock = Map.of(id(logs.get(11)), 6L, id(book), 9L);
        var plan = CraftPlan.plan(lectern, 3, stock, Map.of(), recipes);
        assertEquals(3, plan.supplied(), () -> states(plan).toString());
        assertEquals(stock, plan.withdrawals());
        assertTopological(plan);
        var mixed = CraftPlan.plan(lectern, 3,
                Map.of(id(logs.get(0)), 1L, id(logs.get(1)), 1L, id(logs.get(11)), 6L, id(book), 9L), Map.of(), recipes);
        assertEquals(3, mixed.supplied(), () -> states(mixed).toString());
        assertTopological(mixed);
        var shortOneBook = CraftPlan.plan(lectern, 3, Map.of(id(logs.get(11)), 6L, id(book), 8L), Map.of(), recipes);
        assertEquals(2, shortOneBook.supplied());
        assertEquals(Map.of(id(book), 1L), shortOneBook.missing());
        assertTopological(shortOneBook);
    }

    @Test
    void discardedIngredientBranchCannotLeaveAForwardDependencyInTheReport() {
        var x = named("x");
        var y = named("y");
        var a = named("a");
        var b = named("b");
        var intermediate = named("intermediate");
        var base = named("base");
        var scarce = named("scarce");
        var spare = named("spare");
        var goal = named("goal");
        var choice = new CraftPlan.Recipe(a, List.of(new CraftPlan.Ingredient(0, List.of(x, y))));
        var plan = CraftPlan.plan(goal, 1, Map.of(id(scarce), 1L, id(spare), 1L), Map.of(), List.of(
                recipe(goal, 1, a, b), choice, recipe(x, 1, intermediate), recipe(intermediate, 1, base), recipe(base, 1, scarce),
                recipe(y, 1, spare), recipe(b, 1, scarce)));
        assertEquals(1, plan.supplied());
        assertEquals(List.of(1, 2), plan.steps().getLast().requires());
        assertTopological(plan);
    }

    @Test
    void aBlockedRootKeepsItsFundedDependencyAsANotRunForecast() {
        var raw = named("raw");
        var plate = named("plate");
        var gear = named("gear");
        var goal = named("goal");
        var plan = CraftPlan.plan(goal, 1, Map.of(id(raw), 1L), Map.of(), List.of(
                recipe(goal, 1, plate, gear), recipe(plate, 1, raw), recipe(gear, 1, raw)));

        assertEquals(0, plan.supplied());
        assertTrue(plan.withdrawals().isEmpty());
        assertEquals(Map.of(id(raw), 1L), plan.missing());
        assertEquals(List.of(NOT_RUN, NO_RECIPE, BLOCKED_MATERIAL, BLOCKED_MATERIAL), states(plan));
        assertTrue(id(plate).matches(plan.steps().get(0).output()));
        assertTrue(id(gear).matches(plan.steps().get(2).output()));
        assertEquals(List.of(0, 2), plan.steps().getLast().requires());
        assertTopological(plan);
    }

    @Test
    void reportsUnavailableRootOutsideRawCountsButCountsThatItemWhenUsedAsADependency() {
        var raw = named("raw");
        var goal = named("goal");
        var alone = CraftPlan.plan(raw, 3, Map.of(), Map.of(), List.of());
        assertEquals(List.of(NO_RECIPE), states(alone));
        assertEquals(3, alone.steps().getFirst().runs());
        assertTrue(alone.missing().isEmpty());

        var targets = new LinkedHashMap<ItemIdentity, Long>();
        targets.put(id(raw), 3L);
        targets.put(id(goal), 2L);
        var both = CraftPlan.plan(targets, Map.of(), Map.of(), List.of(recipe(goal, 1, raw)));
        assertEquals(0, both.supplied());
        assertEquals(Map.of(id(raw), 2L), both.missing());
        assertEquals(List.of(NO_RECIPE, NO_RECIPE, BLOCKED_MATERIAL), states(both));
        assertEquals(List.of(1), both.steps().getLast().requires());
    }

    @Test
    void detectsCyclesOnTheBranchAndCanTryAnotherRecipeForTheSameItem() {
        var raw = named("raw");
        var a = named("a");
        var b = named("b");
        var loop = List.of(recipe(a, 1, b), recipe(b, 1, a));
        var blocked = CraftPlan.plan(a, 1, Map.of(), Map.of(), loop);
        assertEquals(List.of(CYCLE, BLOCKED_MATERIAL, BLOCKED_MATERIAL), states(blocked));
        assertTrue(blocked.missing().isEmpty());
        assertTrue(blocked.withdrawals().isEmpty());

        var recipes = new ArrayList<>(loop);
        recipes.add(recipe(a, 1, raw));
        var alternative = CraftPlan.plan(a, 1, Map.of(id(raw), 1L), Map.of(), recipes);
        assertEquals(List.of(READY), states(alternative));
        assertEquals(Map.of(id(raw), 1L), alternative.withdrawals());

        var seeded = CraftPlan.plan(a, 1, Map.of(), Map.of(id(a), 1L), loop);
        assertEquals(List.of(READY, READY), states(seeded));
        assertTrue(seeded.withdrawals().isEmpty());
    }

    @Test
    void explainsAnAcyclicIngredientShortageInsteadOfTheFirstCyclicAlternative() {
        var goal = named("goal");
        var intermediate = named("intermediate");
        var raw = named("raw");
        var variants = new CraftPlan.Recipe(goal, List.of(new CraftPlan.Ingredient(0, List.of(intermediate, raw))));
        var plan = CraftPlan.plan(goal, 1, Map.of(), Map.of(), List.of(variants, recipe(intermediate, 1, goal)));

        assertEquals(0, plan.supplied());
        assertTrue(plan.withdrawals().isEmpty());
        assertEquals(Map.of(id(raw), 1L), plan.missing());
        assertEquals(List.of(NO_RECIPE, BLOCKED_MATERIAL), states(plan));
        assertEquals(List.of(0), plan.steps().getLast().requires());
    }

    @Test
    void auditsRemainingTargetsWithOneRealAndDiagnosticLedger() {
        var raw = named("base");
        var scarce = named("also scarce");
        var first = named("first");
        var second = named("second");
        var targets = new LinkedHashMap<ItemIdentity, Long>();
        targets.put(id(first), 1L);
        targets.put(id(second), 1L);
        var plan = CraftPlan.plan(targets, Map.of(id(raw), 1L), Map.of(),
                List.of(recipe(first, 1, raw, scarce), recipe(second, 1, raw, scarce)));

        assertEquals(0, plan.supplied());
        assertTrue(plan.withdrawals().isEmpty());
        assertEquals(Map.of(id(raw), 1L, id(scarce), 2L), plan.missing());
        assertEquals(2, plan.steps().stream().filter(step -> step.state() == BLOCKED_MATERIAL).count());
        assertTopological(plan);
    }

    @Test
    void diagnosticSpreadsEligibleStockAcrossRunsWithoutReportingExtraShortages() {
        var oak = named("oak");
        var spruce = named("spruce");
        var birch = named("birch");
        var catalyst = named("catalyst");
        var output = named("output");
        var recipe = new CraftPlan.Recipe(output, List.of(
                new CraftPlan.Ingredient(0, List.of(oak, spruce)),
                new CraftPlan.Ingredient(1, List.of(oak, birch)),
                new CraftPlan.Ingredient(2, List.of(catalyst))));
        var plan = CraftPlan.plan(output, 2, Map.of(id(oak), 2L, id(spruce), 2L, id(birch), 1L), Map.of(),
                List.of(recipe));

        assertEquals(0, plan.supplied());
        assertTrue(plan.withdrawals().isEmpty());
        assertEquals(Map.of(id(catalyst), 2L), plan.missing());
        assertEquals(List.of(NO_RECIPE, BLOCKED_MATERIAL), states(plan));
        assertEquals(List.of(0), plan.steps().getLast().requires());
    }

    @Test
    void sharesShortageBackedExcessOnlyInTheDiagnosticGraph() {
        var base = named("base");
        var component = named("component");
        var first = named("first");
        var second = named("second");
        var targets = new LinkedHashMap<ItemIdentity, Long>();
        targets.put(id(first), 1L);
        targets.put(id(second), 1L);
        var plan = CraftPlan.plan(targets, Map.of(), Map.of(), List.of(
                recipe(first, 1, component), recipe(second, 1, component), recipe(component, 4, base)));

        assertEquals(0, plan.supplied());
        assertTrue(plan.withdrawals().isEmpty());
        assertEquals(Map.of(id(base), 1L), plan.missing());
        assertEquals(List.of(NO_RECIPE, BLOCKED_MATERIAL, BLOCKED_MATERIAL, BLOCKED_MATERIAL), states(plan));
        assertEquals(List.of(1), plan.steps().get(2).requires());
        assertEquals(List.of(1), plan.steps().get(3).requires());
    }

    @Test
    void keepsASealedPrefixAndChecksDependencyDepthAndLongBulkArithmetic() {
        var raw = named("raw");
        var result = named("result");
        long runs = Long.MAX_VALUE / 4 + 1;
        var bulk = CraftPlan.plan(result, Long.MAX_VALUE, Map.of(id(raw), runs), Map.of(),
                List.of(recipe(result, 4, raw)));
        assertEquals(Long.MAX_VALUE, bulk.supplied());
        assertEquals(runs, bulk.steps().getFirst().runs());
        assertEquals(Map.of(id(raw), runs), bulk.withdrawals());

        List<CraftPlan.Recipe> deep = new ArrayList<>();
        for (int i = 0; i < 80; i++) deep.add(recipe(named("depth " + i), 1, named("depth " + (i + 1))));
        deep.add(recipe(result, 1, raw));
        var targets = new LinkedHashMap<ItemIdentity, Long>();
        targets.put(id(result), 1L);
        targets.put(id(named("depth 0")), 1L);
        var bounded = CraftPlan.plan(targets, Map.of(id(raw), 1L), Map.of(), deep);
        assertEquals(1, bounded.supplied());
        assertEquals(Map.of(id(raw), 1L), bounded.withdrawals());
        assertEquals(READY, bounded.steps().getFirst().state());
        assertTrue(states(bounded).contains(LIMIT));
        assertTopological(bounded);
    }

    @Test
    void snapshotsRecipeStackInputsAndResultMapsDefensively() {
        var raw = named("raw");
        var output = named("result");
        var alternatives = new ArrayList<>(List.of(raw.copyWithCount(9)));
        var recipe = new CraftPlan.Recipe(output.copyWithCount(4), List.of(new CraftPlan.Ingredient(3, alternatives)));
        alternatives.getFirst().setCount(0);
        alternatives.clear();
        recipe.result().setCount(0);
        recipe.ingredients().getFirst().alternatives().getFirst().setCount(5);
        var stock = new LinkedHashMap<>(Map.of(id(raw), 1L));
        var plan = CraftPlan.plan(output, 1, stock, Map.of(), List.of(recipe));
        assertEquals(1, stock.get(id(raw)));
        stock.clear();
        var step = plan.steps().getFirst();
        step.output().setCount(0);
        step.inputs().getFirst().item().setCount(99);

        assertEquals(Map.of(id(raw), 1L), plan.withdrawals());
        assertEquals(4, step.output().getCount());
        assertEquals(1, step.inputs().getFirst().item().getCount());
        assertThrows(UnsupportedOperationException.class, () -> plan.steps().clear());
        assertThrows(UnsupportedOperationException.class, () -> plan.withdrawals().clear());
        assertThrows(UnsupportedOperationException.class, () -> step.requires().add(100));
    }

    private static ItemStack named(String name) {
        var item = new ItemStack(Items.STONE);
        item.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return item;
    }

    private static ItemIdentity id(ItemStack item) { return ItemIdentity.of(item); }

    private static CraftPlan.Recipe recipe(ItemStack result, int count, ItemStack... materials) {
        var grid = new ArrayList<CraftPlan.Ingredient>();
        for (int i = 0; i < materials.length; i++) grid.add(new CraftPlan.Ingredient(i, List.of(materials[i])));
        return new CraftPlan.Recipe(result.copyWithCount(count), grid);
    }

    private static List<CraftPlan.State> states(CraftPlan.Plan plan) {
        return plan.steps().stream().map(CraftPlan.Step::state).toList();
    }

    private static void assertTopological(CraftPlan.Plan plan) {
        for (int i = 0; i < plan.steps().size(); i++) {
            for (int dependency : plan.steps().get(i).requires()) assertTrue(dependency >= 0 && dependency < i);
        }
    }
}
