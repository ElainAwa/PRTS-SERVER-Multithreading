/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.google.common.cache.Cache;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency.LockCallbackDeferral;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/** Guards PackagerBlockEntity mutable queues and inventory actions with a per-instance lock at
 * priority 500, and tracks same-tick deferred order reservations so parallel FactoryPanels see
 * deducted stock and accurate backpressure without cross-island inventory extraction. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "com.simibubi.create.content.logistics.packager.PackagerBlockEntity",
    priority = 500,
    remap = false
)
public abstract class PrtsCreatePackagerConcurrentMixin extends BlockEntity
    implements PrtsModConcurrency.PackagerReservationBridge {

    @Unique
    private static final Object prts$initLock = new Object();

    @Unique
    private static volatile boolean prts$handlesResolved;
    @Unique
    private static volatile MethodHandle prts$getAvailableField;
    @Unique
    private static volatile MethodHandle prts$setAvailableField;
    @Unique
    private static volatile MethodHandle prts$getTargetInvField;
    @Unique
    private static volatile MethodHandle prts$invManipGetInventory;
    @Unique
    private static volatile MethodHandle prts$newInventorySummary;
    @Unique
    private static volatile MethodHandle prts$summaryCopy;
    @Unique
    private static volatile MethodHandle prts$summaryGetCountOf;
    @Unique
    private static volatile MethodHandle prts$summaryAdd;
    @Unique
    private static volatile MethodHandle prts$getLinkPos;
    @Unique
    private static volatile MethodHandle prts$notifyUpdate;
    @Unique
    private static volatile Class<?> prts$packagerLinkBeClass;
    @Unique
    private static volatile MethodHandle prts$linkBeBehaviour;
    @Unique
    private static volatile MethodHandle prts$behaviourFreqId;
    @Unique
    private static volatile Cache<UUID, Object> prts$summariesCache;
    @Unique
    private static volatile Cache<UUID, Object> prts$accurateSummariesCache;

    @Shadow(remap = false)
    public List<Object> queuedExitingPackages;

    @Shadow(remap = false)
    public abstract void flashLink();

    @Shadow(remap = false)
    public abstract void attemptToSend(List<Object> queuedRequests);

    @Shadow(remap = false)
    public abstract void triggerStockCheck();

    @Shadow(remap = false)
    public abstract void activate();

    @Unique
    private final ReentrantLock prts$packagerLock = new ReentrantLock();
    @Unique
    private final AtomicBoolean prts$stockCheckQueued = new AtomicBoolean();
    @Unique
    private final AtomicBoolean prts$activateQueued = new AtomicBoolean();
    @Unique
    private long prts$pendingOrderTick = Long.MIN_VALUE;
    @Unique
    private int prts$pendingOrderBatches;
    @Unique
    private boolean prts$reservationDirty;

    protected PrtsCreatePackagerConcurrentMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public ReentrantLock prts$packagerLock() {
        return this.prts$packagerLock;
    }

    @Override
    public Object prts$targetInventoryMutex() {
        return prts$getTargetInventoryMutex();
    }

    @Override
    public void prts$reservePendingOrder(long gameTime, int batchCount, List<ItemStack> items, int[] counts) {
        this.prts$packagerLock.lock();
        LockCallbackDeferral.enter();
        try {
            if (this.prts$pendingOrderTick != gameTime) {
                this.prts$pendingOrderBatches = 0;
                this.prts$pendingOrderTick = gameTime;
            }
            this.prts$pendingOrderBatches += Math.max(0, batchCount);
            this.prts$reservationDirty = true;
            prts$deductReservedSummaryLocked(items, counts);
            prts$invalidateLinkedNetworkCachesLocked();
        } finally {
            this.prts$packagerLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @Override
    public void prts$releasePendingOrder(long gameTime, int batchCount) {
        this.prts$packagerLock.lock();
        LockCallbackDeferral.enter();
        try {
            if (this.prts$pendingOrderTick == gameTime) {
                this.prts$pendingOrderBatches = Math.max(0, this.prts$pendingOrderBatches - Math.max(0, batchCount));
                if (this.prts$pendingOrderBatches == 0) {
                    this.prts$reservationDirty = false;
                }
            }
        } finally {
            this.prts$packagerLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public void prts$executeLockedOrderBatch(List<?> queuedRequests) {
        this.prts$packagerLock.lock();
        LockCallbackDeferral.enter();
        try {
            if (this.isRemoved() || this.level == null || this.level.isClientSide) {
                return;
            }
            List<Object> list = (List<Object>) queuedRequests;
            if (!list.isEmpty()) {
                this.flashLink();
            }
            for (int i = 0; i < 100; i++) {
                if (list.isEmpty()) {
                    break;
                }
                this.attemptToSend(list);
            }
            this.triggerStockCheck();
            prts$invokeNotifyUpdate();
        } finally {
            this.prts$packagerLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "tick()V", remap = false)
    private void prts$lockedTick(Operation<Void> original) {
        this.prts$packagerLock.lock();
        LockCallbackDeferral.enter();
        try {
            prts$expireStaleReservationLocked();
            original.call();
        } finally {
            this.prts$packagerLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "lazyTick()V", remap = false)
    private void prts$lockedLazyTick(Operation<Void> original) {
        this.prts$packagerLock.lock();
        LockCallbackDeferral.enter();
        try {
            prts$expireStaleReservationLocked();
            original.call();
        } finally {
            this.prts$packagerLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "triggerStockCheck()V", remap = false)
    private void prts$deferredTriggerStockCheck(Operation<Void> original) {
        if (LockCallbackDeferral.hasOuterLock() && !this.prts$packagerLock.isHeldByCurrentThread()) {
            prts$queueDeferredStockCheck();
            return;
        }
        original.call();
    }

    @WrapMethod(
        method = "getAvailableItems()Lcom/simibubi/create/content/logistics/packager/InventorySummary;",
        remap = false
    )
    @Coerce
    private Object prts$lockedGetAvailableItems(Operation<Object> original) {
        if (LockCallbackDeferral.hasOuterLock() && !this.prts$packagerLock.isHeldByCurrentThread()) {
            if (!this.prts$packagerLock.tryLock()) {
                prts$queueDeferredStockCheck();
                Object fallback = prts$snapshotOrEmptySummary();
                if (fallback != null) {
                    return fallback;
                }
                this.prts$packagerLock.lock();
            }
        } else {
            this.prts$packagerLock.lock();
        }
        LockCallbackDeferral.enter();
        try {
            prts$expireStaleReservationLocked();
            return original.call();
        } finally {
            this.prts$packagerLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(
        method = "isTooBusyFor(Lcom/simibubi/create/content/logistics/packagerLink/LogisticallyLinkedBehaviour$RequestType;)Z",
        remap = false
    )
    private boolean prts$lockedIsTooBusyFor(@Coerce Object type, Operation<Boolean> original) {
        if (LockCallbackDeferral.hasOuterLock() && !this.prts$packagerLock.isHeldByCurrentThread()) {
            if (!this.prts$packagerLock.tryLock()) {
                return true;
            }
        } else {
            this.prts$packagerLock.lock();
        }
        LockCallbackDeferral.enter();
        try {
            prts$expireStaleReservationLocked();
            int pending = this.prts$pendingOrderBatches;
            if (pending <= 0) {
                return original.call(type);
            }
            int queue = (this.queuedExitingPackages == null ? 0 : this.queuedExitingPackages.size()) + pending;
            String name = type instanceof Enum<?> e ? e.name() : "";
            int limit = switch (name) {
                case "PLAYER" -> 50;
                case "REDSTONE" -> 20;
                default -> 10;
            };
            return queue >= limit;
        } finally {
            this.prts$packagerLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "attemptToSend(Ljava/util/List;)V", remap = false)
    private void prts$lockedAttemptToSend(List<Object> queuedRequests, Operation<Void> original) {
        if (LockCallbackDeferral.hasOuterLock() && !this.prts$packagerLock.isHeldByCurrentThread()) {
            if (!this.prts$packagerLock.tryLock()) {
                return;
            }
        } else {
            this.prts$packagerLock.lock();
        }
        LockCallbackDeferral.enter();
        try {
            Object vaultMutex = prts$getTargetInventoryMutex();
            if (vaultMutex != null) {
                synchronized (vaultMutex) {
                    original.call(queuedRequests);
                }
            } else {
                original.call(queuedRequests);
            }
        } finally {
            this.prts$packagerLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "unwrapBox(Lnet/minecraft/world/item/ItemStack;Z)Z", remap = false)
    private boolean prts$lockedUnwrapBox(ItemStack box, boolean simulate, Operation<Boolean> original) {
        if (LockCallbackDeferral.hasOuterLock() && !this.prts$packagerLock.isHeldByCurrentThread()) {
            if (!this.prts$packagerLock.tryLock()) {
                return false;
            }
        } else {
            this.prts$packagerLock.lock();
        }
        LockCallbackDeferral.enter();
        try {
            Object vaultMutex = prts$getTargetInventoryMutex();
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
            this.prts$packagerLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "activate()V", remap = false)
    private void prts$lockedActivate(Operation<Void> original) {
        if (LockCallbackDeferral.hasOuterLock() && !this.prts$packagerLock.isHeldByCurrentThread()) {
            prts$queueDeferredActivate();
            return;
        }
        this.prts$packagerLock.lock();
        LockCallbackDeferral.enter();
        try {
            original.call();
        } finally {
            this.prts$packagerLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "clearContent()V", remap = false)
    private void prts$lockedClearContent(Operation<Void> original) {
        this.prts$packagerLock.lock();
        LockCallbackDeferral.enter();
        try {
            original.call();
        } finally {
            this.prts$packagerLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "destroy()V", remap = false)
    private void prts$lockedDestroy(Operation<Void> original) {
        this.prts$packagerLock.lock();
        LockCallbackDeferral.enter();
        try {
            original.call();
        } finally {
            this.prts$packagerLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "write(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V", remap = false)
    private void prts$lockedWrite(
        CompoundTag compound, HolderLookup.Provider registries, boolean clientPacket, Operation<Void> original) {
        this.prts$packagerLock.lock();
        LockCallbackDeferral.enter();
        try {
            original.call(compound, registries, clientPacket);
        } finally {
            this.prts$packagerLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V", remap = false)
    private void prts$lockedRead(
        CompoundTag compound, HolderLookup.Provider registries, boolean clientPacket, Operation<Void> original) {
        this.prts$packagerLock.lock();
        LockCallbackDeferral.enter();
        try {
            this.prts$pendingOrderBatches = 0;
            this.prts$reservationDirty = false;
            original.call(compound, registries, clientPacket);
        } finally {
            this.prts$packagerLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @Unique
    private void prts$queueDeferredStockCheck() {
        LockCallbackDeferral.deferFlagReset(this.prts$stockCheckQueued, () -> {
            if (!this.isRemoved()) {
                this.triggerStockCheck();
            }
        });
    }

    @Unique
    private void prts$queueDeferredActivate() {
        LockCallbackDeferral.deferFlagReset(this.prts$activateQueued, () -> {
            if (!this.isRemoved()) {
                this.activate();
            }
        });
    }

    @Unique
    private Object prts$snapshotOrEmptySummary() {
        prts$ensureHandles(this.getClass());
        try {
            if (prts$getAvailableField != null) {
                Object existing = prts$getAvailableField.invokeExact((Object) this);
                if (existing != null) {
                    return existing;
                }
            }
            if (prts$newInventorySummary != null) {
                return prts$newInventorySummary.invokeExact();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Unique
    private Object prts$getTargetInventoryMutex() {
        prts$ensureHandles(this.getClass());
        if (prts$getTargetInvField == null || prts$invManipGetInventory == null) {
            return null;
        }
        try {
            Object targetManip = prts$getTargetInvField.invokeExact((Object) this);
            if (targetManip == null) {
                return null;
            }
            Object inv = prts$invManipGetInventory.invokeExact(targetManip);
            if (inv instanceof PrtsModConcurrency.InventoryMutexBridge bridge) {
                return bridge.prts$inventoryMutex();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Unique
    private void prts$expireStaleReservationLocked() {
        if (this.level == null) {
            return;
        }
        long now = this.level.getGameTime();
        if (this.prts$pendingOrderTick != now && (this.prts$pendingOrderBatches > 0 || this.prts$reservationDirty)) {
            this.prts$pendingOrderBatches = 0;
            this.prts$reservationDirty = false;
            prts$ensureHandles(this.getClass());
            MethodHandle setAvail = prts$setAvailableField;
            if (setAvail != null) {
                try {
                    setAvail.invokeExact((Object) this, (Object) null);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    @Unique
    private void prts$deductReservedSummaryLocked(List<ItemStack> items, int[] counts) {
        if (items == null || items.isEmpty() || counts == null) {
            return;
        }
        prts$ensureHandles(this.getClass());
        if (prts$getAvailableField == null || prts$setAvailableField == null
            || prts$summaryCopy == null || prts$summaryGetCountOf == null || prts$summaryAdd == null) {
            return;
        }
        try {
            Object current = prts$getAvailableField.invokeExact((Object) this);
            if (current == null) {
                return;
            }
            Object updated = prts$summaryCopy.invokeExact(current);
            int n = Math.min(items.size(), counts.length);
            for (int i = 0; i < n; i++) {
                ItemStack stack = items.get(i);
                int want = counts[i];
                if (stack == null || stack.isEmpty() || want <= 0) {
                    continue;
                }
                int have = (int) prts$summaryGetCountOf.invokeExact(updated, stack);
                int deduct = Math.min(have, want);
                if (deduct > 0) {
                    prts$summaryAdd.invokeExact(updated, stack, -deduct);
                }
            }
            prts$setAvailableField.invokeExact((Object) this, updated);
        } catch (Throwable ignored) {
        }
    }

    @Unique
    private void prts$invalidateLinkedNetworkCachesLocked() {
        if (this.level == null) {
            return;
        }
        prts$ensureHandles(this.getClass());
        if (prts$getLinkPos == null || prts$packagerLinkBeClass == null
            || prts$linkBeBehaviour == null || prts$behaviourFreqId == null) {
            return;
        }
        try {
            BlockPos linkPos = (BlockPos) prts$getLinkPos.invokeExact((Object) this);
            if (linkPos == null || !this.level.isLoaded(linkPos)) {
                return;
            }
            BlockEntity be = this.level.getBlockEntity(linkPos);
            if (be == null || !prts$packagerLinkBeClass.isInstance(be)) {
                return;
            }
            Object behaviour = prts$linkBeBehaviour.invokeExact((Object) be);
            if (behaviour == null) {
                return;
            }
            UUID freqId = (UUID) prts$behaviourFreqId.invokeExact(behaviour);
            if (freqId == null) {
                return;
            }
            Cache<UUID, Object> summaries = prts$summariesCache;
            if (summaries != null) {
                summaries.invalidate(freqId);
            }
            Cache<UUID, Object> accurate = prts$accurateSummariesCache;
            if (accurate != null) {
                accurate.invalidate(freqId);
            }
        } catch (Throwable ignored) {
        }
    }

    @Unique
    private void prts$invokeNotifyUpdate() {
        prts$ensureHandles(this.getClass());
        MethodHandle notify = prts$notifyUpdate;
        if (notify == null) {
            return;
        }
        try {
            notify.invokeExact((Object) this);
        } catch (RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new RuntimeException(ex);
        }
    }

    @Unique
    @SuppressWarnings("unchecked")
    private static void prts$ensureHandles(Class<?> ownerClass) {
        if (prts$handlesResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$handlesResolved) {
                return;
            }
            try {
                ClassLoader loader = ownerClass.getClassLoader();
                MethodHandles.Lookup lookup = MethodHandles.lookup();
                Class<?> packagerClass = Class.forName(
                    "com.simibubi.create.content.logistics.packager.PackagerBlockEntity", false, loader);
                Class<?> summaryClass = Class.forName(
                    "com.simibubi.create.content.logistics.packager.InventorySummary", false, loader);
                Class<?> invManipClass = Class.forName(
                    "com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour",
                    false, loader);
                Class<?> linkBeClass = Class.forName(
                    "com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity", false, loader);
                Class<?> linkBehClass = Class.forName(
                    "com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour", false, loader);
                Class<?> logMgrClass = Class.forName(
                    "com.simibubi.create.content.logistics.packagerLink.LogisticsManager", false, loader);

                Field fTarget = packagerClass.getField("targetInventory");
                prts$getTargetInvField = lookup.unreflectGetter(fTarget)
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$invManipGetInventory = lookup.unreflect(invManipClass.getMethod("getInventory"))
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$newInventorySummary = MethodHandles.publicLookup()
                    .findConstructor(summaryClass, MethodType.methodType(void.class))
                    .asType(MethodType.methodType(Object.class));

                Field fAvail = packagerClass.getDeclaredField("availableItems");
                fAvail.setAccessible(true);
                prts$getAvailableField = lookup.unreflectGetter(fAvail)
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$setAvailableField = lookup.unreflectSetter(fAvail)
                    .asType(MethodType.methodType(void.class, Object.class, Object.class));

                prts$summaryCopy = lookup.unreflect(summaryClass.getMethod("copy"))
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$summaryGetCountOf = lookup.unreflect(summaryClass.getMethod("getCountOf", ItemStack.class))
                    .asType(MethodType.methodType(int.class, Object.class, ItemStack.class));
                prts$summaryAdd = lookup.unreflect(summaryClass.getMethod("add", ItemStack.class, int.class))
                    .asType(MethodType.methodType(void.class, Object.class, ItemStack.class, int.class));

                Method mLinkPos = packagerClass.getDeclaredMethod("getLinkPos");
                mLinkPos.setAccessible(true);
                prts$getLinkPos = lookup.unreflect(mLinkPos)
                    .asType(MethodType.methodType(BlockPos.class, Object.class));
                prts$notifyUpdate = lookup.unreflect(packagerClass.getMethod("notifyUpdate"))
                    .asType(MethodType.methodType(void.class, Object.class));

                prts$packagerLinkBeClass = linkBeClass;
                prts$linkBeBehaviour = lookup.unreflectGetter(linkBeClass.getField("behaviour"))
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$behaviourFreqId = lookup.unreflectGetter(linkBehClass.getField("freqId"))
                    .asType(MethodType.methodType(UUID.class, Object.class));

                prts$summariesCache = (Cache<UUID, Object>) logMgrClass.getField("SUMMARIES").get(null);
                prts$accurateSummariesCache =
                    (Cache<UUID, Object>) logMgrClass.getField("ACCURATE_SUMMARIES").get(null);
            } catch (Throwable ignored) {
                prts$notifyUpdate = null;
            } finally {
                prts$handlesResolved = true;
            }
        }
    }
}
