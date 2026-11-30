package dev.stashroute.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractContainerScreen.class)
public interface ContainerScreenLayoutAccessor {
    @Accessor("leftPos") int stashroute$left();
    @Accessor("topPos") int stashroute$top();
    @Accessor("imageWidth") int stashroute$width();
    @Accessor("inventoryLabelY") int stashroute$playerLabelY();
}
