package dev.stashroute.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounterException;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class WarehouseStoreTest {
    private static final Identifier OVERWORLD = Identifier.withDefaultNamespace("overworld");
    private static final Identifier CHEST = Identifier.withDefaultNamespace("chest");
    private static final Rule ALL = new Rule(Rule.Mode.BLACKLIST, Set.of(), 0);
    @TempDir Path directory;

    @BeforeAll
    static void bootstrap() {
        VanillaTestBootstrap.initialize();
    }

    @Test
    void roundTripsUnknownAndEmptyAndRegistryAwareComponentsInSeparateScopes() {
        var scope = new StorageScope("server:example.test:25565", OVERWORLD);
        var otherDimension = new StorageScope(scope.world(), Identifier.withDefaultNamespace("the_nether"));
        var otherWorld = new StorageScope("save:example.test:25565", OVERWORLD);
        var store = new WarehouseStore(directory);
        var bucket = store.open(scope, RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        var unknown = keyAt(0);
        var empty = keyAt(1);
        var named = keyAt(2);
        bucket.classify(unknown, ALL);
        bucket.classify(empty, ALL);
        bucket.classify(named, ALL);
        bucket.saveSnapshot(empty, slots(ItemStack.EMPTY));
        var stack = new ItemStack(Items.DIAMOND, 9);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Kept on disk"));
        bucket.saveSnapshot(named, slots(stack));
        bucket.putRegion(new Region("a", "Warehouse", -16, 8, 10, -4));
        bucket.flush();
        var restarted = new WarehouseStore(directory);
        var loaded = restarted.open(scope, RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        assertFalse(loaded.entries().get(unknown).scanned());
        assertNull(loaded.entries().get(unknown).slots());
        assertTrue(loaded.entries().get(empty).scanned());
        assertTrue(loaded.entries().get(empty).slots().stream().allMatch(ItemStack::isEmpty));
        assertTrue(ItemStack.matches(stack, loaded.entries().get(named).slots().getFirst()));
        assertTrue(loaded.entries().get(named).scannedAtMillis() > 0);
        assertEquals(bucket.regions(), loaded.regions());
        assertTrue(restarted.open(otherDimension, RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)).entries().isEmpty());
        assertTrue(restarted.open(otherWorld, RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)).regions().isEmpty());
    }

    @Test
    void roundTripsStableCategoryIdsAlongsideLegacyModes() {
        var scope = new StorageScope("server:categories.test:25565", OVERWORLD);
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var store = new WarehouseStore(directory);
        var bucket = store.open(scope, registries);
        var categories = new Rule(Rule.Mode.CATEGORY, Set.of(Identifier.withDefaultNamespace("combat"),
                Identifier.fromNamespaceAndPath("ubesdelight", "ubesdelight")), 0);
        var stackLimit = new Rule(Rule.Mode.STACK_SIZE, Set.of(), 16);
        bucket.classify(keyAt(0), categories);
        bucket.classify(keyAt(1), ALL);
        bucket.classify(keyAt(2), stackLimit);
        bucket.saveSnapshot(keyAt(0), slots(new ItemStack(Items.DIAMOND, 7)));
        bucket.flush();
        var restored = store.open(scope, registries);
        assertEquals(categories, restored.entries().get(keyAt(0)).rule());
        assertEquals(7, restored.entries().get(keyAt(0)).slots().getFirst().getCount());
        assertEquals(ALL, restored.entries().get(keyAt(1)).rule());
        assertEquals(stackLimit, restored.entries().get(keyAt(2)).rule());
    }

    @Test
    void hidesUnconfirmedPairAndRetiresOnlyObsoleteBarrelIdentities() {
        var id = Identifier.withDefaultNamespace("barrel");
        var scope = new StorageScope("server:example.test:25565", OVERWORLD);
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var store = new WarehouseStore(directory);
        var bucket = store.open(scope, registries);
        var left = new ContainerKey(BlockPos.ZERO, null, id);
        var pair = new ContainerKey(BlockPos.ZERO, BlockPos.ZERO.east(), id);
        var unrelated = new ContainerKey(BlockPos.ZERO.above(), null, id);
        for (var key : List.of(left, pair, unrelated)) bucket.classify(key, ALL);
        bucket.saveSnapshot(pair, Collections.nCopies(54, ItemStack.EMPTY));
        bucket.flush();
        var restored = store.open(scope, registries);
        assertNull(restored.entry(pair));
        restored.observeLargeBarrelRule(CarpetLargeBarrel.State.RECOVERED, key -> fail("recovery cannot delete records"));
        assertEquals(Set.of(pair, unrelated), restored.entries().keySet());
        assertEquals(54, restored.entry(pair).slots().size());
        restored.saveSnapshot(pair, Collections.nCopies(54, ItemStack.EMPTY), 42);
        restored.flush();
        var reopened = store.open(scope, registries);
        assertEquals(Set.of(left, unrelated), reopened.entries().keySet());
        assertTrue(reopened.hasStoredPair(pair));
        reopened.observeLargeBarrelRule(CarpetLargeBarrel.State.RECOVERED, key -> fail("recovery cannot delete records"));
        assertEquals(42L, reopened.entry(pair).scannedAtMillis());
        restored.observeLargeBarrelRule(CarpetLargeBarrel.State.DISABLED, key -> fail("disabling needs no loaded chunks"));
        assertEquals(Set.of(left, unrelated), restored.entries().keySet());
        restored.observeLargeBarrelRule(CarpetLargeBarrel.State.ENABLED, left::equals);
        assertEquals(Set.of(unrelated), restored.entries().keySet());
    }

    @Test
    void defensiveCopiesPreventAliasingAndSnapshotCannotClassify() {
        var bucket = new WarehouseStore(directory).open(new StorageScope("local", OVERWORLD),
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        var key = keyAt(3);
        var diamonds = new ItemStack(Items.DIAMOND, 5);
        bucket.saveSnapshot(key, slots(diamonds));
        assertTrue(bucket.entries().isEmpty());
        bucket.classify(key, ALL);
        bucket.saveSnapshot(key, slots(diamonds));
        var entries = bucket.entries();
        assertThrows(UnsupportedOperationException.class, entries::clear);
        entries.get(key).slots().getFirst().setCount(1);
        diamonds.setCount(2);
        var replacement = new Rule(Rule.Mode.WHITELIST, Set.of(Identifier.withDefaultNamespace("diamond")), 0);
        bucket.classify(key, replacement);
        assertEquals(replacement, bucket.entries().get(key).rule());
        assertEquals(5, bucket.entries().get(key).slots().getFirst().getCount());
        bucket.unclassify(key);
        assertFalse(bucket.entries().containsKey(key));
        assertTrue(entries.containsKey(key));
    }

    @Test
    void chunkCandidatesIncludeEitherHalfAcrossNegativeBoundariesWithoutDuplicates() {
        var scope = new StorageScope("local", OVERWORLD);
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var store = new WarehouseStore(directory);
        var bucket = store.open(scope, registries);
        var west = new BlockPos(-17, 64, -15);
        var north = new BlockPos(-15, 64, -17);
        var acrossX = new ContainerKey(west, west.east(), CHEST);
        var acrossZ = new ContainerKey(north, north.south(), CHEST);
        bucket.classify(acrossX, ALL);
        bucket.classify(acrossZ, ALL);
        bucket.classify(keyAt(48), ALL);

        // Check the first-half chunks separately from the chunk containing both second halves.
        assertEquals(Set.of(acrossX), bucket.keysInChunksCovering(-17, -16, -17, -16));
        assertEquals(Set.of(acrossZ), bucket.keysInChunksCovering(-16, -17, -16, -17));
        assertEquals(Set.of(acrossX, acrossZ), bucket.keysInChunksCovering(-16, -16, -16, -16));
        assertEquals(Set.of(acrossX, acrossZ), bucket.keysInChunksCovering(-17, -17, -16, -16));
        assertEquals(Set.of(acrossX, acrossZ, keyAt(48)), bucket.keysInChunksCovering(
                Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE));
        assertEquals(Set.of(acrossX, acrossZ), bucket.keysInChunksCovering(Integer.MIN_VALUE, Integer.MIN_VALUE, -1, -1));

        bucket.flush();
        var loaded = store.open(scope, registries);
        var candidates = loaded.keysInChunksCovering(-17, -17, -16, -16);
        assertEquals(Set.of(acrossX, acrossZ), candidates);
        loaded.unclassify(acrossX);
        assertTrue(loaded.keysInChunksCovering(-17, -16, -17, -16).isEmpty());
        assertEquals(Set.of(acrossZ), loaded.keysInChunksCovering(-17, -17, -16, -16));
        assertEquals(Set.of(acrossX, acrossZ), candidates);
    }

    @Test
    void leavesAnUnreadableFileUntouched() throws IOException {
        var scope = new StorageScope("server:unreadable.test:25565", OVERWORLD);
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var store = new WarehouseStore(directory);
        var original = store.open(scope, registries);
        original.classify(keyAt(3), ALL);
        original.flush();
        Path file;
        try (var files = Files.list(directory)) {
            file = files.filter(p -> p.toString().endsWith(".nbt")).findFirst().orElseThrow();
        }
        byte[] damaged = {1, 2, 3, 4, 5};
        Files.write(file, damaged);
        var loaded = store.open(scope, registries);
        assertTrue(loaded.entries().isEmpty());
        assertTrue(loaded.persistenceFailed());
        loaded.classify(keyAt(4), ALL);
        loaded.flush();
        assertArrayEquals(damaged, Files.readAllBytes(file));
    }

    @Test
    void keepsThePreviousImageWhenTheReplacementExceedsTheReadBudget() throws IOException {
        var scope = new StorageScope("server:budget.test:25565", OVERWORLD);
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var store = new WarehouseStore(directory);
        var bucket = store.open(scope, registries);
        bucket.classify(keyAt(1), ALL);
        bucket.flush();
        Path file;
        try (var files = Files.list(directory)) {
            file = files.filter(p -> p.toString().endsWith(".nbt")).findFirst().orElseThrow();
        }
        byte[] good = Files.readAllBytes(file);
        Path temporary = directory.resolve("pending.tmp");
        var oversized = new CompoundTag();
        oversized.putByteArray("data", new byte[4096]);
        NbtIo.writeCompressed(oversized, temporary);
        assertThrows(NbtAccounterException.class, () -> WarehouseStore.replaceWithReadableImage(temporary, file, 1024));
        assertArrayEquals(good, Files.readAllBytes(file));
        assertEquals(Set.of(keyAt(1)), store.open(scope, registries).entries().keySet());

        Files.write(temporary, good);
        WarehouseStore.replaceWithReadableImage(temporary, file, 4096);
        assertFalse(Files.exists(temporary));
        assertEquals(Set.of(keyAt(1)), store.open(scope, registries).entries().keySet());
    }

    private static ContainerKey keyAt(int x) {
        return new ContainerKey(new BlockPos(x, 64, 0), null, CHEST);
    }

    private static List<ItemStack> slots(ItemStack first) {
        var slots = new ArrayList<>(Collections.nCopies(27, ItemStack.EMPTY));
        slots.set(0, first);
        return slots;
    }
}
