/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.sable;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.support.PrtsSableBridge;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Defers SableCommonEvents.handleBlockChange calls made on PRTS parallel workers to post-wave host
 * settlement while keeping addon HEAD hooks (Aeronautics, Simulated, Create Big Cannons) intact;
 * the O(1) untracked-section physics short-circuit lives in PrtsSablePhysicsSystemMixin.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.SableCommonEvents", remap = false)
public abstract class PrtsSableCommonEventsMixin {

    @WrapMethod(
        method = "handleBlockChange(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/LevelChunk;IIILnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)V",
        remap = false)
    private static void prts$guardHandleBlockChange(ServerLevel level, LevelChunk chunk,
                                                    int x, int y, int z,
                                                    BlockState oldState, BlockState newState,
                                                    Operation<Void> original) {
        if (level == null || chunk == null) {
            return;
        }
        if (ModWaveScope.active()) {
            boolean shouldSchedule = PrtsSableBridge.enqueueDeferredBlockEdit(
                level, chunk, x, y, z, oldState, newState,
                original::call);
            if (shouldSchedule && !ModWaveScope.deferWorldSyncOnActiveWorkerScope(
                () -> PrtsSableBridge.drainDeferredBlockEdits(level))) {
                level.getServer().execute(() -> PrtsSableBridge.drainDeferredBlockEdits(level));
            }
            return;
        }
        if (OwnerWorkerSideEffects.active()) {
            boolean shouldSchedule = PrtsSableBridge.enqueueDeferredBlockEdit(
                level, chunk, x, y, z, oldState, newState,
                original::call);
            if (shouldSchedule && !OwnerWorkerSideEffects.deferBroadcast(
                () -> PrtsSableBridge.drainDeferredBlockEdits(level))) {
                level.getServer().execute(() -> PrtsSableBridge.drainDeferredBlockEdits(level));
            }
            return;
        }
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread) {
            if (PrtsSableBridge.enqueueDeferredBlockEdit(
                level, chunk, x, y, z, oldState, newState,
                original::call)) {
                level.getServer().execute(() -> PrtsSableBridge.drainDeferredBlockEdits(level));
            }
            return;
        }
        original.call(level, chunk, x, y, z, oldState, newState);
    }
}
