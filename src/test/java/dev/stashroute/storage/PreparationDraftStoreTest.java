package dev.stashroute.storage;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.panel.ProjectionRequest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class PreparationDraftStoreTest {
    private static final StorageScope OVERWORLD = new StorageScope("server:example.test:25565",
            Identifier.withDefaultNamespace("overworld"));
    private static final StorageScope NETHER = new StorageScope(OVERWORLD.world(), Identifier.withDefaultNamespace("the_nether"));
    private static final StorageScope OTHER_WORLD = new StorageScope("save:/disposable", OVERWORLD.dimension());
    @TempDir Path directory;

    @BeforeAll static void bootstrap() { VanillaTestBootstrap.initialize(); }

    private static RegistryAccess registries() {
        return RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    @Test
    void roundTripsOrderedComponentExactTargetsAndLongAmountsInExactScopes() throws IOException {
        var store = new PreparationDraftStore(directory);
        var draft = store.open(OVERWORLD, registries());
        assertEquals(new ProjectionRequest("", Map.of(), false, false), draft.request());
        assertFalse(draft.readOnly());
        var first = new ItemStack(Items.DIAMOND, 5);
        var second = new ItemStack(Items.DIAMOND, 2);
        second.set(DataComponents.CUSTOM_NAME, Component.literal("Named for preparation"));
        var targets = new LinkedHashMap<ItemIdentity, Long>();
        targets.put(ItemIdentity.of(second), 128L);
        targets.put(ItemIdentity.of(first), (long) Integer.MAX_VALUE + 12);
        var wanted = new ProjectionRequest("Two equivalent item IDs, distinct stacks", targets, true, true, "region-test-id");
        assertTrue(draft.save(wanted));
        second.set(DataComponents.CUSTOM_NAME, Component.literal("Unrelated mutation"));
        targets.clear();

        var reloaded = new PreparationDraftStore(directory).open(OVERWORLD, registries());
        assertFalse(reloaded.readOnly());
        assertEquals(wanted, reloaded.request());
        assertEquals("region-test-id", reloaded.request().warehouseId());
        assertEquals(List.copyOf(wanted.targets().keySet()), List.copyOf(reloaded.request().targets().keySet()));
        var firstKey = reloaded.request().targets().keySet().iterator().next();
        assertEquals(1, firstKey.stack().getCount());
        assertEquals(Component.literal("Named for preparation"), firstKey.stack().get(DataComponents.CUSTOM_NAME));
        firstKey.stack().remove(DataComponents.CUSTOM_NAME);
        assertEquals(Component.literal("Named for preparation"), firstKey.stack().get(DataComponents.CUSTOM_NAME));
        assertThrows(UnsupportedOperationException.class, reloaded.request().targets()::clear);

        var nether = store.open(NETHER, registries());
        var otherWorld = store.open(OTHER_WORLD, registries());
        assertTrue(nether.request().targets().isEmpty());
        assertTrue(otherWorld.request().targets().isEmpty());
        assertTrue(nether.save(new ProjectionRequest("Nether", Map.of(ItemIdentity.of(first), 1L), false, false)));
        assertEquals("Nether", store.open(NETHER, registries()).request().name());
        assertEquals(wanted, store.open(OVERWORLD, registries()).request());
        assertTrue(store.open(OTHER_WORLD, registries()).request().targets().isEmpty());
        try (var files = Files.list(directory)) {
            assertEquals(2, files.count());
        }
    }

    @Test
    void explicitlySavedEmptyDraftSurvivesReopenAndDoesNotMutatePriorRequest() throws IOException {
        var store = new PreparationDraftStore(directory);
        var draft = store.open(OVERWORLD, registries());
        assertTrue(draft.save(request("Before")));
        var running = draft.request();
        var empty = new ProjectionRequest("Empty intentionally", Map.of(), true, false);
        assertTrue(draft.save(empty));
        assertEquals(empty, store.open(OVERWORLD, registries()).request());
        assertEquals("Before", running.name());
        assertEquals(10L, running.targets().values().iterator().next());
        assertNoTemporaryFiles();
    }

    @Test
    void damagedOrFutureFormatBytesArePreserved() throws IOException {
        var store = new PreparationDraftStore(directory);
        assertTrue(store.open(OVERWORLD, registries()).save(request("Original")));
        var original = file();
        var root = NbtIo.readCompressed(original, NbtAccounter.create(1024 * 1024));
        root.putInt("format", Integer.MAX_VALUE);
        NbtIo.writeCompressed(root, original);
        assertProtected(store, original);
        Files.write(original, new byte[] {1, 2, 3, 4});
        assertProtected(store, original);
    }

    @Test
    void scopeHeaderMustMatchAndUnexpectedConcurrentChangesAreNotOverwritten() throws IOException {
        var store = new PreparationDraftStore(directory);
        var first = store.open(OVERWORLD, registries());
        var second = store.open(OVERWORLD, registries());
        assertTrue(first.save(request("First writer")));
        assertFalse(second.save(request("Stale writer")));
        assertTrue(second.readOnly());
        assertEquals("First writer", store.open(OVERWORLD, registries()).request().name());
        var original = file();
        var root = NbtIo.readCompressed(original, NbtAccounter.create(1024 * 1024));
        var scope = (net.minecraft.nbt.CompoundTag) root.get("scope");
        scope.putString("world", "server:another.example.test:25565");
        NbtIo.writeCompressed(root, original);
        assertProtected(store, original);
    }

    @Test
    void validationFailureKeepsLastDiskAndMemorySnapshotWithoutLeavingTemporaryFile() throws IOException {
        var store = new PreparationDraftStore(directory);
        var draft = store.open(OVERWORLD, registries());
        var original = request("Before");
        assertTrue(draft.save(original));
        Path path = file();
        var bytes = Files.readAllBytes(path);
        var huge = new ProjectionRequest("Overflow", Map.of(ItemIdentity.of(new ItemStack(Items.DIAMOND)), Long.MAX_VALUE,
                ItemIdentity.of(new ItemStack(Items.EMERALD)), 1L), false, false);
        assertFalse(draft.save(huge));
        assertFalse(draft.save(new ProjectionRequest("x".repeat(257), Map.of(), false, false)));
        assertFalse(draft.readOnly());
        assertEquals(original, draft.request());
        assertEquals(original, store.open(OVERWORLD, registries()).request());
        assertArrayEquals(bytes, Files.readAllBytes(path));
        assertNoTemporaryFiles();
    }

    private static ProjectionRequest request(String name) {
        return new ProjectionRequest(name, Map.of(ItemIdentity.of(new ItemStack(Items.DIAMOND)), 10L), false, true);
    }

    private void assertProtected(PreparationDraftStore store, Path path) throws IOException {
        byte[] bytes = Files.readAllBytes(path);
        var loaded = store.open(OVERWORLD, registries());
        assertTrue(loaded.readOnly());
        assertTrue(loaded.request().targets().isEmpty());
        assertFalse(loaded.save(request("Cannot replace bytes")));
        assertArrayEquals(bytes, Files.readAllBytes(path));
        assertNoTemporaryFiles();
    }

    private Path file() throws IOException {
        try (var files = Files.list(directory)) {
            return files.filter(path -> path.getFileName().toString().matches("[0-9a-f]{64}\\.draft\\.nbt"))
                    .findFirst().orElseThrow();
        }
    }

    private void assertNoTemporaryFiles() throws IOException {
        try (var files = Files.list(directory)) {
            assertTrue(files.allMatch(path -> path.getFileName().toString().endsWith(".draft.nbt")));
        }
    }
}
