/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentInt2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.PlayerMap;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Replaces ChunkMap.entityMap with a ConcurrentInt2ObjectMap after construction to stay CME-free
 * under worker unregisters, and skips tracked-entity network broadcast scans when no player is in
 * the level. */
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

    @Inject(method = "<init>", at = @At("RETURN"))
    private void prts$concurrentEntityMap(CallbackInfo ci) {
        ConcurrentInt2ObjectMap<ChunkMap.TrackedEntity> concurrent = new ConcurrentInt2ObjectMap<>();
        if (this.entityMap != null && !this.entityMap.isEmpty()) {
            concurrent.putAll(this.entityMap);
        }
        this.entityMap = concurrent;
    }

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
    private void prts$skipTrackingTickWhenNoPlayers(CallbackInfo ci) {
        if (this.level.players().isEmpty() && this.playerMap.getAllPlayers().isEmpty()) {
            ci.cancel();
        }
    }
}
