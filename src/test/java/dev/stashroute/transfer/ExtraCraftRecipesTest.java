package dev.stashroute.transfer;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExtraCraftRecipesTest {
    private static final Recipe.CommonInfo COMMON = new Recipe.CommonInfo(true);
    private static final CraftingRecipe.CraftingBookInfo BOOK = new CraftingRecipe.CraftingBookInfo(CraftingBookCategory.BUILDING, "");
    @BeforeAll static void bootstrap() {
        VanillaTestBootstrap.initialize();
        for (var item : List.of(Items.OAK_LOG, Items.OAK_PLANKS, Items.OAK_SLAB, Items.CRAFTING_TABLE, Items.MILK_BUCKET, Items.BUCKET)) {
            var holder = item.builtInRegistryHolder();
            if (!holder.areComponentsBound()) holder.bindComponents(DataComponentMap.builder()
                    .set(DataComponents.MAX_STACK_SIZE, item == Items.MILK_BUCKET ? 1 : 64).build());
        }
    }
    private static CraftPlan.Recipe ordinary(CraftingRecipe recipe) {
        return CraftRecipes.captureOrdinary(recipe, CraftDisplayFixture.emptyContext(), FeatureFlags.VANILLA_SET);
    }
    private static ShapelessRecipe planks() {
        return new ShapelessRecipe(COMMON, BOOK, new ItemStackTemplate(Items.OAK_PLANKS, 4), List.of(Ingredient.of(Items.OAK_LOG)));
    }
    private static ShapedRecipe slabs() {
        return new ShapedRecipe(COMMON, BOOK, ShapedRecipePattern.of(Map.of('#', Ingredient.of(Items.OAK_PLANKS)), "###"),
                new ItemStackTemplate(Items.OAK_SLAB, 6));
    }
    @Test void localFallbackOnlyFillsMissingSerializerFamilies() {
        var shapedOnly = new ExtraCraftRecipes.SyncedGrids(true, false);
        assertFalse(shapedOnly.complete());
        assertFalse(shapedOnly.needs(slabs()));
        assertTrue(shapedOnly.needs(planks()));
        var shapelessOnly = new ExtraCraftRecipes.SyncedGrids(false, true);
        assertTrue(shapelessOnly.needs(slabs()));
        assertFalse(shapelessOnly.needs(planks()));
        assertTrue(new ExtraCraftRecipes.SyncedGrids(true, true).complete());
    }
    @Test void supplementsMissingIntermediateAndDeduplicatesOutputVariants() {
        var log = ItemIdentity.of(new ItemStack(Items.OAK_LOG));
        var wood = ItemIdentity.of(new ItemStack(Items.OAK_PLANKS));
        var target = ItemIdentity.of(new ItemStack(Items.OAK_SLAB));
        var known = ordinary(slabs());
        assertNotNull(known);
        var outputs = new ArrayList<ItemIdentity>();
        var combined = ExtraCraftRecipes.supplement(List.of(known), List.of(target), (out, ctx, flags) -> {
            outputs.add(out);
            // Mismatched output and a distinct holder with identical layout must not expand the plan.
            return wood.equals(out) ? List.of(known, ordinary(planks()), ordinary(planks())) : List.of();
        }, CraftDisplayFixture.emptyContext(), FeatureFlags.VANILLA_SET);
        assertEquals(List.of(target, wood, log), outputs);
        assertEquals(2, combined.size());
        assertSame(known, combined.getFirst());
        var plan = CraftPlan.plan(target.stack(), 5, Map.of(log, 64L), Map.of(), combined);
        assertEquals(5L, plan.supplied());
        assertEquals(Map.of(log, 1L), plan.withdrawals());
        assertEquals(List.of(4, 6), plan.steps().stream().map(s -> s.output().getCount()).toList());
    }
    @Test void aSynchronizedStonecuttingOutputDoesNotSuppressTheJeiCraftingTableRecipe() {
        var table = ordinary(slabs());
        var cutter = new CraftPlan.Recipe(new ItemStack(Items.OAK_SLAB, 2),
                List.of(new CraftPlan.Ingredient(0, List.of(new ItemStack(Items.OAK_PLANKS)))), CraftStation.STONECUTTER);
        var target = ItemIdentity.of(table.result());
        var result = ExtraCraftRecipes.supplement(List.of(cutter), List.of(target),
                (out, ctx, flags) -> target.equals(out) ? List.of(table) : List.of(),
                CraftDisplayFixture.emptyContext(), FeatureFlags.VANILLA_SET);
        assertEquals(List.of(cutter, table), result);
    }

    @Test void unchangedSnapshotWhenJeiHasNoMatchingStandardRecipe() {
        var base = List.of(ordinary(slabs()));
        var target = ItemIdentity.of(new ItemStack(Items.OAK_SLAB));
        assertSame(base, ExtraCraftRecipes.supplement(base, List.of(target), (out, ctx, flags) -> List.of(),
                CraftDisplayFixture.emptyContext(), FeatureFlags.VANILLA_SET));
    }
    @Test void knownRecipeCannotHideAFundableAlternativeBeyondTheFormerVariantCutoff() {
        var target = ItemIdentity.of(new ItemStack(Items.OAK_PLANKS));
        var log = ItemIdentity.of(new ItemStack(Items.OAK_LOG));
        var variants = new ArrayList<CraftPlan.Recipe>();
        for (int i = 0; i < 40; i++) {
            var named = log.stack();
            named.set(DataComponents.CUSTOM_NAME, Component.literal("other " + i));
            variants.add(new CraftPlan.Recipe(target.stack(), List.of(new CraftPlan.Ingredient(0, List.of(named)))));
        }
        variants.add(ordinary(planks()));
        var merged = ExtraCraftRecipes.supplement(List.of(variants.getFirst()), List.of(target),
                (out, ctx, flags) -> target.equals(out) ? variants : List.of(),
                CraftDisplayFixture.emptyContext(), FeatureFlags.VANILLA_SET);
        assertEquals(41, merged.size());
        assertEquals(4, CraftPlan.plan(target.stack(), 4, Map.of(log, 1L), Map.of(), merged).supplied());
    }

    @Test void longListRetainsLateTargetsAndTheirDependenciesWithoutFollowingCyclesForever() {
        var slab = ItemIdentity.of(new ItemStack(Items.OAK_SLAB));
        var wood = ItemIdentity.of(new ItemStack(Items.OAK_PLANKS));
        var log = ItemIdentity.of(new ItemStack(Items.OAK_LOG));
        var targets = new ArrayList<ItemIdentity>();
        for (int i = 0; i < 300; i++) {
            var named = slab.stack();
            named.set(DataComponents.CUSTOM_NAME, Component.literal("request " + i));
            targets.add(ItemIdentity.of(named));
        }
        targets.add(slab);
        var visited = new java.util.HashSet<ItemIdentity>();
        var result = ExtraCraftRecipes.supplement(List.of(), targets, (out, ctx, flags) -> {
            assertTrue(visited.add(out));
            if (out.equals(slab)) return List.of(ordinary(slabs()));
            if (out.equals(wood)) return List.of(ordinary(planks()));
            if (out.equals(log)) return List.of(new CraftPlan.Recipe(log.stack(), List.of(new CraftPlan.Ingredient(0, List.of(wood.stack())))));
            return List.of(new CraftPlan.Recipe(out.stack(), List.of(new CraftPlan.Ingredient(0, List.of(log.stack())))));
        }, CraftDisplayFixture.emptyContext(), FeatureFlags.VANILLA_SET);
        assertEquals(303, result.size());
        assertEquals(5L, CraftPlan.plan(slab.stack(), 5, Map.of(log, 1L), Map.of(), result).supplied());
    }

    @Test void rejectsCustomBehaviorButAcceptsDeclaredStaticContainerReturns() {
        var custom = new ShapelessRecipe(COMMON, BOOK, new ItemStackTemplate(Items.OAK_PLANKS, 4),
                List.of(Ingredient.of(Items.OAK_LOG))) {};
        var remainder = new ShapelessRecipe(COMMON, BOOK, new ItemStackTemplate(Items.OAK_PLANKS, 4),
                List.of(Ingredient.of(Items.MILK_BUCKET)));
        assertNull(ordinary(custom));
        var fixed = ordinary(remainder);
        assertNotNull(fixed);
        var input = fixed.ingredients().getFirst().alternatives().getFirst();
        assertTrue(new PortableCrafting.Input(0, input).remainder().is(Items.BUCKET));
    }
}
