package dev.stashroute.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.screens.Screen;

/** Client GUI ownership changed in 26.2. */
public final class ClientUi {
    private ClientUi() {}

    public static Screen screen(Minecraft client) { return client.gui.screen(); }
    public static void setScreen(Minecraft client, Screen screen) { client.gui.setScreen(screen); }
    public static boolean hudHidden(Minecraft client) { return client.gui.hud.isHidden(); }
    public static ToastManager toastManager(Minecraft client) { return client.gui.toastManager(); }
}
