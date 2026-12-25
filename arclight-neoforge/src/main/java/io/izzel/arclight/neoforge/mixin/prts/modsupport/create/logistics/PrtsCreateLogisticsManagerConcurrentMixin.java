/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.google.common.collect.Multimap;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Prevents cross-island inventory extraction and Packager queue races during parallel waves by
 * pre-reserving order counts under each target Packager lock and deferring actual extraction and
 * world updates to the host post-wave flush in the exact same tick. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packagerLink.LogisticsManager", remap = false)
public abstract class PrtsCreateLogisticsManagerConcurrentMixin {

    @Unique
    private static final Object prts$initLock = new Object();

    @Unique
    private static volatile boolean prts$reqHandlesResolved;
    @Unique
    private static volatile MethodHandle prts$reqItem;
    @Unique
    private static volatile MethodHandle prts$reqCount;

    @WrapMethod(
        method = "performPackageRequests(Lcom/google/common/collect/Multimap;)V",
        remap = false
    )
    private static void prts$safePerformPackageRequests(
        Multimap<Object, Object> requests, Operation<Void> original) {
        if (requests == null || requests.isEmpty()) {
            return;
        }
        ModWaveScope scope = ModWaveScope.current();
        Map<Object, Collection<Object>> asMap = requests.asMap();
        for (Object packager : asMap.keySet()) {
            if (!(packager instanceof PrtsModConcurrency.PackagerReservationBridge)) {
                if (scope != null) {
                    scope.deferPostAction(() -> original.call(requests));
                } else {
                    original.call(requests);
                }
                return;
            }
        }
        if (scope == null) {
            for (Map.Entry<Object, Collection<Object>> entry : asMap.entrySet()) {
                PrtsModConcurrency.PackagerReservationBridge bridge =
                    (PrtsModConcurrency.PackagerReservationBridge) entry.getKey();
                bridge.prts$executeLockedOrderBatch(new ArrayList<>(entry.getValue()));
            }
            return;
        }

        for (Map.Entry<Object, Collection<Object>> entry : asMap.entrySet()) {
            Object packager = entry.getKey();
            ArrayList<Object> queuedRequests = new ArrayList<>(entry.getValue());
            if (queuedRequests.isEmpty()) {
                continue;
            }
            PrtsModConcurrency.PackagerReservationBridge bridge =
                (PrtsModConcurrency.PackagerReservationBridge) packager;
            long gameTime = (packager instanceof BlockEntity be && be.getLevel() != null)
                ? be.getLevel().getGameTime() : 0L;
            int batchCount = queuedRequests.size();
            List<ItemStack> items = new ArrayList<>(batchCount);
            int[] counts = new int[batchCount];
            prts$extractRequestedItems(queuedRequests, items, counts);
            bridge.prts$reservePendingOrder(gameTime, batchCount, items, counts);
            scope.deferWorldSyncAction(() -> {
                try {
                    bridge.prts$executeLockedOrderBatch(queuedRequests);
                } finally {
                    bridge.prts$releasePendingOrder(gameTime, batchCount);
                }
            });
        }
    }

    @Unique
    private static void prts$extractRequestedItems(
        List<Object> queuedRequests, List<ItemStack> itemsOut, int[] countsOut) {
        Object first = queuedRequests.get(0);
        if (first == null) {
            return;
        }
        prts$ensureReqHandles(first.getClass());
        MethodHandle getItem = prts$reqItem;
        MethodHandle getCount = prts$reqCount;
        if (getItem == null || getCount == null) {
            return;
        }
        for (int i = 0; i < queuedRequests.size(); i++) {
            Object req = queuedRequests.get(i);
            if (req == null) {
                itemsOut.add(ItemStack.EMPTY);
                countsOut[i] = 0;
                continue;
            }
            try {
                ItemStack stack = (ItemStack) getItem.invokeExact(req);
                int count = (int) getCount.invokeExact(req);
                itemsOut.add(stack != null ? stack : ItemStack.EMPTY);
                countsOut[i] = count;
            } catch (Throwable ignored) {
                itemsOut.add(ItemStack.EMPTY);
                countsOut[i] = 0;
            }
        }
    }

    @Unique
    private static void prts$ensureReqHandles(Class<?> reqClass) {
        if (prts$reqHandlesResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$reqHandlesResolved) {
                return;
            }
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                prts$reqItem = lookup.unreflect(reqClass.getMethod("item"))
                    .asType(MethodType.methodType(ItemStack.class, Object.class));
                prts$reqCount = lookup.unreflect(reqClass.getMethod("getCount"))
                    .asType(MethodType.methodType(int.class, Object.class));
            } catch (Throwable ignored) {
                prts$reqItem = null;
                prts$reqCount = null;
            } finally {
                prts$reqHandlesResolved = true;
            }
        }
    }
}
