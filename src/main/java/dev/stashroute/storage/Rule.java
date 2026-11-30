package dev.stashroute.storage;

import java.util.Objects;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** Deposit policy only; never filters the stored inventory snapshot. */
public record Rule(Mode mode, Set<Identifier> ids, int maxStackSize) {
    public enum Mode { WHITELIST, BLACKLIST, STACK_SIZE, CATEGORY }

    /** Membership in the active client's creative categories, keyed by item type rather than stack data. */
    @FunctionalInterface
    public interface CategoryMembership {
        CategoryMembership NONE = (category, item) -> false;
        boolean contains(Identifier category, Identifier item);
    }

    public Rule {
        Objects.requireNonNull(mode, "mode");
        ids = Set.copyOf(ids);
        if (mode == Mode.STACK_SIZE && maxStackSize <= 0) {
            throw new IllegalArgumentException("Maximum stack size must be positive");
        }
    }

    public boolean accepts(ItemStack stack) {
        return accepts(stack, CategoryMembership.NONE);
    }

    public boolean accepts(ItemStack stack, CategoryMembership categories) {
        if (stack.isEmpty()) {
            return false;
        }
        Identifier item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return switch (mode) {
            case WHITELIST -> ids.contains(item);
            case BLACKLIST -> !ids.contains(item);
            case STACK_SIZE -> maxStackSize == stack.getMaxStackSize();
            case CATEGORY -> ids.stream().anyMatch(category -> categories.contains(category, item));
        };
    }
}
