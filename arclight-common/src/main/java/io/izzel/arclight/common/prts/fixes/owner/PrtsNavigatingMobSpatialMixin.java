/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Iterator;
import java.util.Set;

/** Limits ServerLevel.sendBlockUpdated path-recomputation scans to mobs within 128 blocks using
 * SpatialTrackerGrid instead of iterating every navigating mob across the entire dimension. */
@Mixin(ServerLevel.class)
public abstract class PrtsNavigatingMobSpatialMixin {

    @Shadow
    @Final
    private ServerChunkCache chunkSource;

    @Shadow
    @Final
    Set<Mob> navigatingMobs;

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
