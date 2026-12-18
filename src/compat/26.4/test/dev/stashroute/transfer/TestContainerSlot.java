package dev.stashroute.transfer;

import net.minecraft.world.Container;
import net.minecraft.world.inventory.Slot;

class TestContainerSlot extends Slot {
    TestContainerSlot(Container container, int index) {
        super(container, index, 0, 0, Section.CONTAINER);
    }
}
