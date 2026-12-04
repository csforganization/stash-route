package dev.stashroute.client;

import dev.stashroute.storage.CarpetLargeBarrel;
import dev.stashroute.storage.MenuTracker;
import dev.stashroute.storage.PreparationDraftStore;
import dev.stashroute.storage.StorageScope;
import dev.stashroute.storage.WarehouseStore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.storage.LevelResource;

/** Keeps live bindings on one connection and one client level, even across same-world respawns. */
final class WarehouseSession {
    final MenuTracker menus = new MenuTracker();
    private final WarehouseStore store;
    private final PreparationDraftStore drafts;
    private final Minecraft client;
    private Boolean remoteLargeBarrel;
    private Boolean appliedLargeBarrel;
    ClientPacketListener connection;
    ClientLevel level;
    StorageScope scope;
    WarehouseStore.Bucket bucket;
    private PreparationDraftStore.Draft draft;
    String activeRegion;

    WarehouseSession(Minecraft client, WarehouseStore store, PreparationDraftStore drafts) {
        this.client = client;
        this.store = store;
        this.drafts = drafts;
    }

    boolean current(ClientPacketListener listener) {
        return listener != null && listener == client.getConnection() && client.isSameThread()
                && client.level != null && listener.getLevel() == client.level;
    }

    void sync() {
        var candidate = client.getConnection();
        ClientLevel world = client.level;
        if (connection == candidate && level == world && (scope != null || world == null)) return;
        if (connection != candidate || level != world) {
            if (bucket != null) bucket.flush();
            if (connection == candidate && candidate != null) menus.changeSequenceDomain();
            else {
                menus.reset();
                remoteLargeBarrel = null;
            }
            appliedLargeBarrel = null;
            CarpetLargeBarrel.bind(null, false);
            bucket = null;
            draft = null;
            scope = null;
            activeRegion = null;
            connection = candidate;
            level = world;
        }
        if (!current(candidate)) return;
        String id = worldId(candidate);
        if (id == null) return;
        scope = new StorageScope(id, world.dimension().identifier());
        bucket = store.open(scope, world.registryAccess());
        menus.bindBucket(bucket);
        syncLargeBarrel();
    }

    boolean receiveLargeBarrel(boolean enabled) {
        if (connection == null || connection.getConnection().isMemoryConnection()) return false;
        remoteLargeBarrel = enabled;
        return syncLargeBarrel();
    }

    boolean syncLargeBarrel() {
        if (bucket == null || !current(connection)) return false;
        Boolean rule = connection.getConnection().isMemoryConnection() ? CarpetLargeBarrel.integratedRule() : remoteLargeBarrel;
        if (java.util.Objects.equals(appliedLargeBarrel, rule)) return false;
        appliedLargeBarrel = rule;
        CarpetLargeBarrel.bind(level, Boolean.TRUE.equals(rule));
        menus.onLargeBarrelRule(level, rule);
        return true;
    }

    PreparationDraftStore.Draft preparationDraft() {
        if (bucket == null || scope == null || level == null) return null;
        if (draft == null) draft = drafts.open(scope, level.registryAccess());
        return draft;
    }

    PreparationDraftStore.Draft openPreparationDraft() {
        if (draft != null && draft.readOnly()) draft = null;
        return preparationDraft();
    }

    private String worldId(ClientPacketListener listener) {
        var integrated = client.getSingleplayerServer();
        if (integrated != null && listener.getConnection().isMemoryConnection()) {
            return WorldIdentity.local(integrated.getWorldPath(LevelResource.ROOT));
        }
        var server = listener.getServerData();
        if (server == null) server = client.getCurrentServer();
        return server == null ? null : WorldIdentity.server(server.ip);
    }

    void chunk(int x, int z) {
        // Inspect this freshly applied packet before any later client prediction can replace the state.
        if (bucket != null) menus.onChunkData(level, x, z);
    }

    void tick(long tick) {
        if (level == null) return;
        menus.tick(level, tick);
    }

    BlockPos position() {
        return client.player == null ? BlockPos.ZERO : client.player.blockPosition();
    }
}
