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
            case NORMAL -> text("mode_normal", "Normal", "普通");
            case PACK -> text("mode_pack", "Pack", "装盒");
            case UNPACK -> text("mode_unpack", "Unpack", "拆盒");
        };
    }

    Component menuLabel() { return text("mode_menu", "Mode: %s", "模式：%s", label()); }

    static Component menuTitle() { return text("mode_title", "Transfer mode", "存取模式"); }

    static Component unsupported() {
        return text("mode_unsupported", "Quick Shulker is not available on this server.", "此服务器不支持 Quick Shulker。");
    }

    Component clearLabel() {
        return portable() ? text("clear_selection", "Clear selection", "清空选择") : text("clear", "Clear queue", "清空列表");
    }

    Component startLabel() {
        return switch (this) {
            case NORMAL -> text("start", "Start transfers", "开始存取");
            case PACK -> text("start_pack", "Start packing", "开始装盒");
            case UNPACK -> text("start_unpack", "Start unpacking", "开始拆盒");
        };
    }

    Component hint() {
        return switch (this) {
            case NORMAL -> text("hint", "Click: amount · Shift-click/drag: all · Esc: back",
                    "点击选数量 · Shift 点击/拖动选全部 · Esc 返回");
            case PACK -> text("pack_hint", "Choose stock and inventory shulkers · Shift-click/drag: all stock",
                    "选择仓库物品和背包中的潜影盒 · Shift 点击/拖动选全部库存");
            case UNPACK -> text("unpack_hint", "Select inventory shulkers to deposit all their contents.",
                    "选择背包中的潜影盒，将其中全部物品存入仓库。");
        };
    }
}
