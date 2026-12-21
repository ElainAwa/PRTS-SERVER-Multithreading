/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;
import java.util.Iterator;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Consolidates parallel-safe ServerLevel spatial read and navigating-mob registry hooks:
 * non-blocking collision chunk lookups, concurrent navigatingMobs backing set, and
 * 128-block bounded SpatialTrackerGrid scans on block updates.
 */
@Mixin(ServerLevel.class)
public abstract class PrtsOwnerServerLevelSpatialMixin {

    @Shadow
    @Final
    private ServerChunkCache chunkSource;

    @Shadow
    @Final
    @Mutable
    Set<Mob> navigatingMobs;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void prts$concurrentNavigatingMobs(CallbackInfo ci) {
        Set<Mob> concurrent = ConcurrentHashMap.newKeySet();
        if (this.navigatingMobs != null && !this.navigatingMobs.isEmpty()) {
            concurrent.addAll(this.navigatingMobs);
        }
        this.navigatingMobs = concurrent;
    }

    @Nullable
    public BlockGetter getChunkForCollisions(int chunkX, int chunkZ) {
        if (KernelSettings.entityOrChunkParallelFast()) {
            return this.chunkSource.getChunkNow(chunkX, chunkZ);
        }
        return this.chunkSource.getChunkForLighting(chunkX, chunkZ);
    }

    @Redirect(method = "sendBlockUpdated", at = @At(value = "INVOKE",
        target = "Ljava/util/Set;iterator()Ljava/util/Iterator;"))
    private Iterator<Mob> prts$nearNavigatingMobsOnBlockUpdate(
            Set<Mob> allNavigating, BlockPos pos, BlockState oldState, BlockState newState, int flags) {
        if (!KernelSettings.entityOrChunkParallelFast() || allNavigating.size() <= 128
            || !((Object) this.chunkSource.chunkMap instanceof SpatialTrackerGrid.SpatialTrackerBridge bridge)) {
            return allNavigating.iterator();
        }
        return bridge.prts$trackerGrid().collectNearMobsAt(pos.getX(), pos.getZ(), 128).iterator();
    }
}
