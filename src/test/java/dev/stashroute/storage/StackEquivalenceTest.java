package dev.stashroute.storage;

import com.mojang.serialization.Codec;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StackEquivalenceTest {
    // Like Cookery's handler wrapper: persistent contents, but Object identity equality.
    private static final class Contents {
        final int itemCount;
        Contents(int itemCount) { this.itemCount = itemCount; }
    }

    @BeforeAll static void boot() { VanillaTestBootstrap.initialize(); }

    @Test void separatelyDecodedPayloadsCompareByExactContent() {
        var type = DataComponentType.<Contents>builder().persistent(Codec.INT.xmap(Contents::new, c -> c.itemCount)).build();
        var a = new ItemStack(Items.STONE);
        var b = a.copy();
        a.set(type, new Contents(3));
        b.set(type, new Contents(3));
        assertFalse(ItemStack.isSameItemSameComponents(a, b));
        assertTrue(StackEquivalence.sameWithEncodedComponent(a, b, type, NbtOps.INSTANCE));
        b.set(type, new Contents(4));
        assertFalse(StackEquivalence.sameWithEncodedComponent(a, b, type, NbtOps.INSTANCE));
        b.remove(type);
        assertFalse(StackEquivalence.sameWithEncodedComponent(a, b, type, NbtOps.INSTANCE));
        b.set(type, new Contents(3));
        b.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("other"));
        assertFalse(StackEquivalence.sameWithEncodedComponent(a, b, type, NbtOps.INSTANCE));
    }
}
