/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Defers empty-section pruning while parallel workers move entities across sections, preventing
 * ABA races where a transiently empty section is pruned as another worker adds into it. */
@Mixin(PersistentEntitySectionManager.class)
public abstract class PrtsPersistentEntitySectionManagerMixin<T extends EntityAccess> {

    @Shadow
    abstract void removeSectionIfEmpty(long sectionKey, EntitySection<T> section);

    @Inject(method = "removeSectionIfEmpty(JLnet/minecraft/world/level/entity/EntitySection;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferSectionPruneDuringWave(long sectionKey, EntitySection<T> section,
                                                  CallbackInfo ci) {
        boolean contraptionWorker =
            io.izzel.arclight.common.prts.support.PrtsModConcurrency.ContraptionSweptHelper.isWorkerApplyActive();
        boolean waveActive = contraptionWorker || OwnerWorkerSideEffects.active() || ModWaveScope.active()
            || TickParallelRuntime.active() || BlockEntityParallelRuntime.active();
        if (!waveActive) {
            return;
        }
        Runnable prune = () -> this.removeSectionIfEmpty(sectionKey, section);
        if (io.izzel.arclight.common.prts.support.PrtsModConcurrency.ContraptionSweptHelper
                .deferWorkerPostAction(prune)
                || ModWaveScope.deferWorldSyncOnActiveWorkerScope(prune)) {
            ci.cancel();
        }
    }
}
