/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentInt2ObjectMap;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.PlayerMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Replaces ChunkMap.entityMap with a ConcurrentInt2ObjectMap after construction to stay CME-free
 * under worker unregisters, indexes trackers in a 128x128 spatial grid for O(local) move updates,
 * and skips tracked-entity network broadcast scans when no player is in the level. */
@Mixin(ChunkMap.class)
public abstract class PrtsChunkMapEntityMapMixin {

    @Shadow
    @Final
    @Mutable
    private Int2ObjectMap<ChunkMap.TrackedEntity> entityMap;

    @Shadow
    @Final
    ServerLevel level;

    @Shadow
    @Final
    private PlayerMap playerMap;

    @Shadow
    private int serverViewDistance;

    @Unique
    private final SpatialTrackerGrid prts$trackerGrid = new SpatialTrackerGrid();

    @Inject(method = "<init>", at = @At("RETURN"))
    private void prts$concurrentEntityMap(CallbackInfo ci) {
        ConcurrentInt2ObjectMap<ChunkMap.TrackedEntity> concurrent = new ConcurrentInt2ObjectMap<>();
        if (this.entityMap != null && !this.entityMap.isEmpty()) {
            concurrent.putAll(this.entityMap);
        }
        this.entityMap = concurrent;
    }

    @Inject(method = "addEntity", at = @At("RETURN"))
    private void prts$indexAddedEntity(Entity entity, CallbackInfo ci) {
        ChunkMap.TrackedEntity tracker = this.entityMap.get(entity.getId());
        if (tracker != null) {
            int rawRange = entity.getType().clientTrackingRange() * 16;
            int scaled = this.level.getServer().getScaledTrackingDistance(rawRange);
            this.prts$trackerGrid.add(entity, tracker, scaled, this.serverViewDistance);
        }
    }

    @Inject(method = "removeEntity", at = @At("HEAD"))
    private void prts$unindexRemovedEntity(Entity entity, CallbackInfo ci) {
        this.prts$trackerGrid.remove(entity.getId());
    }

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
    private void prts$skipTrackingTickWhenNoPlayers(CallbackInfo ci) {
        if (this.level.players().isEmpty() && this.playerMap.getAllPlayers().isEmpty()) {
            ci.cancel();
            return;
        }
        if (KernelSettings.entityOrChunkParallelFast()) {
            this.prts$trackerGrid.syncAll(this.serverViewDistance);
        }
    }

    // Visit only local 3x3 256-block cells (+ prior cells and global/vehicle trackers) on move.
    @Redirect(method = "move", at = @At(value = "INVOKE", remap = false,
        target = "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;values()Lit/unimi/dsi/fastutil/objects/ObjectCollection;"))
    private ObjectCollection<ChunkMap.TrackedEntity> prts$nearTrackedOnMove(
            Int2ObjectMap<ChunkMap.TrackedEntity> map, ServerPlayer player) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return map.values();
        }
        return this.prts$trackerGrid.collectNear(player, player.getLastSectionPos(),
            map.get(player.getId()), this.serverViewDistance);
    }

    // Restrict self-tracker player updates on move to nearby/prior-cell/global players.
    @Redirect(method = "move", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;players()Ljava/util/List;"))
    private List<ServerPlayer> prts$nearPlayersOnMove(ServerLevel level, ServerPlayer player) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return level.players();
        }
        return this.prts$trackerGrid.collectNearPlayers(player, player.getLastSectionPos());
    }
}
