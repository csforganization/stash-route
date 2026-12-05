package dev.stashroute.transfer;

import net.minecraft.util.context.ContextMap;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;

final class CraftDisplayFixture {
    private CraftDisplayFixture() {}
    static ContextMap emptyContext() { return ContextMap.builder().buildAndValidate(SlotDisplayContext.CONTEXT); }
}
