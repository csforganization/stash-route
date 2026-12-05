package dev.stashroute.compat;

import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;

/** Fabric API for 26.1 publishes extraction and draw events on the same class. */
public final class MarkerExtraction {
    private MarkerExtraction() {}

    public static void onEnd(Consumer<LevelExtractionContext> extract) {
        LevelRenderEvents.END_EXTRACTION.register(extract::accept);
    }
}
