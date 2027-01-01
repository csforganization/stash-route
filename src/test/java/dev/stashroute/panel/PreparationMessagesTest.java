package dev.stashroute.panel;

import static dev.stashroute.transfer.PreparationResult.Issue.*;
import static dev.stashroute.transfer.PreparationResult.StepState.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.stashroute.storage.VanillaTestBootstrap;
import dev.stashroute.transfer.CraftPlan;
import dev.stashroute.transfer.PreparationResult;
import dev.stashroute.transfer.PreparationResult.Issue;
import dev.stashroute.transfer.PreparationResult.Step;
import dev.stashroute.transfer.PreparationResult.StepState;
import dev.stashroute.transfer.TransferController.Reason;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PreparationMessagesTest {
    private static ItemIdentity slab, planks, log;

    @BeforeAll static void bootstrap() {
        VanillaTestBootstrap.initialize();
        for (var item : List.of(Items.OAK_SLAB, Items.OAK_PLANKS, Items.OAK_LOG)) {
            var holder = item.builtInRegistryHolder();
            if (!holder.areComponentsBound()) holder.bindComponents(DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 64).build());
        }
        slab = ItemIdentity.of(Items.OAK_SLAB.getDefaultInstance());
        planks = ItemIdentity.of(Items.OAK_PLANKS.getDefaultInstance());
        log = ItemIdentity.of(Items.OAK_LOG.getDefaultInstance());
    }

    private static PreparationResult result(Map<ItemIdentity, Long> targets, Map<ItemIdentity, Long> stored,
                                            Map<ItemIdentity, Long> missing, List<Step> steps, boolean craft,
                                            Issue issue, Reason cause, boolean recovery) {
        return new PreparationResult(new ProjectionRequest("Oak", targets, false, craft), stored, missing, steps,
                Map.of(), Map.of(), Map.of(), Reason.NONE, false, issue, cause, recovery);
    }

    private static Step step(ItemIdentity item, StepState state, Integer... deps) {
        return new Step(item, 1, 1, 0, state, List.of(deps));
    }

    private static TranslatableContents message(Component component, String suffix) {
        var content = assertInstanceOf(TranslatableContents.class, component.getContents());
        assertEquals("stashroute.prepare." + suffix, content.getKey());
        return content;
    }

    private static CraftPlan.Recipe recipe(ItemIdentity output, int yield, ItemIdentity input, int cells) {
        var ingredients = java.util.stream.IntStream.range(0, cells)
                .mapToObj(i -> new CraftPlan.Ingredient(i, List.of(input.stack()))).toList();
        return new CraftPlan.Recipe(output.stack().copyWithCount(yield), ingredients);
    }

    private static List<Step> audit(CraftPlan.Plan plan) {
        return plan.steps().stream().map(s -> new Step(ItemIdentity.of(s.output()), s.output().getCount(), s.runs(), 0,
                s.state() == CraftPlan.State.READY ? NOT_RUN : StepState.valueOf(s.state().name()), s.requires())).toList();
    }

    @Test void absentTargetRecipeDoesNotAskForMoreOakLogs() {
        var targets = Map.of(slab, 5L);
        var stock = Map.of(log, 64L);
        var plankRecipe = recipe(planks, 4, log, 1);
        var locked = CraftPlan.plan(targets, stock, Map.of(), List.of(plankRecipe));
        assertEquals(0, locked.supplied());
        var report = result(targets, Map.of(), locked.missing(), audit(locked), true, STOCK, Reason.NO_STOCK, false);
        assertArrayEquals(new Object[]{0L, 5L, slab.stack().getHoverName()}, message(PreparationMessages.summary(report), "result.no_recipe").getArgs());
        message(PreparationMessages.advice(report), "advice.recipe");

        // Same inventory; adding the available target recipe makes the ordinary plan succeed.
        var unlocked = CraftPlan.plan(targets, stock, Map.of(), List.of(plankRecipe, recipe(slab, 6, planks, 3)));
        assertEquals(5, unlocked.supplied());
        var done = result(targets, targets, Map.of(), List.of(), true, COMPLETE, Reason.COMPLETED, false);
        message(PreparationMessages.summary(done), "result.complete");
        assertNull(PreparationMessages.advice(done));
    }

    @Test void terminalNoRecipeOnIngredientIsAQuantifiedMaterialShortage() {
        var targets = Map.of(slab, 5L);
        var forecast = CraftPlan.plan(targets, Map.of(), Map.of(), List.of(recipe(slab, 6, planks, 3)));
        assertEquals(Map.of(planks, 3L), forecast.missing());
        var r = result(targets, Map.of(), forecast.missing(), audit(forecast), true, STOCK, Reason.NO_STOCK, false);
        assertArrayEquals(new Object[]{0L, 5L, planks.stack().getHoverName(), 3L}, message(PreparationMessages.summary(r), "result.missing_material").getArgs());
        message(PreparationMessages.advice(r), "advice.material");
    }

    @Test void mixedReasonsIncompleteEvidenceAndPlannerLimitsDoNotClaimMissingRecipesOrIngredients() {
        var targets = Map.of(slab, 5L, log, 2L);
        var steps = List.of(step(planks, NO_RECIPE), step(slab, BLOCKED_MATERIAL, 0), step(log, NO_RECIPE));
        for (var r : List.of(
                result(targets, Map.of(), Map.of(planks, 3L), steps, true, STOCK, Reason.NO_STOCK, false),
                result(targets, Map.of(), Map.of(), List.of(step(log, NO_RECIPE)), true, STOCK, Reason.NO_STOCK, false),
                result(Map.of(planks, 3L, slab, 5L), Map.of(), Map.of(), steps.subList(0, 2), true, STOCK, Reason.NO_STOCK, false),
                result(Map.of(slab, 5L), Map.of(), Map.of(log, 1L), List.of(step(log, CYCLE), step(slab, BLOCKED_MATERIAL, 0)), true, STOCK, Reason.NO_STOCK, false))) {
            message(PreparationMessages.summary(r), "result.plan_unresolved");
            message(PreparationMessages.advice(r), "advice.plan");
        }
        var limit = result(Map.of(slab, 5L), Map.of(), Map.of(), List.of(step(slab, LIMIT)), true, STOCK, Reason.NO_STOCK, false);
        message(PreparationMessages.summary(limit), "result.plan_limit");
        message(PreparationMessages.advice(limit), "advice.plan_limit");
    }

    @Test void disabledCraftUsesRemainingFinishedItemCountButStopsAndRecoveryComeFirst() {
        var targets = Map.of(slab, 5L);
        var stored = Map.of(slab, 2L);
        var direct = result(targets, stored, Map.of(), List.of(), false, STOCK, Reason.NO_STOCK, false);
        assertArrayEquals(new Object[]{2L, 5L, slab.stack().getHoverName(), 3L}, message(PreparationMessages.summary(direct), "result.direct_shortage").getArgs());
        message(PreparationMessages.advice(direct), "advice.direct");
        var stale = List.of(step(slab, NO_RECIPE));
        var stop = result(targets, stored, Map.of(), stale, true, STOPPED, Reason.SOURCE_CHANGED, true);
        assertEquals(Component.translatable("stashroute.reason.source_changed"), message(PreparationMessages.summary(stop), "result.stopped_reason").getArgs()[2]);
        assertNull(PreparationMessages.advice(stop));
        var unsafe = result(targets, stored, Map.of(), stale, true, STOCK, Reason.NO_STOCK, true);
        message(PreparationMessages.summary(unsafe), "result.recovery");
        assertNull(PreparationMessages.advice(unsafe));
        var back = result(targets, stored, Map.of(), stale, true, RETURN_FAILED, Reason.INTERFERENCE, false);
        message(PreparationMessages.summary(back), "result.return_failed_reason");
        assertNull(PreparationMessages.advice(back));
    }
}
