package dev.stashroute.client;

import dev.stashroute.storage.Rule;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class RuleItemCatalogTest {
    private static final Identifier DIAMOND = Identifier.withDefaultNamespace("diamond");
    private static final Identifier PEARL = Identifier.withDefaultNamespace("ender_pearl");
    private static final Identifier MISSING = Identifier.fromNamespaceAndPath("stashroute_test", "old_item");

    @BeforeAll
    static void bootstrap() {
        VanillaTestBootstrap.initialize();
    }

    @Test
    void searchesDisplayNamesAndCanonicalIdsWithoutEmptyOrDuplicateIcons() {
        ItemStack diamond = new ItemStack(Items.DIAMOND);
        diamond.set(DataComponents.CUSTOM_NAME, Component.literal("Shiny 钻石"));
        var catalog = new RuleItemCatalog(Set.of());
        catalog.index(Stream.of(new ItemStack(Items.ENDER_PEARL), ItemStack.EMPTY, diamond, new ItemStack(Items.DIAMOND)));

        assertEquals(List.of(DIAMOND), ids(catalog.search("  SHINY 钻石  ", false)));
        assertEquals(List.of(DIAMOND), ids(catalog.search("MINECRAFT:DIAMOND", false)));
        assertEquals(List.of(PEARL), ids(catalog.search("ENDER_PEARL", false)));
        assertEquals(List.of(DIAMOND, PEARL), ids(catalog.search("", false)));
    }

    @Test
    void unavailableIdsSurviveFilteringAndSavingUntilExplicitlyDeselected() {
        var catalog = new RuleItemCatalog(Set.of(DIAMOND, MISSING));
        catalog.index(Stream.of(new ItemStack(Items.DIAMOND), new ItemStack(Items.ENDER_PEARL)));

        assertTrue(catalog.search("old_item", false).isEmpty());
        var unavailable = catalog.search("stashroute_test:", true).getFirst();
        assertEquals(MISSING, unavailable.id());
        assertTrue(unavailable.icon().isEmpty());
        assertEquals(Set.of(DIAMOND, MISSING), catalog.rule(Rule.Mode.WHITELIST, 64).orElseThrow().ids());

        catalog.toggle(DIAMOND);
        Rule unavailableOnly = catalog.rule(Rule.Mode.WHITELIST, 64).orElseThrow();
        assertEquals(Set.of(MISSING), unavailableOnly.ids());
        assertFalse(unavailableOnly.accepts(new ItemStack(Items.DIAMOND)));
        catalog.toggle(MISSING);
        catalog.toggle(MISSING); // No way to add an arbitrary, unregistered ID.
        assertTrue(catalog.rule(Rule.Mode.WHITELIST, 64).isEmpty());
        assertTrue(catalog.rule(Rule.Mode.BLACKLIST, 64).orElseThrow().accepts(new ItemStack(Items.DIAMOND)));
        assertEquals(Set.of(MISSING), unavailableOnly.ids());
    }

    @Test
    void itemRulesMatchIdNotComponentsAndStackSizeRulesStillIgnoreTheItemDraft() {
        var catalog = new RuleItemCatalog(Set.of());
        catalog.index(Stream.of(new ItemStack(Items.DIAMOND), new ItemStack(Items.ENDER_PEARL)));
        catalog.toggle(DIAMOND);
        ItemStack diamond = new ItemStack(Items.DIAMOND);
        diamond.set(DataComponents.CUSTOM_NAME, Component.literal("Another name"));
        ItemStack pearl = new ItemStack(Items.ENDER_PEARL);

        assertTrue(catalog.rule(Rule.Mode.WHITELIST, 64).orElseThrow().accepts(diamond));
        assertFalse(catalog.rule(Rule.Mode.BLACKLIST, 64).orElseThrow().accepts(diamond));
        assertTrue(catalog.rule(Rule.Mode.BLACKLIST, 64).orElseThrow().accepts(pearl));
        Rule stackRule = catalog.rule(Rule.Mode.STACK_SIZE, 16).orElseThrow();
        assertEquals(Set.of(), stackRule.ids());
        assertTrue(stackRule.accepts(pearl));
        assertFalse(stackRule.accepts(diamond));
        assertEquals(List.of(DIAMOND), ids(catalog.search("", true)));
    }

    @Test
    void gridAndFooterFitScaledGuiAndOnlyGridCellsHit() {
        var compact = ClassificationScreen.ItemGrid.fit(320, 240);
        var roomy = ClassificationScreen.ItemGrid.fit(460, 300);
        int x = compact.x(0), y = compact.y(0);

        assertTrue(compact.panelBottom() <= 236);
        assertTrue(roomy.panelBottom() <= 296);
        assertTrue(roomy.rows() > compact.rows());
        assertEquals(0, compact.slotAt(x, y));
        assertEquals(compact.columns(), compact.slotAt(x, compact.y(compact.columns())));
        assertEquals(compact.slots() - 1, compact.slotAt(compact.x(compact.slots() - 1), compact.y(compact.slots() - 1)));
        assertEquals(-1, compact.slotAt(x - 0.1, y));
        assertEquals(-1, compact.slotAt(x, compact.gridBottom()));
    }

    private static List<Identifier> ids(List<RuleItemCatalog.Entry> entries) {
        return entries.stream().map(RuleItemCatalog.Entry::id).toList();
    }
}
