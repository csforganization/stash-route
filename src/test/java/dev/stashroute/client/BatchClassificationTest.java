package dev.stashroute.client;

import dev.stashroute.storage.*;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static dev.stashroute.client.BatchClassification.Availability.*;
import static org.junit.jupiter.api.Assertions.*;

class BatchClassificationTest {
    private static final Identifier CHEST = Identifier.withDefaultNamespace("chest");
    private static final Identifier BARREL = Identifier.withDefaultNamespace("barrel");
    private static final Rule OLD = new Rule(Rule.Mode.STACK_SIZE, Set.of(), 16);
    private static final Rule NEXT = new Rule(Rule.Mode.BLACKLIST, Set.of(), 0);
    @TempDir Path directory;

    @BeforeAll static void initialize() { VanillaTestBootstrap.initialize(); }

    @Test void togglingBothHalvesUsesOneCanonicalKeyWithoutWriting() {
        var bucket = bucket();
        var draft = new BatchClassification(bucket, NEXT);
        var a = BlockPos.ZERO;
        var b = a.east();
        draft.toggle(new ContainerKey(a, b, CHEST));
        assertEquals(1, draft.size());
        draft.toggle(new ContainerKey(b, a, CHEST));
        assertEquals(0, draft.size());
        assertTrue(bucket.entries().isEmpty());
    }

    @Test void defaultRemovesExistingAndSkipsUnavailableAndRejectsAStalePreview() {
        var bucket = bucket();
        var existing = key(0);
        var fresh = key(2);
        var absent = key(4);
        bucket.classify(existing, OLD);
        var draft = new BatchClassification(bucket, NEXT);
        draft.toggle(existing);
        draft.toggle(fresh);
        draft.toggle(absent);
        var preview = draft.preview(false, k -> k.equals(absent) ? UNLOADED : LIVE);
        assertEquals(1, preview.additions());
        assertEquals(2, preview.changes());
        assertEquals(1, preview.unloaded());
        assertTrue(draft.apply(preview, k -> LIVE).isEmpty());
        assertNull(bucket.entry(fresh));
        assertTrue(draft.apply(preview, k -> k.equals(absent) ? UNLOADED : LIVE).isPresent());
        assertNull(bucket.entry(existing));
        assertFalse(bucket.entry(fresh).scanned());
        assertNull(bucket.entry(absent));
    }

    @Test void matchingPreviewCountsDoNotAuthorizeDifferentRows() {
        var bucket = bucket();
        var first = key(0);
        var second = key(2);
        var draft = new BatchClassification(bucket, NEXT);
        draft.toggle(first);
        draft.toggle(second);
        var shown = draft.preview(false, key -> key.equals(first) ? LIVE : UNLOADED);
        assertEquals(1, shown.additions());
        assertEquals(1, shown.unloaded());
        assertTrue(draft.apply(shown, key -> key.equals(second) ? LIVE : UNLOADED).isEmpty());
        assertTrue(bucket.entries().isEmpty());
    }

    @Test void explicitOverwriteAndUndoKeepInventoryAndDoNotClobberLaterEdits() {
        var bucket = bucket();
        var existing = key(0);
        var fresh = key(2);
        var edited = key(4);
        var scanned = key(6);
        bucket.classify(existing, OLD);
        bucket.saveSnapshot(existing, Collections.nCopies(27, new ItemStack(Items.STONE, 2)));
        var draft = new BatchClassification(bucket, NEXT);
        for (var key : Set.of(existing, fresh, edited, scanned)) draft.toggle(key);
        var undo = draft.apply(draft.preview(true, k -> LIVE), k -> LIVE).orElseThrow();
        assertEquals(NEXT, bucket.entry(existing).rule());
        assertEquals(2, bucket.entry(existing).slots().getFirst().getCount());
        bucket.saveSnapshot(existing, Collections.nCopies(27, new ItemStack(Items.STONE, 3)));
        bucket.classify(edited, OLD);
        bucket.saveSnapshot(scanned, Collections.nCopies(27, new ItemStack(Items.STONE, 4)));
        var result = undo.restore(k -> LIVE);
        assertEquals(2, result.changed());
        assertEquals(2, result.skipped());
        assertEquals(OLD, bucket.entry(existing).rule());
        assertEquals(3, bucket.entry(existing).slots().getFirst().getCount());
        assertNull(bucket.entry(fresh));
        assertEquals(OLD, bucket.entry(edited).rule());
        assertEquals(4, bucket.entry(scanned).slots().getFirst().getCount());
        assertEquals(0, undo.restore(k -> LIVE).changed());
    }

    @Test void invalidatedSelectionStaysInvalidUntilExplicitlySelectedAgain() {
        var draft = new BatchClassification(bucket(), NEXT);
        var key = key(0);
        draft.toggle(key);
        draft.invalidate(key::equals);
        assertEquals(1, draft.preview(true, k -> LIVE).invalid());
        assertTrue(draft.selectedKeys().isEmpty());
        draft.toggle(key);
        draft.toggle(key);
        assertEquals(1, draft.preview(false, k -> LIVE).additions());
    }

    @Test void sameBlacklistWithAnUnusedSizeDoesNotCountAsAConflict() {
        var bucket = bucket();
        var key = key(0);
        bucket.classify(key, new Rule(Rule.Mode.BLACKLIST, Set.of(), 16));
        var draft = new BatchClassification(bucket, NEXT);
        draft.toggle(key);
        var preview = draft.preview(true, k -> LIVE);
        assertEquals(1, preview.same());
        assertEquals(0, preview.changes());
    }

    @Test void explicitRuleSaveSupersedesBatchEvenWithTheSameValue() {
        var bucket = bucket();
        var key = key(0);
        bucket.classify(key, OLD);
        var draft = new BatchClassification(bucket, NEXT);
        draft.toggle(key);
        var undo = draft.apply(draft.preview(true, k -> LIVE), k -> LIVE).orElseThrow();
        undo.invalidate(key::equals);
        bucket.classify(key, NEXT);
        assertEquals(new BatchClassification.UndoResult(0, 1), undo.restore(k -> LIVE));
        assertEquals(NEXT, bucket.entry(key).rule());
    }

    @Test void defaultRemovesEvenTheSameRuleAndUndoRestoresTheExactCache() {
        var bucket = bucket();
        var key = key(0);
        bucket.classify(key, NEXT);
        bucket.saveSnapshot(key, Collections.nCopies(27, new ItemStack(Items.STONE, 3)));
        var before = bucket.entry(key);
        var draft = new BatchClassification(bucket, NEXT);
        draft.toggle(key);
        var shown = draft.preview(false, k -> LIVE);
        assertEquals(1, shown.changes());
        assertSame(before, bucket.entry(key));
        var undo = draft.apply(shown, k -> LIVE).orElseThrow();
        assertNull(bucket.entry(key));
        assertTrue(bucket.keysInChunksCovering(0, 0, 15, 15).isEmpty());
        assertEquals(new BatchClassification.UndoResult(1, 0), undo.restore(k -> LIVE));
        assertSame(before, bucket.entry(key));
        assertEquals(3, bucket.entry(key).slots().getFirst().getCount());
        assertEquals(Set.of(key), bucket.keysInChunksCovering(0, 0, 15, 15));
    }

    @Test void undoRemovalDoesNotResurrectChangedOrRecentlyReclassifiedContainers() {
        var bucket = bucket();
        var changed = key(0);
        var reclassified = key(2);
        var unloaded = key(4);
        for (var key : Set.of(changed, reclassified, unloaded)) bucket.classify(key, OLD);
        var draft = new BatchClassification(bucket, NEXT);
        for (var key : Set.of(changed, reclassified, unloaded)) draft.toggle(key);
        var undo = draft.apply(draft.preview(false, k -> LIVE), k -> LIVE).orElseThrow();
        undo.invalidate(changed::equals);
        bucket.classify(reclassified, NEXT);
        assertEquals(new BatchClassification.UndoResult(0, 3), undo.restore(k -> k.equals(unloaded) ? UNLOADED : LIVE));
        assertNull(bucket.entry(changed));
        assertEquals(NEXT, bucket.entry(reclassified).rule());
        assertNull(bucket.entry(unloaded));
    }

    @Test void onlyRemovedPairsCanUseRecoveryAndOnlyWhileLoadedAndUnchanged() {
        var bucket = bucket();
        var menus = new MenuTracker();
        menus.bindBucket(bucket);
        try {
            menus.onLargeBarrelRule(null, CarpetLargeBarrel.State.RECOVERED);
            var pair = new ContainerKey(BlockPos.ZERO, BlockPos.ZERO.above(), BARREL);
            var other = new ContainerKey(BlockPos.ZERO.east(), BlockPos.ZERO.east().above(), BARREL);
            var unloaded = new ContainerKey(BlockPos.ZERO.west(), BlockPos.ZERO.west().above(), BARREL);
            var changed = new ContainerKey(BlockPos.ZERO.south(), BlockPos.ZERO.south().above(), BARREL);
            var single = new ContainerKey(BlockPos.ZERO.north(), null, BARREL);
            var draft = new BatchClassification(bucket, NEXT);
            for (var key : Set.of(pair, other, unloaded, changed, single)) {
                bucket.classify(key, OLD);
                draft.toggle(key);
            }
            bucket.saveSnapshot(pair, Collections.nCopies(54, ItemStack.EMPTY));
            var original = bucket.entry(pair);
            var undo = draft.apply(draft.preview(false, k -> LIVE), k -> LIVE).orElseThrow();
            assertNull(bucket.entry(pair));
            undo.invalidate(changed::equals);
            var result = undo.restore(k -> k.equals(unloaded) ? UNLOADED : INVALID, k -> {
                assertTrue(k.equals(pair) || k.equals(other));
                return pair.equals(k);
            });
            assertEquals(new BatchClassification.UndoResult(1, 4), result);
            assertEquals(Set.of(pair), bucket.entries().keySet());
            assertSame(original, bucket.entry(pair));
        } finally {
            CarpetLargeBarrel.reset();
        }
    }

    private static ContainerKey key(int x) { return new ContainerKey(new BlockPos(x, 0, 0), null, CHEST); }

    private WarehouseStore.Bucket bucket() {
        return new WarehouseStore(directory).open(new StorageScope("batch", Identifier.withDefaultNamespace("overworld")),
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
    }
}
