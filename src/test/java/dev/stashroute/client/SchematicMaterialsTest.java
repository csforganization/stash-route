package dev.stashroute.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class SchematicMaterialsTest {
    private static RegistryAccess registry;
    @TempDir Path temp;

    @BeforeAll static void initialize() {
        VanillaTestBootstrap.initialize();
        registry = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        for (var item : new Item[]{Items.STONE_SLAB, Items.OAK_DOOR, Items.SUNFLOWER, Items.WATER_BUCKET, Items.FLOWER_POT,
                Items.DANDELION, Items.BRICKS, Items.COBBLESTONE, Items.QUARTZ_BLOCK}) {
            // Plain JUnit does not run Minecraft's item component initializers.
            var holder = BuiltInRegistries.ITEM.get(BuiltInRegistries.ITEM.getKey(item)).orElseThrow();
            try { holder.components(); }
            catch (NullPointerException uninitialized) {
                holder.bindComponents(DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 64).build());
            }
        }
    }

    @Test void signedRegionsCountAcrossLongBoundaryAndDoNotConsultMetadataTotals() throws IOException {
        var palette = tags(state("air"), state("stone"), state("bricks"), state("cobblestone"), state("quartz_block"));
        // Five states use three bits; voxel 21 starts at bit 63 and straddles the first two words.
        int[] indexes = new int[24];
        Arrays.fill(indexes, 1);
        indexes[20] = 0;
        indexes[21] = 4;
        indexes[22] = 2;
        indexes[23] = 3;
        var root = schematic("Workshop");
        regions(root).put("east", region(-24, 1, 1, palette, packed(3, indexes)));
        regions(root).put("west", region(1, 1, 1, tags(state("stone")), new long[]{0}));
        var result = SchematicMaterials.read(write("file.LITEMATIC", root), registry);
        assertEquals(SchematicMaterials.State.READY, result.state());
        assertEquals("Workshop", result.name());
        assertEquals(Map.of(Items.STONE, 21L, Items.QUARTZ_BLOCK, 1L, Items.BRICKS, 1L, Items.COBBLESTONE, 1L), counted(result));
        assertThrows(UnsupportedOperationException.class, () -> result.targets().clear());
    }

    @Test void buildsDoubleSlabsAndLowerHalvesAndIgnoresKnownNonMaterials() throws IOException {
        var palette = tags(state("stone_slab", "type", "double"), state("oak_door", "half", "lower"),
                state("oak_door", "half", "upper"), state("sunflower", "half", "lower"),
                state("sunflower", "half", "upper"), state("water", "level", "0"), state("water", "level", "1"),
                state("potted_dandelion"), state("fire"), state("structure_void"),
                state("stone_slab", "type", "top", "waterlogged", "true"));
        var root = schematic("\u00a0");
        regions(root).put("both", region(11, 1, 1, palette, packed(4, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10)));
        var result = SchematicMaterials.read(write("plants.litematic", root), registry);
        assertEquals(SchematicMaterials.State.READY, result.state());
        assertEquals(Map.of(Items.STONE_SLAB, 3L, Items.OAK_DOOR, 1L, Items.SUNFLOWER, 1L,
                Items.WATER_BUCKET, 2L, Items.FLOWER_POT, 1L, Items.DANDELION, 1L), counted(result));
    }

    @Test void unknownPaletteEntryInvalidatesOtherwiseValidRegionsAndMissingNameUsesFilename() throws IOException {
        var root = schematic("");
        regions(root).put("valid", region(1, 1, 1, tags(state("stone")), new long[]{0}));
        assertEquals("sample.litematic", SchematicMaterials.read(write("sample.litematic", root), registry).name());
        regions(root).put("unknown", region(1, 1, 1, tags(state("stone"), state("removed_mod:missing")), new long[]{0}));
        var rejected = SchematicMaterials.read(write("sample.litematic", root), registry);
        assertEquals(SchematicMaterials.State.UNSUPPORTED, rejected.state());
        assertTrue(rejected.targets().isEmpty());
        assertTrue(rejected.detail().contains("removed_mod:missing"));
    }

    @Test void rejectsInvalidPropertiesPaletteIndexesAndWrongPackedLength() throws IOException {
        var root = schematic("fail");
        regions(root).put("bad", region(1, 1, 1, tags(state("stone_slab", "type", "not-a-slab")), new long[]{0}));
        var invalidState = SchematicMaterials.read(write("bad.litematic", root), registry);
        assertEquals(SchematicMaterials.State.UNSUPPORTED, invalidState.state());
        assertTrue(invalidState.detail().contains("not-a-slab"));
        regions(root).put("bad", region(1, 1, 1, tags(state("stone")), new long[]{1}));
        assertRejected(write("bad.litematic", root), SchematicMaterials.State.UNREADABLE);
        regions(root).put("bad", region(1, 1, 1, tags(state("stone")), new long[]{0, 0}));
        assertRejected(write("bad.litematic", root), SchematicMaterials.State.UNREADABLE);
    }

    @Test void distinguishesEmptyLegacyNewerWrongFormatAndUnreadable() throws IOException {
        var root = schematic("Air only");
        regions(root).put("void", region(1, 1, 1, tags(state("cave_air")), new long[]{0}));
        assertRejected(write("air.litematic", root), SchematicMaterials.State.EMPTY);
        root.putInt("Version", 4);
        assertRejected(write("format.litematic", root), SchematicMaterials.State.UNSUPPORTED);
        root.putInt("Version", 7);
        root.putInt("MinecraftDataVersion", dataVersion() + 1);
        assertRejected(write("future.litematic", root), SchematicMaterials.State.UNSUPPORTED);
        assertRejected(temp.resolve("any.schem"), SchematicMaterials.State.UNSUPPORTED);
        assertRejected(temp.resolve("missing.litematic"), SchematicMaterials.State.UNREADABLE);
        assertRejected(Files.writeString(temp.resolve("bad.litematic"), "not NBT"), SchematicMaterials.State.UNREADABLE);
        var corrupt = write("crc.litematic", schematic("empty"));
        byte[] bytes = Files.readAllBytes(corrupt);
        bytes[bytes.length - 8] ^= 1;
        assertRejected(Files.write(corrupt, bytes), SchematicMaterials.State.UNREADABLE);
    }

    @Test void boundsCompressedSizeDecodedNbtAndRegionVolumes() throws IOException {
        var huge = temp.resolve("huge.litematic");
        try (var sparse = new RandomAccessFile(huge.toFile(), "rw")) { sparse.setLength((32L << 20) + 1); }
        assertRejected(huge, SchematicMaterials.State.TOO_LARGE);
        var root = schematic("oversize");
        regions(root).put("large", region(Integer.MIN_VALUE, 1, 1, tags(state("stone")), new long[]{0}));
        assertRejected(write("region.litematic", root), SchematicMaterials.State.TOO_LARGE);
        regions(root).put("large", region(1024, 1024, 32, tags(state("stone")), new long[]{0}));
        assertRejected(write("volume.litematic", root), SchematicMaterials.State.TOO_LARGE);
        // One gzip member is small on disk, but the decoded NBT exceeds the stream budget.
        root.putByteArray("ignored-preview", new byte[(48 << 20) + 1]);
        assertRejected(write("decoded.litematic", root), SchematicMaterials.State.TOO_LARGE);
    }

    @Test void parsesVanillaStructureWithoutEvaluatingBlockEntityOrEntityTags() throws IOException {
        var root = new CompoundTag();
        root.putInt("DataVersion", dataVersion());
        root.put("size", vector(3, 1, 1));
        root.put("palette", tags(state("stone"), state("air"), state("bricks")));
        var entry = blockAt(0, 0);
        var opaque = new CompoundTag();
        opaque.putString("id", "invalid:foreign_entity_payload");
        entry.put("nbt", opaque);
        root.put("blocks", tags(entry, blockAt(1, 2), blockAt(2, 1)));
        root.put("entities", tags(opaque));
        assertEquals(Map.of(Items.STONE, 1L, Items.BRICKS, 1L), counted(SchematicMaterials.read(write("shape.nbt", root), registry)));
        Path plain = temp.resolve("plain.nbt");
        try (var out = new DataOutputStream(Files.newOutputStream(plain))) { NbtIo.write(root, out); }
        assertEquals(Map.of(Items.STONE, 1L, Items.BRICKS, 1L), counted(SchematicMaterials.read(plain, registry)));
        root.put("blocks", tags(blockAt(0, 0), blockAt(0, 2)));
        assertRejected(write("duplicate.nbt", root), SchematicMaterials.State.UNREADABLE);
        root.put("blocks", tags(blockAt(4, 0)));
        assertRejected(write("position.nbt", root), SchematicMaterials.State.UNREADABLE);
        root.put("palettes", tags(root.get("palette"), root.get("palette")));
        assertRejected(write("variants.nbt", root), SchematicMaterials.State.UNSUPPORTED);
    }

    private void assertRejected(Path path, SchematicMaterials.State expected) {
        var result = SchematicMaterials.read(path, registry);
        assertEquals(expected, result.state());
        assertTrue(result.targets().isEmpty());
    }

    private static Map<Item, Long> counted(SchematicMaterials.Selection result) {
        var items = new LinkedHashMap<Item, Long>();
        result.targets().forEach((item, amount) -> items.put(item.itemType(), amount));
        return items;
    }

    private Path write(String name, CompoundTag root) throws IOException {
        Path path = temp.resolve(name);
        NbtIo.writeCompressed(root, path);
        return path;
    }

    private static CompoundTag schematic(String name) {
        var root = new CompoundTag();
        root.putInt("Version", 7);
        root.putInt("MinecraftDataVersion", dataVersion());
        var metadata = new CompoundTag();
        metadata.putString("Name", name);
        metadata.putInt("TotalBlocks", -1); // Not a source of truth for actual counts.
        root.put("Metadata", metadata);
        root.put("Regions", new CompoundTag());
        return root;
    }

    private static CompoundTag regions(CompoundTag schematic) { return schematic.getCompound("Regions").orElseThrow(); }
    private static int dataVersion() { return SharedConstants.getCurrentVersion().dataVersion().version(); }

    private static CompoundTag region(int x, int y, int z, ListTag palette, long[] longs) {
        var result = new CompoundTag();
        result.put("Position", coordinates(1, -2, 3));
        result.put("Size", coordinates(x, y, z));
        result.put("BlockStatePalette", palette);
        result.putLongArray("BlockStates", longs);
        return result;
    }

    private static CompoundTag coordinates(int x, int y, int z) {
        var result = new CompoundTag();
        result.putInt("x", x);
        result.putInt("y", y);
        result.putInt("z", z);
        return result;
    }

    private static CompoundTag blockAt(int x, int state) {
        var block = new CompoundTag();
        block.put("pos", vector(x, 0, 0));
        block.putInt("state", state);
        return block;
    }

    private static ListTag vector(int x, int y, int z) { return tags(IntTag.valueOf(x), IntTag.valueOf(y), IntTag.valueOf(z)); }
    private static ListTag tags(Tag... tags) {
        var result = new ListTag();
        Collections.addAll(result, tags);
        return result;
    }

    private static CompoundTag state(String path, String... properties) {
        var state = new CompoundTag();
        state.putString("Name", path.contains(":") ? path : "minecraft:" + path);
        if (properties.length > 0) {
            var values = new CompoundTag();
            for (int i = 0; i < properties.length; i += 2) values.putString(properties[i], properties[i + 1]);
            state.put("Properties", values);
        }
        return state;
    }

    private static long[] packed(int bits, int... indexes) {
        long[] longs = new long[(bits * indexes.length + 63) / 64];
        // Fixture encoder uses explicit per-bit operations, independent of parser word extraction.
        for (int i = 0; i < indexes.length; i++) {
            for (int bit = 0; bit < bits; bit++) {
                int at = bits * i + bit;
                if ((indexes[i] & (1 << bit)) != 0) longs[at / 64] |= 1L << (at % 64);
            }
        }
        return longs;
    }
}
