package dev.stashroute.panel;

import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PackRequestTest {
    @BeforeAll
    static void bootstrap() {
        VanillaTestBootstrap.initialize();
    }

    @Test
    void onlySingleVanillaShulkerBoxesAreSelectable() {
        assertTrue(PackRequest.isBox(new ItemStack(Items.SHULKER_BOX)));
        assertTrue(PackRequest.isBox(dyedBox("red")));
        assertFalse(PackRequest.isBox(new ItemStack(Items.SHULKER_BOX, 2)));
        assertFalse(PackRequest.isBox(new ItemStack(Items.BUNDLE)));
        assertFalse(PackRequest.isBox(new ItemStack(Items.CHEST)));
        assertFalse(PackRequest.isBox(ItemStack.EMPTY));
    }

    private static ItemStack dyedBox(String color) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(Identifier.withDefaultNamespace(color + "_shulker_box"))
                .orElseThrow());
    }

    @Test
    void modesDisallowMixingPortableAndNormalOrders() {
        var withdraw = TransferOrder.Direction.WITHDRAW;
        var deposit = TransferOrder.Direction.DEPOSIT;
        var shulker = dyedBox("blue");
        assertTrue(TransferMode.NORMAL.acceptsOrder(deposit, Items.DIAMOND));
        assertTrue(TransferMode.NORMAL.acceptsOrder(withdraw, Items.SHULKER_BOX));
        assertFalse(TransferMode.NORMAL.acceptsBox(shulker));
        assertTrue(TransferMode.PACK.acceptsOrder(withdraw, Items.DIAMOND));
        assertFalse(TransferMode.PACK.acceptsOrder(withdraw, Items.SHULKER_BOX));
        assertFalse(TransferMode.PACK.acceptsOrder(deposit, Items.DIAMOND));
        assertTrue(TransferMode.PACK.acceptsBox(shulker));
        assertFalse(TransferMode.UNPACK.acceptsOrder(withdraw, Items.DIAMOND));
        assertFalse(TransferMode.UNPACK.acceptsOrder(deposit, Items.DIAMOND));
        assertTrue(TransferMode.UNPACK.acceptsBox(shulker));
    }

    @Test
    void requestSnapshotsOrderListAndBoxStackComponents() {
        ItemStack source = new ItemStack(Items.SHULKER_BOX);
        source.set(DataComponents.CUSTOM_NAME, Component.literal("Original"));
        var orders = new ArrayList<>(List.of(new TransferOrder(TransferOrder.Direction.WITHDRAW, -1,
                new ItemStack(Items.DIAMOND), 5)));
        var boxes = new ArrayList<>(List.of(new PackRequest.Box(7, source)));
        var request = new PackRequest(true, orders, boxes);

        source.setCount(0);
        orders.clear();
        boxes.clear();
        request.boxes().getFirst().expected().remove(DataComponents.CUSTOM_NAME);

        assertTrue(request.intoBox());
        assertEquals(5, request.orders().getFirst().amount());
        assertEquals(7, request.boxes().getFirst().slot());
        assertEquals(Component.literal("Original"), request.boxes().getFirst().expected().get(DataComponents.CUSTOM_NAME));
        assertTrue(PackRequest.isBox(request.boxes().getFirst().expected()));
        assertThrows(UnsupportedOperationException.class, request.orders()::clear);
        assertThrows(UnsupportedOperationException.class, request.boxes()::clear);
    }
}
