package dev.stashroute.transfer;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

public enum CraftStation {
    TABLE, STONECUTTER;

    Item item() {
        return this == TABLE ? Items.CRAFTING_TABLE : Items.STONECUTTER;
    }

    TransferController.Reason missing() {
        return this == TABLE ? TransferController.Reason.CRAFT_TABLE_REQUIRED
                : TransferController.Reason.STONECUTTER_REQUIRED;
    }
}
