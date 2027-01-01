package dev.stashroute.compat;

import com.mojang.serialization.Codec;
import java.util.stream.Stream;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.phys.BlockHitResult;

/** Minecraft 26.3 record accessors and ordered container copies. */
public final class GameDataAccess {
    private GameDataAccess() {}

    public static Codec<Recipe<?>> recipeCodec() { return Recipe.DIRECT_CODEC; }
    public static int chunkX(ClientboundLevelChunkWithLightPacket packet) { return packet.x(); }
    public static int chunkZ(ClientboundLevelChunkWithLightPacket packet) { return packet.z(); }
    public static BlockHitResult hit(ServerboundUseItemOnPacket packet) { return packet.hitResult(); }
    public static int sequence(ServerboundUseItemOnPacket packet) { return packet.sequence(); }
    public static int sequence(ServerboundUseItemPacket packet) { return packet.sequence(); }
    public static Stream<ItemStack> indexedCopies(ItemContainerContents contents) { return contents.itemCopies(); }
}
