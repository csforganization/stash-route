package dev.stashroute.transfer;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.panel.ProjectionRequest;
import dev.stashroute.storage.VanillaTestBootstrap;
import dev.stashroute.transfer.TransferController.Reason;
import java.util.Map;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;

final class ProjectionPreparationTest {
    @BeforeAll static void bootstrap() { VanillaTestBootstrap.initialize(); }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void refusesStartWithoutQuickShulkerBeforeTouchingSession(boolean craft) {
        assertFalse(PortableShulker.installed(), "The test JVM must not load Quick Shulker");
        var controller = new ProjectionPreparation(null, null, null, null,
                () -> fail("The dependency check must precede warehouse resolution"),
                () -> fail("Refused preparation must not consult the open fence"));
        var job = new ProjectionRequest("Materials", Map.of(ItemIdentity.of(Items.STONE.getDefaultInstance()), 8L), false, craft);

        assertEquals(Reason.QUICK_SHULKER_REQUIRED, controller.start(job));
        assertFalse(controller.active());
        assertNull(controller.takeResult());
    }
}
