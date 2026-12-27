/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.storage;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.LinkedList;
import java.util.Set;

/** Upgrades StandardRequestSystemDeliveryManJobDataStore queue and ongoingDeliveries to thread-safe
 * collections preserving the LinkedList field descriptor for vanilla and addon deliverymen. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.requestsystem.data.StandardRequestSystemDeliveryManJobDataStore", remap = false)
public abstract class PrtsMineColoniesDeliveryDataStoreMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    private LinkedList<Object> queue;

    @Mutable
    @Final
    @Shadow(remap = false)
    private Set<Object> ongoingDeliveries;

    @Inject(
        method = "<init>(Lcom/minecolonies/api/colony/requestsystem/token/IToken;Ljava/util/LinkedList;Ljava/util/Set;)V",
        at = @At("RETURN"),
        remap = false)
    private void prts$upgradeDeliveryQueues(@Coerce Object id, LinkedList<Object> queueArg,
                                            Set<Object> ongoingArg, CallbackInfo ci) {
        this.queue = PrtsModConcurrency.newSynchronizedLinkedList(this.queue);
        this.ongoingDeliveries = PrtsModConcurrency.newConcurrentSet(this.ongoingDeliveries);
    }
}
