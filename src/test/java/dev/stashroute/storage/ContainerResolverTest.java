package dev.stashroute.storage;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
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
                EAST, Blocks.DYED_SHULKER_BOX.blue().defaultBlockState(),
                EAST.east(), Blocks.ENDER_CHEST.defaultBlockState(),
                WEST.west(), Blocks.HOPPER.defaultBlockState());
        assertEquals(Optional.of(new ContainerKey(WEST, null, Identifier.withDefaultNamespace("barrel"))),
                ContainerResolver.resolveLoadedState(states::get, WEST));
        assertEquals(Optional.of(new ContainerKey(EAST, null, Identifier.withDefaultNamespace("blue_shulker_box"))),
                ContainerResolver.resolveLoadedState(states::get, EAST));
        assertTrue(ContainerResolver.resolveLoadedState(states::get, EAST.east()).isEmpty());
        assertTrue(ContainerResolver.resolveLoadedState(states::get, WEST.west()).isEmpty());
    }

    private static BlockState chest(ChestType type) {
        return Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH)
                .setValue(ChestBlock.TYPE, type);
    }
}
