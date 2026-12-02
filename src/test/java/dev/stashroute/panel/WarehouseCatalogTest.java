package dev.stashroute.panel;

import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WarehouseCatalogTest {
    @BeforeAll
    static void bootstrap() {
        VanillaTestBootstrap.initialize();
    }

    @Test
    void groupsExactComponentsAcrossContainersButDoesNotMergeDifferentNamesOrDamage() {
        ItemStack pick = new ItemStack(Items.IRON_PICKAXE);
        ItemStack worn = pick.copy();
        worn.setDamageValue(12);
        ItemStack named = pick.copy();
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Other pick"));

        WarehouseCatalog catalog = WarehouseCatalog.fromSlots(List.of(
                List.of(pick, worn), List.of(pick.copy(), named)));

        assertEquals(3, catalog.entries().size());
        assertEquals(2L, catalog.amount(ItemIdentity.of(pick)));
        assertEquals(1L, catalog.amount(ItemIdentity.of(worn)));
        assertEquals(1L, catalog.amount(ItemIdentity.of(named)));
    }

    @Test
    void distinguishesUnknownAndScannedEmptyAndDoesNotOverflowIntTotals() {
        ItemStack diamonds = new ItemStack(Items.DIAMOND, Integer.MAX_VALUE);
        WarehouseCatalog catalog = WarehouseCatalog.fromSlots(Arrays.asList(
                null, List.of(), List.of(ItemStack.EMPTY), List.of(diamonds, diamonds.copy())));

        assertEquals(1, catalog.unscanned());
        assertEquals(3, catalog.scanned());
        assertEquals(1, catalog.entries().size());
        assertEquals(2L * Integer.MAX_VALUE, catalog.amount(ItemIdentity.of(diamonds)));
    }

    @Test
    void searchesLocalizedAndCustomNamesAsWellAsRegistryIds() {
        ItemStack namedDiamond = new ItemStack(Items.DIAMOND, 7);
        // English renders this as "Monster Spawner"; neither the translation key nor ID contains "monster".
        namedDiamond.set(DataComponents.ITEM_NAME, Component.translatable("block.minecraft.spawner"));
        namedDiamond.set(DataComponents.CUSTOM_NAME, Component.literal("遗物 — Ancient Relic"));
        WarehouseCatalog catalog = WarehouseCatalog.fromSlots(List.of(
                List.of(namedDiamond, new ItemStack(Items.EMERALD, 4))));
        List<WarehouseCatalog.Entry> diamond = List.of(catalog.entries().getFirst());

        assertEquals(diamond, catalog.search("MONSTER  Spawner"));
        assertEquals(diamond, catalog.search("ancIENT\trelic"));
        assertEquals(diamond, catalog.search("遗物"));
        assertEquals(diamond, catalog.search("\tMINECRAFT:DIAMOND  "));
        assertEquals(diamond, catalog.search("diamond relic"));
        assertTrue(catalog.search("nonexistent").isEmpty());
    }

    @Test
    void blankSearchPreservesOrderAndFilteringDoesNotChangeWithdrawalTotalsOrQueue() {
        ItemStack diamonds = new ItemStack(Items.DIAMOND, 7);
        ItemIdentity identity = ItemIdentity.of(diamonds);
        WarehouseCatalog catalog = WarehouseCatalog.fromSlots(Arrays.asList(
                List.of(diamonds, new ItemStack(Items.EMERALD, 4)), List.of(diamonds.copy()), null));
        SelectionQueue queue = new SelectionQueue();
        var target = SelectionQueue.Target.withdraw(identity);
        queue.put(target, identity, 14);

        assertEquals(catalog.entries(), catalog.search(""));
        assertEquals(catalog.entries(), catalog.search(" \t\n　 "));
        assertEquals(1, catalog.search("emerald").size());
        assertEquals(1, catalog.search("diamond").size());
        assertEquals(14L, catalog.search("diamond").getFirst().amount());
        assertEquals(14L, catalog.amount(identity));
        assertEquals(2, catalog.scanned());
        assertEquals(1, catalog.unscanned());
        assertEquals(0, queue.revalidate((ignored, item) -> catalog.amount(item)));
        assertTrue(queue.contains(target));
    }

    @Test
    void sortFiltersAndOrdersEntireViewWithoutChangingTotalsOrQueue() {
        var emerald = named(new ItemStack(Items.EMERALD, 9), "Zeta Gem");
        var diamond = named(new ItemStack(Items.DIAMOND, 2), "Alpha Gem");
        var stone = named(new ItemStack(Items.STONE, 4), "Beta Gem");
        var catalog = WarehouseCatalog.fromSlots(List.of(List.of(emerald, stone, diamond), List.of(diamond.copy())));
        var identity = ItemIdentity.of(emerald);
        var queue = new SelectionQueue();
        queue.put(SelectionQueue.Target.withdraw(identity), identity, 9);
        var locale = java.util.Locale.ENGLISH;

        assertEquals(List.of("Zeta Gem", "Beta Gem", "Alpha Gem"), names(catalog.view("gem", StockSort.ORIGINAL, locale)));
        assertEquals(List.of("Zeta Gem", "Alpha Gem", "Beta Gem"), names(catalog.view("gem", StockSort.COUNT_DESC, locale)));
        assertEquals(List.of("Alpha Gem", "Beta Gem", "Zeta Gem"), names(catalog.view("gem", StockSort.COUNT_ASC, locale)));
        assertEquals(List.of("Beta Gem", "Alpha Gem"), names(catalog.view("gem minecraft", StockSort.NAME_DESC, locale).subList(1, 3)));
        assertEquals(List.of("Alpha Gem", "Beta Gem", "Zeta Gem"), names(catalog.view("gem", StockSort.NAME_ASC, locale)));
        assertEquals(List.of("Alpha Gem", "Beta Gem", "Zeta Gem"), names(catalog.view("gem", StockSort.MOD, locale)));
        assertEquals(List.of("Alpha Gem"), names(catalog.view("gem diamond", StockSort.COUNT_DESC, locale)));
        assertEquals(9, catalog.amount(identity));
        assertEquals(0, queue.revalidate((target, item) -> catalog.amount(item)));
        assertEquals(1, queue.size());
    }

    @Test
    void sortUsesLongQuantitiesAndPreservesEqualNamedComponentVariants() {
        var pick = new ItemStack(Items.IRON_PICKAXE);
        var worn = pick.copy();
        worn.setDamageValue(12);
        var huge = new ItemStack(Items.DIAMOND, Integer.MAX_VALUE);
        var catalog = WarehouseCatalog.fromSlots(List.of(List.of(worn, pick, huge), List.of(huge.copy())));
        var sorted = catalog.view("", StockSort.COUNT_DESC, java.util.Locale.ENGLISH);
        assertEquals(2L * Integer.MAX_VALUE, sorted.getFirst().amount());
        assertEquals(12, sorted.get(1).stack().getDamageValue());
        assertEquals(0, sorted.get(2).stack().getDamageValue());
    }

    @Test
    void creativeOrderUsesFirstAppearanceAndKeepsVariantsAndUnlistedItems() {
        var stone = new ItemStack(Items.STONE);
        var diamond = new ItemStack(Items.DIAMOND, 2);
        var renamed = named(new ItemStack(Items.DIAMOND), "An heirloom");
        var emerald = new ItemStack(Items.EMERALD);
        var pearl = new ItemStack(Items.ENDER_PEARL);
        var catalog = WarehouseCatalog.fromSlots(List.of(List.of(pearl, stone, renamed, emerald, diamond)));
        var stoneId = net.minecraft.resources.Identifier.withDefaultNamespace("stone");
        var diamondId = net.minecraft.resources.Identifier.withDefaultNamespace("diamond");
        var emeraldId = net.minecraft.resources.Identifier.withDefaultNamespace("emerald");
        var ranks = CreativeStockOrder.firstRanks(List.of(diamondId, emeraldId, diamondId, stoneId));
        var sorted = catalog.view("", StockSort.CREATIVE, java.util.Locale.ENGLISH, ranks);

        assertEquals(List.of(renamed.getItem(), diamond.getItem(), emerald.getItem(), stone.getItem(), pearl.getItem()),
                sorted.stream().map(entry -> entry.stack().getItem()).toList());
        assertEquals(List.of(1L, 2L, 1L, 1L, 1L), sorted.stream().map(WarehouseCatalog.Entry::amount).toList());
        assertEquals(sorted.subList(0, 2), catalog.view("diamond", StockSort.CREATIVE, java.util.Locale.ENGLISH, ranks));
        assertEquals(catalog.entries(), catalog.view("", StockSort.CREATIVE, java.util.Locale.ENGLISH, java.util.Map.of()));
        assertEquals(2L, catalog.amount(ItemIdentity.of(diamond)));
    }

    @Test
    void shulkerSearchReturnsTheRealBoxOnceEvenWhenSeveralContentsMatch() {
        var first = new ItemStack(Items.DIAMOND, 3);
        var other = named(new ItemStack(Items.EMERALD, 7), "Emerald Marker");
        var registry = net.minecraft.core.registries.BuiltInRegistries.ITEM;
        var red = registry.getOptional(net.minecraft.resources.Identifier.withDefaultNamespace("red_shulker_box")).orElseThrow();
        var blue = registry.getOptional(net.minecraft.resources.Identifier.withDefaultNamespace("blue_shulker_box")).orElseThrow();
        var filled = new ItemStack(red);
        filled.set(DataComponents.CONTAINER, net.minecraft.world.item.component.ItemContainerContents.fromItems(
                List.of(ItemStack.EMPTY, first, other, other.copy())));
        var empty = new ItemStack(blue);
        var catalog = WarehouseCatalog.fromSlots(List.of(List.of(filled, empty)));
        var result = catalog.search("emerald marker");
        assertEquals(1, result.size());
        assertEquals(ItemIdentity.of(filled), result.getFirst().item());
        assertTrue(result.getFirst().contentBadge().is(Items.DIAMOND));
        assertEquals(1, result.getFirst().contentBadge().getCount());
        assertEquals(result, catalog.search("minecraft:red_shulker_box"));
        assertTrue(result.getFirst().stack().is(red));
        assertTrue(catalog.search("minecraft:blue_shulker_box").getFirst().contentBadge().isEmpty());
        assertEquals(0, catalog.amount(ItemIdentity.of(other)));
    }

    private static ItemStack named(ItemStack item, String name) {
        item.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return item;
    }

    private static List<String> names(List<WarehouseCatalog.Entry> entries) {
        return entries.stream().map(e -> e.stack().getHoverName().getString()).toList();
    }

    @Test
    void identityAndCatalogDoNotAliasMutableItemStack() {
        ItemStack diamonds = new ItemStack(Items.DIAMOND, 6);
        ItemIdentity expected = ItemIdentity.of(diamonds);
        WarehouseCatalog catalog = WarehouseCatalog.fromSlots(List.of(List.of(diamonds)));
        diamonds.set(DataComponents.CUSTOM_NAME, Component.literal("Changed afterwards"));
        diamonds.setCount(1);
        ItemStack icon = catalog.entries().getFirst().stack();
        icon.set(DataComponents.CUSTOM_NAME, Component.literal("Changed icon"));

        assertEquals(6L, catalog.amount(expected));
        assertEquals(0L, catalog.amount(ItemIdentity.of(diamonds)));
        assertEquals(0L, catalog.amount(ItemIdentity.of(icon)));
        assertEquals(new ItemStack(Items.DIAMOND).getHoverName(), expected.stack().getHoverName());
    }
}
