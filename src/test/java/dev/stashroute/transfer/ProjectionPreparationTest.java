package dev.stashroute.transfer;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class ProjectionPreparationTest {
    @BeforeAll static void bootstrap() { VanillaTestBootstrap.initialize(); }

    private static ItemStack box(String color) {
        return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(color + "_shulker_box")));
    }

    private static Rule only(String path) {
        return new Rule(Rule.Mode.WHITELIST, Set.of(Identifier.withDefaultNamespace(path)), 0);
    }

    private static Map<ItemIdentity, Long> stock(ItemStack... stacks) {
        var result = new LinkedHashMap<ItemIdentity, Long>();
        for (var stack : stacks) result.merge(ItemIdentity.of(stack), (long) stack.getCount(), Long::sum);
        return result;
    }

    @Test void withdrawalFreesRoomOnlyForTheAcceptedColor() {
        var red = box("red");
        var blue = box("blue");
        var full = new StoredContainer(only("blue_shulker_box"), List.of(red, blue), 1);
        var redUnknown = new StoredContainer(only("red_shulker_box"), null, 0);
        assertEquals(ItemIdentity.of(blue), ProjectionPreparation.findEmptyBox(stock(red, blue),
                List.of(full, redUnknown), Rule.CategoryMembership.NONE));
    }

    @Test void possibleReleaseFromAnotherSourceDoesNotBeatKnownRoom() {
        var red = box("red");
        var blue = box("blue");
        var first = new StoredContainer(only("red_shulker_box"), List.of(red), 1);
        var other = new StoredContainer(only("stone"), List.of(red, blue), 1);
        var category = Identifier.withDefaultNamespace("functional_blocks");
        var free = new StoredContainer(new Rule(Rule.Mode.CATEGORY, Set.of(category), 0), List.of(ItemStack.EMPTY), 1);
        assertEquals(ItemIdentity.of(blue), ProjectionPreparation.findEmptyBox(stock(red, red, blue),
                List.of(first, other, free), (id, item) -> id.equals(category) && item.getPath().equals("blue_shulker_box")));
    }

    @Test void releaseRequiresExactComponentsAndAnEntireSlot() {
        var red = box("red");
        var named = red.copy();
        named.set(DataComponents.CUSTOM_NAME, Component.literal("return here"));
        var stacked = red.copyWithCount(2);
        stacked.set(DataComponents.MAX_STACK_SIZE, 16);
        var accepts = new StoredContainer(only("red_shulker_box"), List.of(named, stacked), 1);
        var refuses = new StoredContainer(only("stone"), List.of(red), 1);
        assertEquals(ItemIdentity.of(named), ProjectionPreparation.findEmptyBox(stock(red, stacked, named),
                List.of(accepts, refuses), Rule.CategoryMembership.NONE));
    }

    @Test void keepsOriginalOrderIfNoRuleMatchesAndSkipsNonBoxes() {
        var red = box("red");
        var blue = box("blue");
        var source = new StoredContainer(only("stone"), List.of(red, blue), 1);
        assertEquals(ItemIdentity.of(red), ProjectionPreparation.findEmptyBox(stock(new ItemStack(Items.STONE), red, blue),
                List.of(source), Rule.CategoryMembership.NONE));
    }

    @Test void physicalModeSkipsAnUnsafeBoxEvenIfItIsFirstInStock() {
        var opaque = box("red");
        opaque.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        var usable = box("blue");
        usable.set(DataComponents.CUSTOM_NAME, Component.literal("named box"));
        var stock = stock(opaque, usable);
        assertEquals(ItemIdentity.of(usable), ProjectionPreparation.findEmptyBox(stock, List.of(), Rule.CategoryMembership.NONE, true));
        assertEquals(ItemIdentity.of(opaque), ProjectionPreparation.findEmptyBox(stock, List.of(), Rule.CategoryMembership.NONE, false));
    }
}
