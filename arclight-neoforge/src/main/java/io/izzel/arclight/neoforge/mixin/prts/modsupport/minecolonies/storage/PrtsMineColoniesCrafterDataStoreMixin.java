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
import java.util.List;

/** Upgrades StandardRequestSystemCrafterJobDataStore queue and tasks lists to thread-safe snapshot
 * collections preserving exact LinkedList and List field descriptors under citizen sharding. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.requestsystem.data.StandardRequestSystemCrafterJobDataStore", remap = false)
public abstract class PrtsMineColoniesCrafterDataStoreMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    private LinkedList<Object> queue;

    @Mutable
    @Final
    @Shadow(remap = false)
    private List<Object> tasks;

    @Inject(
        method = "<init>(Lcom/minecolonies/api/colony/requestsystem/token/IToken;Ljava/util/LinkedList;Ljava/util/List;)V",
        at = @At("RETURN"),
        remap = false)
    private void prts$upgradeCrafterQueues(@Coerce Object id, LinkedList<Object> queueArg,
                                           List<Object> tasksArg, CallbackInfo ci) {
        this.queue = PrtsModConcurrency.newSynchronizedLinkedList(this.queue);
        this.tasks = PrtsModConcurrency.newSynchronizedArrayList(this.tasks);
    }
}
