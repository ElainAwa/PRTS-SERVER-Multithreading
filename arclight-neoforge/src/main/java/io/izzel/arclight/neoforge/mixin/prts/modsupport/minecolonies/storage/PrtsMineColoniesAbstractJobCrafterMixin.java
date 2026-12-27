/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.storage;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.concurrent.locks.ReentrantLock;

/** Serializes crafter task transitions under a two-tier acyclic lock order: colony request lock
 * around request-manager reads/updates and a pure job-local leaf lock around queue migrations. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.jobs.AbstractJobCrafter", remap = false)
public abstract class PrtsMineColoniesAbstractJobCrafterMixin {

    @Unique
    private final Object prts$taskLeafLock = new Object();

    @Coerce
    @WrapMethod(
        method = "getCurrentTask()Lcom/minecolonies/api/colony/requestsystem/request/IRequest;",
        remap = false)
    private Object prts$lockGetCurrentTask(Operation<Object> original) {
        ReentrantLock lock = PrtsModConcurrency.resolveJobColonyRequestLock(this);
        if (lock == null) {
            return original.call();
        }
        lock.lock();
        try {
            return original.call();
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

    @WrapMethod(
        method = "onTaskBeingScheduled(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)V",
        remap = false)
    private void prts$leafLockScheduled(@Coerce Object token, Operation<Void> original) {
        synchronized (this.prts$taskLeafLock) {
            original.call(token);
        }
    }

    @WrapMethod(
        method = "onTaskBeingResolved(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)V",
        remap = false)
    private void prts$leafLockResolved(@Coerce Object token, Operation<Void> original) {
        synchronized (this.prts$taskLeafLock) {
            original.call(token);
        }
    }

    @WrapMethod(
        method = "onTaskDeletion(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)V",
        remap = false)
    private void prts$leafLockDeletion(@Coerce Object token, Operation<Void> original) {
        synchronized (this.prts$taskLeafLock) {
            original.call(token);
        }
    }
}
