package dev.stashroute.compat;

import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;

/** Bind the marker snapshot to Fabric's end-of-extraction callback. */
public final class MarkerExtraction {
    private MarkerExtraction() {}

    public static void onEnd(Consumer<LevelExtractionContext> extract) {
        LevelExtractionEvents.END_EXTRACTION.register(extract::accept);
    }
}
