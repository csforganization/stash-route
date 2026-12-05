package dev.stashroute.storage;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ContainerResolverTest {
    private static final BlockPos WEST = new BlockPos(15, 64, 0);
    private static final BlockPos EAST = WEST.east();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void bothHalvesResolveToSameKeyEvenAcrossAChunkBorder() {
        var states = Map.of(WEST, chest(ChestType.LEFT), EAST, chest(ChestType.RIGHT));
        var fromWest = ContainerResolver.resolveLoadedState(states::get, WEST);
        assertEquals(Optional.of(new ContainerKey(WEST, EAST, Identifier.withDefaultNamespace("chest"))), fromWest);
        assertEquals(fromWest, ContainerResolver.resolveLoadedState(states::get, EAST));
    }

    @Test
    void neverDowngradesACrossBorderDoubleToSingleIfPartnerUnloaded() {
        Map<BlockPos, BlockState> states = new HashMap<>();
        states.put(WEST, chest(ChestType.LEFT));
        var key = new ContainerKey(WEST, EAST, Identifier.withDefaultNamespace("chest"));
        assertTrue(ContainerResolver.resolveLoadedState(states::get, WEST).isEmpty());
        assertFalse(ContainerResolver.changedIdentity(states::get, key, WEST));
        assertFalse(ContainerResolver.changedIdentity(states::get, key, EAST));
        states.put(EAST, Blocks.AIR.defaultBlockState());
        assertFalse(ContainerResolver.changedIdentity(states::get, key, WEST),
                "predicted state of an unrelated half is not evidence of removal");
        assertTrue(ContainerResolver.changedIdentity(states::get, key, EAST));
        states.remove(EAST);
        states.put(WEST, chest(ChestType.SINGLE));
        assertTrue(ContainerResolver.changedIdentity(states::get, key, WEST));
    }

    @Test
    void aSingleToDoubleTransitionRequiresTheReciprocalHalf() {
        var key = new ContainerKey(WEST, null, Identifier.withDefaultNamespace("chest"));
        Map<BlockPos, BlockState> states = new HashMap<>();
        states.put(WEST, chest(ChestType.LEFT));
        assertFalse(ContainerResolver.changedIdentity(states::get, key, WEST));
        states.put(EAST, chest(ChestType.RIGHT));
        assertTrue(ContainerResolver.changedIdentity(states::get, key, EAST));
        states.put(EAST, Blocks.TRAPPED_CHEST.defaultBlockState().setValue(ChestBlock.TYPE, ChestType.RIGHT));
        assertFalse(ContainerResolver.changedIdentity(states::get, key, EAST));
    }

    @Test
    void freshChunkCanInvalidateOnlyFromRelevantServerEvidence() {
        var key = new ContainerKey(WEST, EAST, Identifier.withDefaultNamespace("chest"));
        var states = new HashMap<BlockPos, BlockState>();
        states.put(WEST, chest(ChestType.LEFT));
        states.put(EAST, Blocks.AIR.defaultBlockState());
        assertFalse(ContainerResolver.changedInChunk(states::get, key, 0, 0), "the eastern half is not in the updated chunk");
        assertTrue(ContainerResolver.changedInChunk(states::get, key, 1, 0));
        states.remove(EAST);
        assertFalse(ContainerResolver.changedInChunk(states::get, key, 1, 0), "unknown east is not evidence of removal");
        states.put(EAST, chest(ChestType.RIGHT));
        var obsoleteSingle = new ContainerKey(WEST, null, Identifier.withDefaultNamespace("chest"));
        assertTrue(ContainerResolver.changedInChunk(states::get, obsoleteSingle, 1, 0), "reciprocal east confirms a larger chest");
        assertFalse(ContainerResolver.changedInChunk(states::get, obsoleteSingle, 2, 0));
    }

    @Test
    void recognizesBarrelAndColoredShulkerNotOtherVanillaMenus() {
        var states = Map.of(
                WEST, Blocks.BARREL.defaultBlockState(),
                EAST, BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("blue_shulker_box")).defaultBlockState(),
                EAST.east(), Blocks.ENDER_CHEST.defaultBlockState(),
                WEST.west(), Blocks.HOPPER.defaultBlockState());
        assertEquals(Optional.of(new ContainerKey(WEST, null, Identifier.withDefaultNamespace("barrel"))),
                ContainerResolver.resolveLoadedState(states::get, WEST));
        assertEquals(Optional.of(new ContainerKey(EAST, null, Identifier.withDefaultNamespace("blue_shulker_box"))),
                ContainerResolver.resolveLoadedState(states::get, EAST));
        assertTrue(ContainerResolver.resolveLoadedState(states::get, EAST.east()).isEmpty());
        assertTrue(ContainerResolver.resolveLoadedState(states::get, WEST.west()).isEmpty());
    }

    @Test
    void largeBarrelsPairOnlyWithRuleAndReciprocalBottomsOnEveryAxis() {
        var id = Identifier.withDefaultNamespace("barrel");
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = WEST.relative(direction);
            var states = new HashMap<>(Map.of(WEST, barrel(direction.getOpposite()), neighbor, barrel(direction)));
            var pair = new ContainerKey(WEST, neighbor, id);
            var single = new ContainerKey(WEST, null, id);
            assertEquals(Optional.of(single), ContainerResolver.resolveLoadedState(states::get, WEST, false));
            assertEquals(Optional.of(pair), ContainerResolver.resolveLoadedState(states::get, WEST, true));
            assertEquals(Optional.of(pair), ContainerResolver.resolveLoadedState(states::get, neighbor, true));
            assertEquals(Optional.of(pair), ContainerResolver.resolveLoadedState(states::get, WEST, true, pair::equals));
            assertTrue(ContainerResolver.resolveLoadedState(states::get, WEST, true, key -> false).isEmpty());
            assertEquals(54, ContainerResolver.slots(pair));
            states.put(neighbor, barrel(direction.getOpposite()));
            assertEquals(Optional.of(single), ContainerResolver.resolveLoadedState(states::get, WEST, true, key -> false));
            assertEquals(Optional.of(single), ContainerResolver.resolveLoadedState(states::get, WEST, true));
            assertTrue(ContainerResolver.changedIdentity(states::get, pair, neighbor, true));
        }
    }

    @Test
    void aCrossChunkBarrelDoesNotReuseSingleOrPairedStockWithoutEvidence() {
        var id = Identifier.withDefaultNamespace("barrel");
        var pair = new ContainerKey(WEST, EAST, id);
        var single = new ContainerKey(WEST, null, id);
        var states = new HashMap<>(Map.of(WEST, barrel(Direction.WEST)));
        assertTrue(ContainerResolver.resolveLoadedState(states::get, WEST, true).isEmpty());
        assertFalse(ContainerResolver.changedIdentity(states::get, pair, EAST, true));
        states.put(EAST, barrel(Direction.EAST));
        assertTrue(ContainerResolver.changedInChunk(states::get, single, 1, 0, true));
        assertFalse(ContainerResolver.changedInChunk(states::get, single, 1, 0, false));
        states.put(EAST, Blocks.AIR.defaultBlockState());
        assertTrue(ContainerResolver.changedIdentity(states::get, pair, EAST, true));
        assertEquals(Optional.of(single), ContainerResolver.resolveLoadedState(states::get, WEST, true));
    }

    private static BlockState barrel(Direction facing) {
        return Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, facing);
    }

    private static BlockState chest(ChestType type) {
        return Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH)
                .setValue(ChestBlock.TYPE, type);
    }
}
