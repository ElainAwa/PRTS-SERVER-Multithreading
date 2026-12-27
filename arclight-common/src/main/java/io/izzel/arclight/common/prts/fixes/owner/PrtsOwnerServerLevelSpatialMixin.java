/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialNavigationIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;
import java.util.Iterator;
import java.util.Set;

/** Consolidates parallel-safe ServerLevel spatial reads, concurrent navigatingMobs backing set,
 * and O(local) chunk-bucketed SpatialNavigationIndex queries during ServerLevel.sendBlockUpdated. */
@Mixin(ServerLevel.class)
public abstract class PrtsOwnerServerLevelSpatialMixin implements SpatialNavigationIndex.Bridge {

    @Shadow
    @Final
    private ServerChunkCache chunkSource;

    @Shadow
    @Final
    @Mutable
    Set<Mob> navigatingMobs;

    @Unique
    private final SpatialNavigationIndex prts$navigationIndex = new SpatialNavigationIndex();

    @Override
    public SpatialNavigationIndex prts$navigationIndex() {
        return this.prts$navigationIndex;
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void prts$concurrentNavigatingMobs(CallbackInfo ci) {
        Set<Mob> concurrent = new SpatialNavigationIndex.ConcurrentNavigatingMobSet(this.prts$navigationIndex);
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

    @WrapOperation(method = "sendBlockUpdated", at = @At(value = "INVOKE",
        target = "Ljava/util/Set;iterator()Ljava/util/Iterator;"))
    private Iterator<Mob> prts$nearNavigatingMobsOnBlockUpdate(
            Set<Mob> allNavigating, Operation<Iterator<Mob>> original,
            @Local(argsOnly = true) BlockPos pos) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return original.call(allNavigating);
        }
        return this.prts$navigationIndex.candidatesFor(pos).iterator();
    }
}
