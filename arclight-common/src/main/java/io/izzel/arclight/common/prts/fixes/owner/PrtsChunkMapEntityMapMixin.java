/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentInt2ObjectMap;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import it.unimi.dsi.fastutil.objects.ObjectLists;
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
 * under worker unregisters, indexes trackers in a 256x256 spatial grid for O(local) move and tick
 * updates, coalesces duplicate same-tick sub-section moves, and skips empty-world tracking ticks. */
@Mixin(ChunkMap.class)
public abstract class PrtsChunkMapEntityMapMixin implements SpatialTrackerGrid.SpatialTrackerBridge {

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

    @Override
    public SpatialTrackerGrid prts$trackerGrid() {
        return this.prts$trackerGrid;
    }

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

    // Visit only local 3x3 256-block cells (+ prior cells and globals) and coalesce redundant intra-tick micro-moves.
    @Redirect(method = "move", at = @At(value = "INVOKE", remap = false,
        target = "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;values()Lit/unimi/dsi/fastutil/objects/ObjectCollection;"))
    private ObjectCollection<ChunkMap.TrackedEntity> prts$nearTrackedOnMove(
            Int2ObjectMap<ChunkMap.TrackedEntity> map, ServerPlayer player) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return map.values();
        }
        if (this.prts$trackerGrid.shouldCoalesceMove(player, this.level.getGameTime(),
            player.getLastSectionPos())) {
            return ObjectLists.emptyList();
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

    // Restrict per-entity section-crossing updates in ChunkMap.tick() to nearby players instead of all players.
    @Redirect(method = "tick()V", at = @At(value = "INVOKE", ordinal = 0,
        target = "Lnet/minecraft/server/level/ChunkMap$TrackedEntity;updatePlayers(Ljava/util/List;)V"))
    private void prts$nearPlayersOnTickUpdate(ChunkMap.TrackedEntity tracker, List<ServerPlayer> allPlayers) {
        if (KernelSettings.entityOrChunkParallelFast()
            && (Object) tracker instanceof SpatialTrackerGrid.TrackedEntityBridge bridge) {
            Entity entity = bridge.prts$entity();
            if (entity != null && !entity.isVehicle()) {
                tracker.updatePlayers(this.prts$trackerGrid.collectNearPlayersAt(
                    entity.getBlockX(), entity.getBlockZ()));
                return;
            }
        }
        tracker.updatePlayers(allPlayers);
    }
}
