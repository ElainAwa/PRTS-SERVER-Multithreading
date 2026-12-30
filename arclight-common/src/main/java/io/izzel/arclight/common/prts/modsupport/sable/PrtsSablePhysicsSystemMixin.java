/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.sable;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.support.PrtsSableBridge;
import io.izzel.arclight.common.prts.support.PrtsSableLocks;
import io.izzel.arclight.common.prts.support.PrtsSableSpatialGrid;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * Serializes SubLevelPhysicsSystem entry points under the global native physics lock so parallel
 * multi-world ticks never clobber Sable's static stepping state (IN_PHYSICS_STEP and
 * currentlySteppingSystem), and drains deferred collision callbacks once the native step releases
 * its read lock.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem", remap = false)
public abstract class PrtsSablePhysicsSystemMixin {

    @Shadow(remap = false)
    private ServerLevel level;

    @WrapMethod(method = "tick(Ldev/ryanhcode/sable/api/sublevel/SubLevelContainer;)V", remap = false)
    private void prts$serializePhysicsSystemTick(@Coerce Object container, Operation<Void> original) {
        PrtsSableBridge.warnIfRayonThreadsUnset();
        if (!PrtsSableLocks.NativeCalls.enabled()) {
            PrtsSableBridge.drainDeferredBlockEdits(this.level);
            original.call(container);
            PrtsSableBridge.drainDeferredPhysicsCallbacks(this.level);
            PrtsSableSpatialGrid.rebuild(this.level, PrtsSableBridge.getAllSubLevels(this.level));
            return;
        }
        PrtsSableLocks.NativeCalls.lock();
        try {
            PrtsSableLocks.NativeCalls.noteSerializedCall();
            PrtsSableBridge.drainDeferredBlockEdits(this.level);
            original.call(container);
            PrtsSableBridge.drainDeferredPhysicsCallbacks(this.level);
            PrtsSableSpatialGrid.rebuild(this.level, PrtsSableBridge.getAllSubLevels(this.level));
        } finally {
            PrtsSableLocks.NativeCalls.unlock();
        }
    }

    @WrapMethod(
        method = "handleBlockChange(Lnet/minecraft/core/SectionPos;Lnet/minecraft/world/level/chunk/LevelChunkSection;IIILnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)V",
        remap = false)
    private void prts$serializePhysicsBlockChange(SectionPos sectionPos, LevelChunkSection section,
                                                  int localX, int localY, int localZ,
                                                  BlockState oldState, BlockState newState,
                                                  Operation<Void> original) {
        if (this.level != null && sectionPos != null
            && !PrtsSableBridge.isInSubLevelBounds(this.level, sectionPos.x(), sectionPos.z())
            && (!PrtsSableBridge.hasSubLevels(this.level)
                || !PrtsSableBridge.isSectionTrackedByPhysics(this.level, sectionPos.x(), sectionPos.y(), sectionPos.z()))) {
            return;
        }
        if (!PrtsSableLocks.NativeCalls.enabled()) {
            original.call(sectionPos, section, localX, localY, localZ, oldState, newState);
            return;
        }
        PrtsSableLocks.NativeCalls.lock();
        try {
            PrtsSableLocks.NativeCalls.noteSerializedCall();
            original.call(sectionPos, section, localX, localY, localZ, oldState, newState);
        } finally {
            PrtsSableLocks.NativeCalls.unlock();
        }
    }

    @WrapMethod(method = "onSubLevelAdded(Ldev/ryanhcode/sable/sublevel/SubLevel;)V", remap = false)
    private void prts$serializeOnSubLevelAdded(@Coerce Object subLevel, Operation<Void> original) {
        if (!PrtsSableLocks.NativeCalls.enabled()) {
            original.call(subLevel);
            PrtsSableSpatialGrid.rebuild(this.level, PrtsSableBridge.getAllSubLevels(this.level));
            return;
        }
        PrtsSableLocks.NativeCalls.lock();
        try {
            PrtsSableLocks.NativeCalls.noteSerializedCall();
            original.call(subLevel);
            PrtsSableSpatialGrid.rebuild(this.level, PrtsSableBridge.getAllSubLevels(this.level));
        } finally {
            PrtsSableLocks.NativeCalls.unlock();
        }
    }

    @WrapMethod(
        method = "onSubLevelRemoved(Ldev/ryanhcode/sable/sublevel/SubLevel;Ldev/ryanhcode/sable/sublevel/storage/SubLevelRemovalReason;)V",
        remap = false)
    private void prts$serializeOnSubLevelRemoved(@Coerce Object subLevel, @Coerce Object reason,
                                                 Operation<Void> original) {
        if (!PrtsSableLocks.NativeCalls.enabled()) {
            original.call(subLevel, reason);
            PrtsSableSpatialGrid.rebuild(this.level, PrtsSableBridge.getAllSubLevels(this.level));
            return;
        }
        PrtsSableLocks.NativeCalls.lock();
        try {
            PrtsSableLocks.NativeCalls.noteSerializedCall();
            original.call(subLevel, reason);
            PrtsSableSpatialGrid.rebuild(this.level, PrtsSableBridge.getAllSubLevels(this.level));
        } finally {
            PrtsSableLocks.NativeCalls.unlock();
        }
    }
}
