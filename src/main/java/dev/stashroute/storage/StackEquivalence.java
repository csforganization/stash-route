package dev.stashroute.storage;

import com.mojang.serialization.DynamicOps;
import java.util.Objects;
import java.util.function.Supplier;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;

/** Exact comparisons across packet/cache copies, including Cookery's identity-based bag contents. */
public final class StackEquivalence {
    private static final Identifier BAG = Identifier.fromNamespaceAndPath("kaleidoscope_cookery", "transmutation_lunch_bag");
    private static final Identifier CONTENTS = Identifier.fromNamespaceAndPath("kaleidoscope_cookery", "transmutation_lunch_bag_items");
    private static Supplier<RegistryAccess> registries = () -> null;

    private StackEquivalence() {}

    /** Installed by the client entrypoint; the codec of a bag can contain registry-backed item components. */
    public static void useRegistries(Supplier<RegistryAccess> lookup) { registries = Objects.requireNonNull(lookup); }

    public static boolean matches(ItemStack a, ItemStack b) {
        return a.isEmpty() ? b.isEmpty() : !b.isEmpty() && a.getCount() == b.getCount() && sameItem(a, b);
    }

    public static boolean sameItem(ItemStack a, ItemStack b) {
        if (a.isEmpty() || b.isEmpty() || !ItemStack.isSameItem(a, b)) return false;
        if (ItemStack.isSameItemSameComponents(a, b)) return true;
        var type = bagContents(a);
        if (type == null) return false;
        var access = registries.get();
        return access != null && sameWithEncodedComponent(a, b, type, RegistryOps.create(NbtOps.INSTANCE, access));
    }

    public static int hash(ItemStack stack) {
        // Same-item comparison still checks every component. For this unstackable item, keep a
        // stable type hash even if a packet decoded its component to a different Java object.
        if (bagContents(stack) != null) return BAG.hashCode();
        return ItemStack.hashItemAndComponents(stack);
    }

    private static DataComponentType<?> bagContents(ItemStack stack) {
        if (!BAG.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) return null;
        return BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(CONTENTS).orElse(null);
    }

    static <T> boolean sameWithEncodedComponent(ItemStack a, ItemStack b, DataComponentType<T> type, DynamicOps<Tag> ops) {
        if (a.isEmpty() || b.isEmpty() || !ItemStack.isSameItem(a, b)) return false;
        T left = a.get(type), right = b.get(type);
        if ((left == null) != (right == null)) return false;
        for (var component : a.getComponents().keySet()) {
            if (component != type && !Objects.equals(a.get(component), b.get(component))) return false;
        }
        if (!a.getComponents().keySet().equals(b.getComponents().keySet())) return false;
        if (left == right) return true;
        if (type.codec() == null) return false;
        try {
            var encoded = type.codec().encodeStart(ops, left).result();
            return encoded.isPresent() && encoded.equals(type.codec().encodeStart(ops, right).result());
        } catch (RuntimeException badComponent) {
            return false;
        }
    }
}
