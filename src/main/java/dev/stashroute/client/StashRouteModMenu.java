package dev.stashroute.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/** Optional entrypoint, instantiated only by Mod Menu. */
public final class StashRouteModMenu implements ModMenuApi {
    @Override public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return StashRouteConfigScreen::new;
    }
}
