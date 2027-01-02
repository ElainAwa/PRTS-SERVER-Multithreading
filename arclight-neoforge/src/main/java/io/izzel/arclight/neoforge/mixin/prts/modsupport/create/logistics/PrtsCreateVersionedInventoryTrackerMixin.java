/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Extends VersionedInventoryTrackerBehaviour with authoritative epoch sleep for standard
 * containers and ItemStackHandlers while preserving ignoredId/ignoredVersion for addon mixins. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryTrackerBehaviour", remap = false)
public abstract class PrtsCreateVersionedInventoryTrackerMixin {

    @Unique
    private long prts$trackedEpochId;
    @Unique
    private long prts$trackedEpoch = Long.MIN_VALUE;

    @Inject(method = "stillWaiting(Lnet/neoforged/neoforge/items/IItemHandler;)Z",
        at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$stillWaitingByEpoch(IItemHandler handler, CallbackInfoReturnable<Boolean> cir) {
        if (!KernelSettings.modParallelFast()) {
            return;
        }
        if (handler instanceof PrtsInventoryEpoch.EpochTracked tracked && tracked.prts$isEpochAuthoritative()) {
            long id = tracked.prts$epochId();
            if (id != 0L && id == this.prts$trackedEpochId
                && tracked.prts$inventoryEpoch() == this.prts$trackedEpoch) {
                cir.setReturnValue(true);
            } else {
                cir.setReturnValue(false);
            }
        }
    }

    @Inject(method = "awaitNewVersion(Lnet/neoforged/neoforge/items/IItemHandler;)V",
        at = @At("HEAD"), remap = false)
    private void prts$awaitNewEpoch(IItemHandler handler, CallbackInfo ci) {
        if (!KernelSettings.modParallelFast()) {
            return;
        }
        if (handler instanceof PrtsInventoryEpoch.EpochTracked tracked && tracked.prts$isEpochAuthoritative()) {
            this.prts$trackedEpochId = tracked.prts$epochId();
            this.prts$trackedEpoch = tracked.prts$inventoryEpoch();
        } else {
            this.prts$trackedEpochId = 0L;
            this.prts$trackedEpoch = Long.MIN_VALUE;
        }
    }

    @Inject(method = "reset()V", at = @At("RETURN"), remap = false)
    private void prts$resetTrackedEpoch(CallbackInfo ci) {
        this.prts$trackedEpochId = 0L;
        this.prts$trackedEpoch = Long.MIN_VALUE;
    }
}
