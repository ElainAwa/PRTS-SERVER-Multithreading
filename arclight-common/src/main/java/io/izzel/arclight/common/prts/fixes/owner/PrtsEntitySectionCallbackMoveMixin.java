/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalLongRef;
import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.MacroRegionEntitySlice;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Performs immediate ordered-lock EntitySection migration on parallel worker moves so moving
 * entities remain continuously visible across section boundaries while invalidating cached
 * section slices strictly after section updates complete. */
@Mixin(targets = "net.minecraft.world.level.entity.PersistentEntitySectionManager$Callback")
public abstract class PrtsEntitySectionCallbackMoveMixin<T extends EntityAccess> {

    @Shadow
    @Final
    private T entity;

    @Shadow
    private long currentSectionKey;

    @Shadow
    private EntitySection<T> currentSection;

    @Shadow
    private void updateStatus(Visibility oldVisibility, Visibility newVisibility) {
        throw new AssertionError();
    }

    @org.spongepowered.asm.mixin.Unique
    private PersistentEntitySectionManager<T> prts$ownerManager;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void prts$captureOwnerManager(PersistentEntitySectionManager<T> outer, T entity,
                                          long sectionKey, EntitySection<T> section,
                                          CallbackInfo ci) {
        this.prts$ownerManager = outer;
    }

    @Inject(method = "onMove()V", at = @At("HEAD"), cancellable = true)
    private void prts$orderedImmediateSectionMove(CallbackInfo ci,
                                                  @Share("prts$preMoveKey") LocalLongRef preMoveKey) {
        long oldKey = this.currentSectionKey;
        preMoveKey.set(oldKey);
        boolean contraptionWorker =
            io.izzel.arclight.common.prts.support.PrtsModConcurrency.ContraptionSweptHelper.isWorkerApplyActive();
        boolean waveActive = contraptionWorker || OwnerWorkerSideEffects.active() || ModWaveScope.active()
            || TickParallelRuntime.active() || BlockEntityParallelRuntime.active();
        if (!waveActive || this.prts$ownerManager == null) {
            return;
        }
        long newKey = SectionPos.asLong(this.entity.blockPosition());
        if (newKey == oldKey) {
            ci.cancel();
            return;
        }
        EntitySection<T> oldSection = this.currentSection;
        @SuppressWarnings("unchecked")
        PrtsEntitySectionManagerAccessor<T> manager =
            (PrtsEntitySectionManagerAccessor<T>) (Object) this.prts$ownerManager;
        EntitySectionStorage<T> storage = manager.prts$sectionStorage();
        EntitySection<T> newSection = storage.getOrCreateSection(newKey);
        Visibility oldVis = oldSection.getStatus();
        Visibility newVis = newSection.getStatus();
        Object firstLock = oldKey < newKey ? oldSection : newSection;
        Object secondLock = oldKey < newKey ? newSection : oldSection;
        synchronized (firstLock) {
            synchronized (secondLock) {
                newSection.add(this.entity);
                oldSection.remove(this.entity);
            }
        }
        this.currentSection = newSection;
        this.currentSectionKey = newKey;
        if (this.entity instanceof net.minecraft.world.entity.Entity mcEntity
            && mcEntity.level() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            MacroRegionEntitySlice.invalidateSection(serverLevel, oldKey);
            MacroRegionEntitySlice.invalidateSection(serverLevel, newKey);
            if (SectionPos.x(oldKey) != SectionPos.x(newKey) || SectionPos.z(oldKey) != SectionPos.z(newKey)) {
                io.izzel.arclight.common.prts.kernel.domain.region.MacroRegionResidentIndex
                    .noteEntityCrossChunkMove(serverLevel.dimension().location().toString());
            }
        }
        manager.prts$removeSectionIfEmpty(oldKey, oldSection);
        if (oldVis != newVis) {
            Runnable sync = () -> this.updateStatus(oldVis, newVis);
            if (!io.izzel.arclight.common.prts.support.PrtsModConcurrency.ContraptionSweptHelper
                    .deferWorkerPostAction(sync)) {
                ModWaveScope.deferWorldSyncOnActiveWorkerScope(sync);
            }
        }
        ci.cancel();
    }

    @Inject(method = "onMove()V", at = @At("RETURN"))
    private void prts$invalidateAfterVanillaMove(CallbackInfo ci,
                                                 @Share("prts$preMoveKey") LocalLongRef preMoveKey) {
        long oldKey = preMoveKey.get();
        long newKey = this.currentSectionKey;
        if (newKey != oldKey
            && this.entity instanceof net.minecraft.world.entity.Entity mcEntity
            && mcEntity.level() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            MacroRegionEntitySlice.invalidateSection(serverLevel, oldKey);
            MacroRegionEntitySlice.invalidateSection(serverLevel, newKey);
            if (SectionPos.x(oldKey) != SectionPos.x(newKey) || SectionPos.z(oldKey) != SectionPos.z(newKey)) {
                io.izzel.arclight.common.prts.kernel.domain.region.MacroRegionResidentIndex
                    .noteEntityCrossChunkMove(serverLevel.dimension().location().toString());
            }
        }
    }

    @Inject(method = "onRemove(Lnet/minecraft/world/entity/Entity$RemovalReason;)V", at = @At("HEAD"))
    private void prts$evictRemovedFromPublishStore(net.minecraft.world.entity.Entity.RemovalReason reason,
                                                   CallbackInfo ci) {
        if (this.entity instanceof net.minecraft.world.entity.Entity mcEntity
            && mcEntity.level() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            MacroRegionEntitySlice.invalidateSection(serverLevel, this.currentSectionKey);
            io.izzel.arclight.common.prts.kernel.domain.entity.publish.NetworkPublishRuntime
                .evictRemovedEntity(serverLevel, mcEntity);
            if (serverLevel.getRandom() instanceof io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerSharedRandomSource shared) {
                shared.onEntityRemoved(mcEntity.getId(), reason != null && reason.shouldDestroy());
            }
        }
    }
}
