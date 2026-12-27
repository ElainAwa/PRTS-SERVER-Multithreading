/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.neoforge.items;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency.LockCallbackDeferral;
import net.neoforged.neoforge.items.VanillaInventoryCodeHooks;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

/** Guards NeoForge VanillaInventoryCodeHooks capability transfers against concurrent simulate-and-move
 * duplication on shared multi-block wrappers and serializes worker modded transfers safely. */
@Mixin(value = VanillaInventoryCodeHooks.class, remap = false)
public abstract class PrtsVanillaInventoryHooksParallelGuardMixin {

    @Unique
    private static final Object[] prts$stripedModTransferLocks = prts$createStripedLocks();

    @Unique
    private static Object[] prts$createStripedLocks() {
        Object[] locks = new Object[64];
        for (int i = 0; i < locks.length; i++) {
            locks[i] = new Object();
        }
        return locks;
    }

    @WrapOperation(
        method = {
            "insertHook(Lnet/minecraft/world/level/block/entity/HopperBlockEntity;)Z",
            "extractHook(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/entity/Hopper;)Ljava/lang/Boolean;",
            "dropperInsertHook(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/DispenserBlockEntity;ILnet/minecraft/world/item/ItemStack;)Z",
            "insertCrafterOutput(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/CrafterBlockEntity;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"
        },
        at = @At(value = "INVOKE", target = "Ljava/util/Optional;map(Ljava/util/function/Function;)Ljava/util/Optional;"),
        remap = false
    )
    private static Optional<Object> prts$serializeModdedItemHandlerTransfer(
        Optional<Object> optional, Function<Object, Object> mapper, Operation<Optional<Object>> original) {
        if (optional.isEmpty()) {
            return original.call(optional, mapper);
        }
        Object entry = optional.get();
        if (!(entry instanceof Pair<?, ?> pair)) {
            return original.call(optional, mapper);
        }
        Object handler = pair.getLeft();
        Object destination = pair.getRight();

        if (handler instanceof PrtsModConcurrency.InventoryMutexBridge invBridge) {
            Object mutex = invBridge.prts$inventoryMutex();
            if (mutex != null) {
                LockCallbackDeferral.enter();
                try {
                    synchronized (mutex) {
                        return original.call(optional, mapper);
                    }
                } finally {
                    LockCallbackDeferral.exitAndDrain();
                }
            }
        }

        if (handler instanceof PrtsModConcurrency.PackagerHandlerLockBridge pkgHandler) {
            PrtsModConcurrency.PackagerReservationBridge pkg = pkgHandler.prts$packagerBridge();
            if (pkg != null) {
                ReentrantLock lock = pkg.prts$packagerLock();
                boolean acquired;
                if (!LockCallbackDeferral.hasOuterLock() || lock.isHeldByCurrentThread()) {
                    lock.lock();
                    acquired = true;
                } else {
                    acquired = lock.tryLock();
                }
                if (acquired) {
                    LockCallbackDeferral.enter();
                    try {
                        Object vaultMutex = pkg.prts$targetInventoryMutex();
                        if (vaultMutex != null) {
                            synchronized (vaultMutex) {
                                return original.call(optional, mapper);
                            }
                        }
                        return original.call(optional, mapper);
                    } finally {
                        lock.unlock();
                        LockCallbackDeferral.exitAndDrain();
                    }
                }
                return original.call(optional, mapper);
            }
        }

        boolean hostPumped = OwnerUnitPermit.hasHostPumpedWorkerLease();
        boolean inModWave = ModWaveScope.active();
        if ((hostPumped || inModWave) && prts$isModdedTransferTarget(handler, destination)) {
            if (hostPumped && !inModWave
                    && !OwnerReadDemand.isMultiWorldBarrierActive() && OwnerHostEventDispatch.active()) {
                return OwnerHostEventDispatch.callOnHost(() -> original.call(optional, mapper));
            }
            Object key = destination != null ? destination : handler;
            Object stripe = prts$stripedModTransferLocks[(System.identityHashCode(key) & 0x7fffffff) & 63];
            LockCallbackDeferral.enter();
            try {
                synchronized (stripe) {
                    return original.call(optional, mapper);
                }
            } finally {
                LockCallbackDeferral.exitAndDrain();
            }
        }
        return original.call(optional, mapper);
    }

    @Unique
    private static boolean prts$isModdedTransferTarget(Object handler, Object destination) {
        if (destination != null && !destination.getClass().getName().startsWith("net.minecraft.")) {
            return true;
        }
        if (handler != null) {
            String name = handler.getClass().getName();
            return !name.startsWith("net.minecraft.")
                && !name.startsWith("net.neoforged.neoforge.items.wrapper.");
        }
        return false;
    }
}
