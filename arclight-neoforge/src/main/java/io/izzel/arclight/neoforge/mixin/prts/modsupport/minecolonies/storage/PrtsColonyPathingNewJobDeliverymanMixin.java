/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.storage;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.concurrent.locks.ReentrantLock;

/** Serializes ColonyPathingEdition NewJobDeliveryman warehouse queue claims and completions under
 * the per-colony request lock to prevent duplicate claims or lost deliveries across couriers. */
@LoadIfMod(modid = "colonypathingedition", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.arxyt.colonypathingedition.core.job.NewJobDeliveryman", remap = false)
public abstract class PrtsColonyPathingNewJobDeliverymanMixin {

    @Coerce
    @WrapMethod(
        method = "generateAndGetCurrentTask(I)Lcom/minecolonies/api/colony/requestsystem/request/IRequest;",
        remap = false)
    private Object prts$lockGenerateCurrentTask(int maxSize, Operation<Object> original) {
        ReentrantLock lock = PrtsModConcurrency.resolveJobColonyRequestLock(this);
        if (lock == null) {
            return original.call(maxSize);
        }
        lock.lock();
        try {
            return original.call(maxSize);
        } finally {
            lock.unlock();
        }
    }

    @Coerce
    @WrapMethod(
        method = "generateAndGetCurrentTaskFormOtherWareHouse(I)Lcom/minecolonies/api/colony/requestsystem/request/IRequest;",
        remap = false)
    private Object prts$lockGenerateOtherWarehouseTask(int maxSize, Operation<Object> original) {
        ReentrantLock lock = PrtsModConcurrency.resolveJobColonyRequestLock(this);
        if (lock == null) {
            return original.call(maxSize);
        }
        lock.lock();
        try {
            return original.call(maxSize);
        } finally {
            lock.unlock();
        }
    }

    @Coerce
    @WrapMethod(
        method = "pickMoreDeliveryTask(I)Lcom/minecolonies/api/colony/requestsystem/request/IRequest;",
        remap = false)
    private Object prts$lockPickMoreDeliveryTask(int maxSize, Operation<Object> original) {
        ReentrantLock lock = PrtsModConcurrency.resolveJobColonyRequestLock(this);
        if (lock == null) {
            return original.call(maxSize);
        }
        lock.lock();
        try {
            return original.call(maxSize);
        } finally {
            lock.unlock();
        }
    }

    @WrapMethod(method = "finishRequest(Z)V", remap = false)
    private void prts$lockFinishRequest(boolean success, Operation<Void> original) {
        ReentrantLock lock = PrtsModConcurrency.resolveJobColonyRequestLock(this);
        if (lock == null) {
            original.call(success);
            return;
        }
        lock.lock();
        try {
            original.call(success);
        } finally {
            lock.unlock();
        }
    }
}
