/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.UUID;

/** Preserves Create: Factory Controller blueprint injection on worker-built network summaries and
 * defers worker-originated production-pattern broadcast requests to the host post-wave flush. */
@LoadIfMod(modid = "createfactorycontroller", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "com.simibubi.create.content.logistics.packagerLink.LogisticsManager",
    priority = 1500,
    remap = false
)
public abstract class PrtsCfcLogisticsAugmentWorkerMixin {

    @Unique
    private static final Object prts$initLock = new Object();
    @Unique
    private static volatile boolean prts$augmentResolved;
    @Unique
    private static volatile MethodHandle prts$augmentInPlace;
    @Unique
    private static volatile Field prts$stacksByCountField;

    @Inject(
        method = "createSummaryOfNetwork(Ljava/util/UUID;)Lcom/simibubi/create/content/logistics/packager/InventorySummary;",
        at = @At("RETURN"),
        remap = false
    )
    private static void prts$augmentWorkerSummary(UUID network, CallbackInfoReturnable<Object> cir) {
        if (!KernelSettings.modParallel() || network == null) {
            return;
        }
        if (!(Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread) && !ModWaveScope.active()) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.isSameThread()) {
            return;
        }
        ServerLevel overworld = server.overworld();
        Object summary = cir.getReturnValue();
        if (overworld == null || summary == null) {
            return;
        }
        prts$ensureAugmentHandles(summary.getClass());
        MethodHandle augment = prts$augmentInPlace;
        if (augment == null) {
            return;
        }
        Field stacksByCount = prts$stacksByCountField;
        synchronized (summary) {
            try {
                augment.invokeExact(summary, network, overworld.getGameTime());
                if (stacksByCount != null) {
                    stacksByCount.set(summary, null);
                }
            } catch (Throwable ignored) {
                // Keep base inventory summary intact if addon reflection fails.
            }
        }
    }

    @WrapMethod(
        method = "broadcastPackageRequest(Ljava/util/UUID;Lcom/simibubi/create/content/logistics/packagerLink/LogisticallyLinkedBehaviour$RequestType;Lcom/simibubi/create/content/logistics/stockTicker/PackageOrderWithCrafts;Lcom/simibubi/create/content/logistics/packager/IdentifiedInventory;Ljava/lang/String;)Z",
        remap = false
    )
    private static boolean prts$deferWorkerPatternBroadcast(
        UUID freqId, @Coerce Object type, @Coerce Object order, @Coerce Object ignoredHandler,
        String address, Operation<Boolean> original) {
        if (KernelSettings.modParallel() && order != null) {
            ModWaveScope scope = ModWaveScope.current();
            if (scope != null) {
                MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
                if (server != null && !server.isSameThread()
                    && PrtsModConcurrency.containsCfcProductionPattern(order)) {
                    Object capturedPlan =
                        PrtsModConcurrency.captureClcPlanScope(order.getClass().getClassLoader());
                    scope.deferWorldSyncAction(() -> PrtsModConcurrency.runWithClcPlanScope(
                        capturedPlan, () -> original.call(freqId, type, order, ignoredHandler, address)));
                    return true;
                }
            }
        }
        return original.call(freqId, type, order, ignoredHandler, address);
    }

    @Unique
    private static void prts$ensureAugmentHandles(Class<?> summaryClass) {
        if (prts$augmentResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$augmentResolved) {
                return;
            }
            try {
                ClassLoader loader = summaryClass.getClassLoader();
                Class<?> augmentCls = Class.forName(
                    "io.github.nbcss.createfactorycontroller.content.production.OrderableStockAugment",
                    false, loader);
                prts$augmentInPlace = MethodHandles.publicLookup()
                    .unreflect(augmentCls.getMethod("augmentInPlace", summaryClass, UUID.class, long.class))
                    .asType(MethodType.methodType(void.class, Object.class, UUID.class, long.class));
                Field f = summaryClass.getDeclaredField("stacksByCount");
                f.setAccessible(true);
                prts$stacksByCountField = f;
            } catch (Throwable ignored) {
                prts$augmentInPlace = null;
                prts$stacksByCountField = null;
            } finally {
                prts$augmentResolved = true;
            }
        }
    }
}
