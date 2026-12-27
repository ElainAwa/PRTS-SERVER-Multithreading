/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.storage;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Replaces WarehouseRequestQueueModule.requestList with a synchronized snapshot ArrayList so
 * concurrent resolver additions and deliveryman queue scans cannot drop tokens or throw CME. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.buildings.modules.WarehouseRequestQueueModule", remap = false)
public abstract class PrtsMineColoniesWarehouseQueueMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    private List<Object> requestList;

    @Inject(method = "<init>()V", at = @At("RETURN"), remap = false)
    private void prts$upgradeRequestListOnInit(CallbackInfo ci) {
        this.requestList = PrtsModConcurrency.newSynchronizedArrayList(this.requestList);
    }

    @Inject(
        method = "deserializeNBT(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/CompoundTag;)V",
        at = @At("RETURN"),
        remap = false)
    private void prts$ensureRequestListAfterDeserialize(HolderLookup.Provider provider, CompoundTag compound,
                                                        CallbackInfo ci) {
        this.requestList = PrtsModConcurrency.newSynchronizedArrayList(this.requestList);
    }
}
