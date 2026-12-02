package dev.stashroute.qa;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.block.Block;

/** Small real files for the native importer; no projection mod or world placement is involved. */
final class PreparationFileFixture {
    static final String PLAN = "qa-materials.litematic";
    static final String INVALID = "qa-invalid.litematic";

    private PreparationFileFixture() {}

    static void writePlan(ClientGameTestContext ctx, String name, Block... blocks) throws IOException {
        if (blocks.length == 0) throw new IllegalArgumentException("Fixture region must contain a block");
        var indices = new LinkedHashMap<Block, Integer>();
        for (Block block : blocks) indices.computeIfAbsent(block, ignored -> indices.size());
        var palette = new ListTag();
        for (Block block : indices.keySet()) {
            var state = new CompoundTag();
            // A named default state is sufficient; these fixtures don't depend on block properties.
            state.putString("Name", BuiltInRegistries.BLOCK.getKey(block).toString());
            palette.add(state);
        }

        int bits = Math.max(2, Integer.SIZE - Integer.numberOfLeadingZeros(indices.size() - 1));
        var words = new long[(blocks.length * bits + 63) / 64];
        for (int i = 0; i < blocks.length; i++) {
            long value = indices.get(blocks[i]);
            int first = i * bits;
            int shift = first % Long.SIZE;
            words[first / Long.SIZE] |= value << shift;
            if (shift + bits > Long.SIZE) words[first / Long.SIZE + 1] |= value >>> (Long.SIZE - shift);
        }

        var region = new CompoundTag();
        region.put("Position", xyz(0, 0, 0));
        region.put("Size", xyz(-blocks.length, 1, 1));
        region.put("BlockStatePalette", palette);
        region.putLongArray("BlockStates", words);
        var regions = new CompoundTag();
        regions.put("Materials", region);
        var metadata = new CompoundTag();
        metadata.putString("Name", name);
        var root = new CompoundTag();
        root.putInt("Version", 7);
        root.putInt("MinecraftDataVersion", SharedConstants.getCurrentVersion().dataVersion().version());
        root.put("Metadata", metadata);
        root.put("Regions", regions);
        try (var out = output(ctx, PLAN)) { NbtIo.writeCompressed(root, out); }
    }

    static void writeInvalid(ClientGameTestContext ctx) throws IOException {
        // Correct extension and compressed NBT framing, but no schematic fields.
        try (var out = output(ctx, INVALID)) { NbtIo.writeCompressed(new CompoundTag(), out); }
    }

    private static CompoundTag xyz(int x, int y, int z) {
        var tag = new CompoundTag();
        tag.putInt("x", x);
        tag.putInt("y", y);
        tag.putInt("z", z);
        return tag;
    }

    private static java.io.OutputStream output(ClientGameTestContext ctx, String filename) throws IOException {
        Path game = ctx.computeOnClient(mc -> mc.gameDirectory.toPath().toRealPath());
        String handshake = System.getenv("QA_LOOPBACK_DIR");
        if (!"guest".equals(System.getenv("QA_LOOPBACK_ROLE")) || handshake == null
                || !Path.of(handshake).toAbsolutePath().resolveSibling("guest").toRealPath().equals(game)) {
            throw new IOException("Preparation fixtures may only write into the isolated TCP guest");
        }
        Path dir = game.resolve("schematics");
        Files.createDirectories(dir);
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Not a real fixture directory");
        return Files.newOutputStream(dir.resolve(filename), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
    }
}
