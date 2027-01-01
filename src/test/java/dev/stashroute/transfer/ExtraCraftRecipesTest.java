package dev.stashroute.transfer;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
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
        for (var item : List.of(Items.OAK_LOG, Items.OAK_PLANKS, Items.OAK_SLAB, Items.CRAFTING_TABLE, Items.MILK_BUCKET)) {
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
        assertEquals(List.of(wood, log), outputs);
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
    @Test void rejectsCustomBehaviorAndCraftingRemaindersEvenIfTheGridLooksOrdinary() {
        var custom = new ShapelessRecipe(COMMON, BOOK, new ItemStackTemplate(Items.OAK_PLANKS, 4),
                List.of(Ingredient.of(Items.OAK_LOG))) {};
        var remainder = new ShapelessRecipe(COMMON, BOOK, new ItemStackTemplate(Items.OAK_PLANKS, 4),
                List.of(Ingredient.of(Items.MILK_BUCKET)));
        assertNull(ordinary(custom));
        assertNull(ordinary(remainder));
    }
}
