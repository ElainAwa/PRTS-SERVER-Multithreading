/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency.LockCallbackDeferral;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/** Protects RepackagerBlockEntity overrides of unwrapBox and attemptToSend under the inherited
 * packager lock and shared target inventory mutex so dual repackagers cannot duplicate or drop boxes. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "com.simibubi.create.content.logistics.packager.repackager.RepackagerBlockEntity",
    priority = 500,
    remap = false
)
public abstract class PrtsCreateRepackagerConcurrentMixin {

    @WrapMethod(method = "unwrapBox(Lnet/minecraft/world/item/ItemStack;Z)Z", remap = false)
    private boolean prts$lockedRepackagerUnwrapBox(ItemStack box, boolean simulate, Operation<Boolean> original) {
        if (!((Object) this instanceof PrtsModConcurrency.PackagerReservationBridge bridge)) {
            return original.call(box, simulate);
        }
        ReentrantLock lock = bridge.prts$packagerLock();
        if (LockCallbackDeferral.hasOuterLock() && !lock.isHeldByCurrentThread()) {
            if (!lock.tryLock()) {
                return false;
            }
        } else {
            lock.lock();
        }
        LockCallbackDeferral.enter();
        try {
            Object vaultMutex = bridge.prts$targetInventoryMutex();
            if (vaultMutex != null) {
                synchronized (vaultMutex) {
                    if (!simulate && !original.call(box, true)) {
                        return false;
                    }
                    return original.call(box, simulate);
                }
            }
            return original.call(box, simulate);
        } finally {
            lock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "attemptToSend(Ljava/util/List;)V", remap = false)
    private void prts$lockedRepackagerAttemptToSend(List<Object> queuedRequests, Operation<Void> original) {
        if (!((Object) this instanceof PrtsModConcurrency.PackagerReservationBridge bridge)) {
            original.call(queuedRequests);
            return;
        }
        ReentrantLock lock = bridge.prts$packagerLock();
        if (LockCallbackDeferral.hasOuterLock() && !lock.isHeldByCurrentThread()) {
            if (!lock.tryLock()) {
                return;
            }
        } else {
            lock.lock();
        }
        LockCallbackDeferral.enter();
        try {
            Object vaultMutex = bridge.prts$targetInventoryMutex();
            if (vaultMutex != null) {
                synchronized (vaultMutex) {
                    original.call(queuedRequests);
                }
            } else {
                original.call(queuedRequests);
            }
        } finally {
            lock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }
}
