package dev.stashroute.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.client.ClientRecipeBook;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeBookCategories;
import net.minecraft.world.item.crafting.display.FurnaceRecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;
import net.minecraft.world.item.crafting.display.RecipeDisplayId;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CraftRecipesTest {
    @BeforeAll
    static void bootstrap() {
        VanillaTestBootstrap.initialize();
        // The headless registry fixture binds only the items used by its shared tests.
        var milk = Items.MILK_BUCKET.builtInRegistryHolder();
        if (!milk.areComponentsBound()) milk.bindComponents(DataComponentMap.EMPTY);
    }

    @Test
    void capturesShapedAndShapelessDisplaysInStableOrderWithRealOutputCounts() {
        var book = new ClientRecipeBook();
        var stone = new SlotDisplay.ItemSlotDisplay(Items.STONE);
        var pearl = new SlotDisplay.ItemSlotDisplay(Items.ENDER_PEARL);
        var composite = new SlotDisplay.Composite(List.of(stone, stone, pearl));
        var empty = SlotDisplay.Empty.INSTANCE;
        var named = new ItemStack(Items.EMERALD, 4);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Fixed component"));
        var fixed = new SlotDisplay.ItemStackSlotDisplay(ItemStackTemplate.fromNonEmptyStack(named));
        book.add(entry(43, new ShapelessCraftingRecipeDisplay(List.of(stone, pearl, stone, pearl),
                result(1), table()), List.of(Ingredient.of(Items.STONE), Ingredient.of(Items.ENDER_PEARL),
                Ingredient.of(Items.STONE), Ingredient.of(Items.ENDER_PEARL))));
        book.add(entry(2, new ShapedCraftingRecipeDisplay(2, 3, List.of(stone, empty, empty, composite, pearl, empty),
                fixed, table()), List.of(Ingredient.of(Items.STONE), Ingredient.of(Items.STONE, Items.ENDER_PEARL),
                Ingredient.of(Items.ENDER_PEARL))));
        book.rebuildCollections();

        var recipes = capture(book);
        assertEquals(2, recipes.size());
        var shaped = recipes.getFirst();
        assertEquals(List.of(0, 4, 6), shaped.ingredients().stream().map(CraftPlan.Ingredient::cell).toList());
        assertEquals(4, shaped.result().getCount());
        assertEquals(Component.literal("Fixed component"), shaped.result().get(DataComponents.CUSTOM_NAME));
        var variants = shaped.ingredients().get(1).alternatives();
        assertEquals(List.of(Items.STONE, Items.ENDER_PEARL), variants.stream().map(ItemStack::getItem).toList());
        assertTrue(variants.stream().allMatch(stack -> stack.getCount() == 1));
        assertEquals(List.of(0, 1, 2, 3), recipes.getLast().ingredients().stream()
                .map(CraftPlan.Ingredient::cell).toList());
        book.clear();
        assertEquals(2, recipes.size());
        assertThrows(UnsupportedOperationException.class, recipes::clear);
    }

    @Test
    void wideDisplayKeepsTheSupportedAlternativeEvenWhenOtherChoicesAreInvalid() {
        var book = new ClientRecipeBook();
        var many = new java.util.ArrayList<SlotDisplay>(java.util.Collections.nCopies(180, new SlotDisplay.ItemSlotDisplay(Items.STONE)));
        many.add(new SlotDisplay.ItemSlotDisplay(Items.ENDER_PEARL));
        book.add(entry(1, new ShapelessCraftingRecipeDisplay(List.of(new SlotDisplay.Composite(many)), result(1), table()),
                List.of(Ingredient.of(Items.ENDER_PEARL))));
        book.rebuildCollections();
        var recipes = capture(book);
        assertEquals(1, recipes.size());
        assertEquals(List.of(Items.ENDER_PEARL), recipes.getFirst().ingredients().getFirst().alternatives().stream()
                .map(ItemStack::getItem).toList());
    }

    @Test
    void rejectsMissingMetadataNonCraftingAndAmbiguousOrUnsupportedDisplays() {
        var book = new ClientRecipeBook();
        var stone = new SlotDisplay.ItemSlotDisplay(Items.STONE);
        var requirements = List.of(Ingredient.of(Items.STONE));
        var empty = SlotDisplay.Empty.INSTANCE;
        var dynamic = new SlotDisplay.Composite(List.of(result(1), result(2)));
        var wrapped = new SlotDisplay.Composite(List.of(stone, new SlotDisplay.WithRemainder(stone, stone)));
        var milk = new SlotDisplay.ItemSlotDisplay(Items.MILK_BUCKET);
        book.add(entry(1, new ShapelessCraftingRecipeDisplay(List.of(stone), result(1), table()), null));
        book.add(entry(2, new FurnaceRecipeDisplay(stone, stone, result(1), table(), 200, 0), requirements));
        book.add(entry(3, new ShapelessCraftingRecipeDisplay(List.of(stone), dynamic, table()), requirements));
        book.add(entry(4, new ShapelessCraftingRecipeDisplay(List.of(wrapped), result(1), table()), requirements));
        book.add(entry(5, new ShapelessCraftingRecipeDisplay(List.of(milk), result(1), table()),
                List.of(Ingredient.of(Items.MILK_BUCKET))));
        var dynamicInput = new SlotDisplay.OnlyWithComponent(stone, DataComponents.CUSTOM_NAME);
        book.add(entry(6, new ShapelessCraftingRecipeDisplay(List.of(dynamicInput), result(1), table()), requirements));
        book.add(entry(7, new ShapelessCraftingRecipeDisplay(List.of(stone), result(1), stone), requirements));
        book.add(entry(8, new ShapelessCraftingRecipeDisplay(List.of(empty), result(1), table()), requirements));
        book.add(entry(9, new ShapelessCraftingRecipeDisplay(List.of(stone, stone), result(1), table()), requirements));
        book.add(entry(10, new ShapelessCraftingRecipeDisplay(List.of(stone), result(1), table()),
                List.of(Ingredient.of(Items.DIAMOND))));
        // Positive control for this recipe book fixture and its context.
        book.add(entry(11, new ShapelessCraftingRecipeDisplay(List.of(stone), result(3), table()), requirements));
        book.rebuildCollections();

        var recipes = capture(book);
        assertEquals(1, recipes.size());
        assertEquals(3, recipes.getFirst().result().getCount());
    }

    @Test
    void capturesServerStonecuttingWithoutARecipeBookEntryAndCarriesStationIntoPlan() {
        var entry = new net.minecraft.world.item.crafting.SelectableRecipe.SingleInputEntry<net.minecraft.world.item.crafting.StonecutterRecipe>(
                Ingredient.of(Items.STONE), new net.minecraft.world.item.crafting.SelectableRecipe<>(result(2), Optional.empty()));
        var sync = new net.minecraft.world.item.crafting.SelectableRecipe.SingleInputSet<>(List.of(entry));
        var recipes = CraftRecipes.captureStone(sync, CraftDisplayFixture.emptyContext(), FeatureFlags.VANILLA_SET);
        assertEquals(1, recipes.size());
        var raw = dev.stashroute.panel.ItemIdentity.of(new ItemStack(Items.STONE));
        var plan = CraftPlan.plan(new ItemStack(Items.EMERALD), 4, java.util.Map.of(raw, 2L), java.util.Map.of(), recipes);
        assertEquals(4, plan.supplied());
        assertEquals(java.util.Map.of(raw, 2L), plan.withdrawals());
        assertEquals(CraftStation.STONECUTTER, plan.steps().getFirst().station());
        assertEquals(2, plan.steps().getFirst().runs());
    }

    private static List<CraftPlan.Recipe> capture(ClientRecipeBook book) {
        return CraftRecipes.capture(book, CraftDisplayFixture.emptyContext(),
                FeatureFlags.VANILLA_SET);
    }

    private static RecipeDisplayEntry entry(int id, RecipeDisplay display, List<Ingredient> requirements) {
        return new RecipeDisplayEntry(new RecipeDisplayId(id), display, OptionalInt.empty(),
                RecipeBookCategories.CRAFTING_MISC, Optional.ofNullable(requirements));
    }

    private static SlotDisplay table() { return new SlotDisplay.ItemSlotDisplay(Items.CRAFTING_TABLE); }

    private static SlotDisplay result(int count) {
        return new SlotDisplay.ItemStackSlotDisplay(new ItemStackTemplate(Items.EMERALD, count));
    }
}
