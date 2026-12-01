package dev.stashroute.panel;

import dev.stashroute.panel.TransferOrder.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import static dev.stashroute.panel.PanelText.text;

/** Separate selection policies and labels for the warehouse's transfer modes. */
enum TransferMode {
    NORMAL, PACK, UNPACK;

    boolean portable() { return this != NORMAL; }

    boolean acceptsOrder(Direction direction, Item item) {
        return switch (this) {
            case NORMAL -> true;
            case PACK -> direction == Direction.WITHDRAW && item.canFitInsideContainerItems();
            case UNPACK -> false;
        };
    }

    boolean acceptsBox(ItemStack stack) { return portable() && PackRequest.isBox(stack); }

    Component label() {
        return switch (this) {
            case NORMAL -> text("mode_normal");
            case PACK -> text("mode_pack");
            case UNPACK -> text("mode_unpack");
        };
    }

    Component menuLabel() { return text("mode_menu", label()); }

    static Component menuTitle() { return text("mode_title"); }

    static Component unsupported() {
        return text("mode_unsupported");
    }

    Component clearLabel() {
        return portable() ? text("clear_selection") : text("clear");
    }

    Component startLabel() {
        return switch (this) {
            case NORMAL -> text("start");
            case PACK -> text("start_pack");
            case UNPACK -> text("start_unpack");
        };
    }

    Component hint() {
        return switch (this) {
            case NORMAL -> text("hint");
            case PACK -> text("pack_hint");
            case UNPACK -> text("unpack_hint");
        };
    }
}
