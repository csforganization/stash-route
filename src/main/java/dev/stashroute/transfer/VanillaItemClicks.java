package dev.stashroute.transfer;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Predict only the vanilla behavior inherited by the item's actual class, regardless of registry namespace. */
final class VanillaItemClicks {
    private record Hooks(boolean pickup, boolean crafted, boolean craftPostProcess) {}

    private static final ClassValue<Hooks> HOOKS = new ClassValue<>() {
        @Override protected Hooks computeValue(Class<?> type) {
            try {
                boolean pickup = type.getMethod("overrideStackedOnOther", ItemStack.class, Slot.class,
                        ClickAction.class, Player.class).getDeclaringClass() == Item.class
                        && type.getMethod("overrideOtherStackedOnMe", ItemStack.class, ItemStack.class, Slot.class,
                        ClickAction.class, Player.class, SlotAccess.class).getDeclaringClass() == Item.class;
                boolean postProcess = type.getMethod("onCraftedPostProcess", ItemStack.class, Level.class)
                        .getDeclaringClass() == Item.class;
                boolean crafted = type.getMethod("onCraftedBy", ItemStack.class, Player.class)
                        .getDeclaringClass() == Item.class;
                return new Hooks(pickup, crafted, postProcess);
            } catch (ReflectiveOperationException | LinkageError | SecurityException unsupported) {
                return new Hooks(false, false, false);
            }
        }
    };

    private VanillaItemClicks() {}

    static boolean pickup(ItemStack stack) {
        return !stack.has(DataComponents.BUNDLE_CONTENTS) && HOOKS.get(stack.getItem().getClass()).pickup();
    }

    static boolean craftPickup(ItemStack stack) {
        return pickup(stack) && HOOKS.get(stack.getItem().getClass()).crafted();
    }

    static boolean craftQuickMove(ItemStack stack) {
        var hooks = HOOKS.get(stack.getItem().getClass());
        return hooks.crafted() && hooks.craftPostProcess();
    }
}
