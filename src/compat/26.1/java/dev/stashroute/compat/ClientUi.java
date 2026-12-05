package dev.stashroute.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.screens.Screen;

/** In 26.1 the client owns its active screen and toast manager directly. */
public final class ClientUi {
    private ClientUi() {}

    public static Screen screen(Minecraft client) { return client.screen; }
    public static void setScreen(Minecraft client, Screen screen) { client.setScreen(screen); }
    public static boolean hudHidden(Minecraft client) { return client.options.hideGui; }
    public static ToastManager toastManager(Minecraft client) { return client.getToastManager(); }
}
