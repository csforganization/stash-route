package dev.stashroute.marker;

import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StorageScope;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.storage.VanillaTestBootstrap;
import dev.stashroute.storage.WarehouseStore;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class MarkerSelectionTest {
    private static final Identifier CHEST = Identifier.withDefaultNamespace("chest");
    private static final Identifier BARREL = Identifier.withDefaultNamespace("barrel");
    private static final BlockPos ORIGIN = new BlockPos(0, 64, 0);
    private static final Vec3 PLAYER = Vec3.atCenterOf(ORIGIN);
    private static final Rule RULE = new Rule(Rule.Mode.BLACKLIST, Set.of(), 0);
    private static final StoredContainer UNSCANNED = new StoredContainer(RULE, null, 0);

    @BeforeAll
    static void initializeVanilla() {
        VanillaTestBootstrap.initialize();
    }

    @Test
    void onlyTheActualBoundLevelCanShowMarkers() {
        // Two distinct levels can have the same dimension ID (respawn or reconnect).
        Object live = new String("overworld");
        Object old = new String("overworld");
        assertEquals(live, old);
        assertTrue(MarkerSelection.activeLevel(live, live, live, false));
        assertFalse(MarkerSelection.activeLevel(old, live, live, false));
        assertFalse(MarkerSelection.activeLevel(live, live, old, false));
        assertFalse(MarkerSelection.activeLevel(live, live, null, false));
        assertFalse(MarkerSelection.activeLevel(null, null, null, false));
        assertFalse(MarkerSelection.activeLevel(live, live, live, true));
    }

    @Test
    void doubleChestHasOneMarkerCenteredBetweenItsCanonicalHalves() {
        BlockPos west = new BlockPos(15, 64, 0);
        BlockPos east = west.east();
        var key = new ContainerKey(west, east, CHEST);
        var sameKeyReversed = new ContainerKey(east, west, CHEST);
        var checked = new ArrayList<BlockPos>();

        var markers = new MarkerSelection().select(List.of(key, sameKeyReversed), PLAYER, position -> {
            checked.add(position);
            return Optional.of(key);
        }, candidate -> UNSCANNED, null, null);

        assertEquals(List.of(new Vec3(16.0, 64.5, 0.5)), centers(markers));
        assertEquals(List.of(west), checked);
        assertThrows(UnsupportedOperationException.class, markers::clear);
    }

    @Test
    void onlyExactLoadedKeysFromTheClassificationSetAreMarked() {
        var retained = new ContainerKey(ORIGIN, null, BARREL);
        var unloaded = new ContainerKey(ORIGIN.east(), null, BARREL);
        var replaced = new ContainerKey(ORIGIN.west(), null, BARREL);
        var changedSize = new ContainerKey(ORIGIN.north(), null, CHEST);
        var halfLoaded = new ContainerKey(ORIGIN.south(), ORIGIN.south().east(), CHEST);
        var liveReplacement = new ContainerKey(replaced.first(), null, CHEST);
        var nowDouble = new ContainerKey(changedSize.first(), changedSize.first().east(), CHEST);
        var checkedEntries = new ArrayList<ContainerKey>();

        var markers = new MarkerSelection().select(List.of(retained, unloaded, replaced, changedSize, halfLoaded),
                PLAYER, position -> {
                    if (position.equals(retained.first())) return Optional.of(retained);
                    if (position.equals(replaced.first())) return Optional.of(liveReplacement);
                    if (position.equals(changedSize.first())) return Optional.of(nowDouble);
                    return Optional.empty();
                }, candidate -> {
                    checkedEntries.add(candidate);
                    return UNSCANNED;
                }, unloaded, liveReplacement);

        assertEquals(List.of(PLAYER), centers(markers));
        assertEquals(List.of(retained), checkedEntries);
        assertFalse(markers.getFirst().transferTarget());
        assertFalse(markers.getFirst().aimed());
        assertTrue(new MarkerSelection().select(List.of(), PLAYER, position -> Optional.of(retained),
                candidate -> UNSCANNED, retained, retained).isEmpty());
        assertTrue(new MarkerSelection().select(List.of(retained), PLAYER, position -> Optional.of(retained),
                candidate -> null, retained, retained).isEmpty());
    }

    @Test
    void indexedSelectionIncludesTheNegativeRadiusEdgeAndDiagonalChunks(@TempDir Path directory) {
        var bucket = new WarehouseStore(directory).open(
                new StorageScope("local", Identifier.withDefaultNamespace("overworld")),
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        Vec3 player = PLAYER.add(7, 0, 0);
        var boundary = new ContainerKey(new BlockPos(-17, 64, 0), null, BARREL);
        var north = new BlockPos(-8, 64, -17);
        var crossing = new ContainerKey(north, north.south(), CHEST);
        var beyond = new ContainerKey(boundary.first().west(), null, BARREL);
        var loaded = Map.of(boundary.first(), boundary, north, crossing, beyond.first(), beyond);
        loaded.values().forEach(key -> bucket.classify(key, RULE));
        bucket.saveSnapshot(boundary, Collections.nCopies(27, ItemStack.EMPTY));
        var checked = new ArrayList<BlockPos>();

        var selection = new MarkerSelection();
        var markers = selection.selectNearby(bucket, player, position -> {
            checked.add(position);
            return Optional.ofNullable(loaded.get(position));
        }, boundary, crossing);

        assertEquals(Set.of(Vec3.atCenterOf(boundary.first()), new Vec3(-7.5, 64.5, -16.0)),
                Set.copyOf(centers(markers)));
        assertEquals(2, checked.size());
        assertEquals(Set.of(boundary.first(), north), Set.copyOf(checked));
        var target = markers.stream().filter(MarkerSelection.Marker::transferTarget).findFirst().orElseThrow();
        var aimed = markers.stream().filter(MarkerSelection.Marker::aimed).findFirst().orElseThrow();
        assertEquals(MarkerStatus.EMPTY, target.status());
        assertFalse(target.aimed());
        assertEquals(MarkerStatus.UNKNOWN, aimed.status());
        assertFalse(aimed.transferTarget());
        bucket.saveSnapshot(boundary, Collections.nCopies(27, new ItemStack(Items.STONE)));
        var nextFrame = selection.selectNearby(bucket, player, position -> Optional.ofNullable(loaded.get(position)),
                boundary, null);
        assertEquals(MarkerStatus.FULL, nextFrame.stream().filter(MarkerSelection.Marker::transferTarget)
                .findFirst().orElseThrow().status());
        assertTrue(nextFrame.stream().noneMatch(MarkerSelection.Marker::aimed));
        assertEquals(MarkerStatus.EMPTY, target.status()); // Existing frame cannot observe a new snapshot.
    }

    @Test
    void filtersByThreeDimensionalDistanceBeforeReadingBlocks() {
        var boundary = new ContainerKey(ORIGIN.offset(24, 0, 0), null, BARREL);
        var beyond = new ContainerKey(ORIGIN.offset(25, 0, 0), null, BARREL);
        var above = new ContainerKey(ORIGIN.offset(0, 25, 0), null, BARREL);
        var diagonal = new ContainerKey(ORIGIN.offset(18, 0, 18), null, BARREL);
        var checked = new ArrayList<BlockPos>();

        var markers = new MarkerSelection().select(List.of(boundary, beyond, above, diagonal), PLAYER, position -> {
            checked.add(position);
            return Optional.of(boundary);
        }, candidate -> UNSCANNED, null, null);

        assertEquals(List.of(Vec3.atCenterOf(boundary.first())), centers(markers));
        assertEquals(List.of(boundary.first()), checked);
    }

    @Test
    void focusUsesOnlyTheOriginalBlockHitAndBothHalvesCanCarryBothAccents() {
        var east = ORIGIN.east();
        var chest = new ContainerKey(ORIGIN, east, CHEST);
        var full = new StoredContainer(RULE, List.of(new ItemStack(Items.STONE)), 1);

        for (var half : List.of(ORIGIN, east)) {
            var hit = new BlockHitResult(Vec3.atCenterOf(half), Direction.UP, half, false);
            var focused = MarkerSelection.aimedKey(hit, position -> {
                assertEquals(half, position);
                return Optional.of(chest);
            });
            var marker = new MarkerSelection().select(List.of(chest), PLAYER, position -> Optional.of(chest),
                    candidate -> full, chest, focused).getFirst();
            assertTrue(marker.aimed());
            assertTrue(marker.transferTarget());
            assertEquals(MarkerStatus.FULL, marker.status());
        }

        var miss = BlockHitResult.miss(PLAYER, Direction.UP, ORIGIN);
        assertNull(MarkerSelection.aimedKey(miss, position -> fail("A miss must not resolve its position")));
        assertNull(MarkerSelection.aimedKey(null, position -> fail("No hit must not resolve anything")));
        var wallHit = new BlockHitResult(PLAYER, Direction.NORTH, ORIGIN.north(), false);
        assertNull(MarkerSelection.aimedKey(wallHit, position -> {
            assertEquals(ORIGIN.north(), position);
            return Optional.empty();
        }));
    }

    private static List<Vec3> centers(List<MarkerSelection.Marker> markers) {
        return markers.stream().map(MarkerSelection.Marker::center).toList();
    }
}
