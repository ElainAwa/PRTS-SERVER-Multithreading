/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Defers empty-section pruning while parallel owner workers are moving entities across sections,
 * preventing an ABA race where one worker prunes a transiently empty section right as another
 * worker adds a moving entity into it. Pruning runs single-threaded at wave settlement. */
@Mixin(PersistentEntitySectionManager.class)
public abstract class PrtsPersistentEntitySectionManagerMixin<T extends EntityAccess> {

    @Shadow
    abstract void removeSectionIfEmpty(long sectionKey, EntitySection<T> section);

    @Inject(method = "removeSectionIfEmpty(JLnet/minecraft/world/level/entity/EntitySection;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferSectionPruneDuringWave(long sectionKey, EntitySection<T> section,
                                                  CallbackInfo ci) {
        if (!OwnerWorkerSideEffects.active()) {
            return;
        }
        if (OwnerWorkerSideEffects.deferBroadcast(
            () -> this.removeSectionIfEmpty(sectionKey, section))) {
            ci.cancel();
        }
    }
}
