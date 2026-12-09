/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ResettablePathTypeCache;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathTypeCache;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.Arrays;

/** Guards shared PathTypeCache calls from parallel owner bodies and exposes in-place reset for worker-local reuse. */
@Mixin(PathTypeCache.class)
public abstract class PrtsPathTypeCacheMixin implements ResettablePathTypeCache {

    @Unique
    private static final Object PRTS_LOCK = new Object();

    @Shadow
    @Final
    private PathType[] pathTypes;

    @Unique
    private boolean prts$workerLocal;

    @Override
    public void prts$reset() {
        this.prts$workerLocal = true;
        Arrays.fill(this.pathTypes, null);
    }

    @WrapMethod(method = "getOrCompute")
    private PathType prts$guardedGetOrCompute(BlockGetter level, BlockPos pos,
                                               Operation<PathType> original) {
        if (this.prts$workerLocal || !OwnerBodyMarker.active()) {
            return original.call(level, pos);
        }
        synchronized (PRTS_LOCK) {
            return original.call(level, pos);
        }
    }

    @WrapMethod(method = "invalidate")
    private void prts$guardedInvalidate(BlockPos pos, Operation<Void> original) {
        if (this.prts$workerLocal || !OwnerBodyMarker.active()) {
            original.call(pos);
            return;
        }
        synchronized (PRTS_LOCK) {
            original.call(pos);
        }
    }
}
