package dev.stashroute.transfer;

import dev.stashroute.compat.ClientUi;
import dev.stashroute.storage.StackEquivalence;
import dev.stashroute.storage.ContainerKey;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Owns one actual vanilla screen/menu, with a separate raw-server snapshot of every slot. */
final class TransferMenu {
    static final int PLAYER_SLOTS = 36;
    final AbstractContainerMenu menu;
    final Screen screen;
    final int storageSlots;
    final int[] playerSlots;
    final ItemStack[] items;
    int state;
    ItemStack cursor;
    boolean inputSent;

    private TransferMenu(AbstractContainerMenu menu, Screen screen, int storageSlots, int[] playerSlots,
                         int state, List<ItemStack> rawItems, ItemStack rawCarried) {
        this.menu = menu;
        this.screen = screen;
        this.storageSlots = storageSlots;
        this.playerSlots = playerSlots;
        this.items = new ItemStack[rawItems.size()];
        install(state, rawItems, rawCarried);
    }

    static TransferMenu bind(Minecraft client, LocalPlayer player, ContainerKey key,
                             int state, List<ItemStack> rawItems, ItemStack rawCarried) {
        var menu = player.containerMenu;
        var screen = ClientUi.screen(client);
        if (!(screen instanceof AbstractContainerScreen<?> containerScreen) || containerScreen.getMenu() != menu
                || menu == player.inventoryMenu || !(menu instanceof ChestMenu || menu instanceof ShulkerBoxMenu)
                || !rawCarried.isEmpty() || !contentApplied(menu, state, rawItems, rawCarried)) {
            return null;
        }
        int storageSize = key.second() == null ? 27 : 54;
        if (menu.slots.size() != storageSize + PLAYER_SLOTS) return null;
        var inventory = player.getInventory();
        var storage = menu.getSlot(0).container;
        if (inventory == storage) return null;
        int[] playerMapping = new int[PLAYER_SLOTS];
        Arrays.fill(playerMapping, -1);
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot slot = menu.getSlot(i);
            int localIndex = slot.getContainerSlot();
            if (i < storageSize) {
                if (slot.container != storage || localIndex != i) return null;
            } else {
                if (slot.container != inventory || localIndex < 0 || localIndex >= PLAYER_SLOTS
                        || playerMapping[localIndex] != -1) return null;
                playerMapping[localIndex] = i;
            }
        }
        return new TransferMenu(menu, screen, storageSize, playerMapping, state, rawItems, rawCarried);
    }

    boolean owns(Minecraft client, LocalPlayer player) {
        return player.containerMenu == menu && ClientUi.screen(client) == screen;
    }

    boolean matchesLive() {
        return menu.getStateId() == state && contentsMatch();
    }

    /** A duplicate opening sync can advance the revision, never the transfer. */
    boolean refreshOpening(int revision) {
        if (inputSent || revision != menu.getStateId()
                || (revision != state && revision != ((state + 1) & ClickConfirmation.STATE_MASK))
                || !contentsMatch()) return false;
        state = revision;
        return true;
    }

    private boolean contentsMatch() {
        if (!StackEquivalence.matches(cursor, menu.getCarried()) || menu.slots.size() != items.length) return false;
        for (int i = 0; i < items.length; i++) {
            if (!StackEquivalence.matches(items[i], menu.getSlot(i).getItem())) return false;
        }
        return true;
    }

    static boolean contentApplied(AbstractContainerMenu menu, int state, List<ItemStack> raw, ItemStack carried) {
        if (!ClickConfirmation.validState(state) || state != menu.getStateId() || raw.size() != menu.slots.size()
                || !StackEquivalence.matches(carried, menu.getCarried())) return false;
        for (int i = 0; i < raw.size(); i++) {
            if (!StackEquivalence.matches(raw.get(i), menu.getSlot(i).getItem())) return false;
        }
        return true;
    }

    boolean unchangedExcept(java.util.function.IntPredicate changed, List<ItemStack> raw) {
        if (raw.size() != items.length) return false;
        for (int i = 0; i < items.length; i++) {
            if (!changed.test(i) && !StackEquivalence.matches(items[i], raw.get(i))) return false;
        }
        return true;
    }

    void install(int state, List<ItemStack> raw, ItemStack carried) {
        for (int i = 0; i < items.length; i++) items[i] = raw.get(i).copy();
        this.cursor = carried.copy();
        this.state = state;
    }
}
