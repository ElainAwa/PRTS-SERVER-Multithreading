/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModCircuitBreaker;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.region.RegionBudgetScheduler;
import io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime;
import net.minecraft.CrashReport;
import net.minecraft.CrashReportCategory;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/** Tracks active tick bounds for worker spin budgets, flushes batched intra-chunk player moves,
 * launches MultiWorldTickRuntime's concurrent world-local phase, and preserves the primary
 * world-tick crash if report enrichment fails. */
@Mixin(MinecraftServer.class)
public abstract class PrtsMultiWorldTickChildrenMixin {

    @Unique
    private static final Logger PRTS$LOGGER = LogManager.getLogger(PrtsMultiWorldTickChildrenMixin.class);

    @WrapMethod(method = "tickChildren(Ljava/util/function/BooleanSupplier;)V")
    private void prts$trackWorkerPoolTickActive(BooleanSupplier hasTimeLeft, Operation<Void> original) {
        boolean recordWall = KernelSettings.entityOrChunkParallelFast();
        if (recordWall || KernelSettings.modParallel()) {
            ModCircuitBreaker.onServerTick(((MinecraftServer) (Object) this).getTickCount());
        }
        long tickStart = recordWall ? System.nanoTime() : 0L;
        WorkerPool pool = SharedRuntime.shared().pool();
        if (pool != null) {
            pool.setTickActive(true);
        }
        try {
            original.call(hasTimeLeft);
        } finally {
            if (recordWall && tickStart != 0L) {
                RegionBudgetScheduler.recordGlobalTickWallClock(System.nanoTime() - tickStart);
            }
            WorkerPool current = SharedRuntime.shared().pool();
            if (current != null) {
                current.setTickActive(false);
            }
            if (pool != null && pool != current) {
                pool.setTickActive(false);
            }
        }
    }

    @Inject(method = "tickChildren(Ljava/util/function/BooleanSupplier;)V",
        at = @At(value = "CONSTANT", args = "stringValue=levels"))
    private void prts$runMultiWorldPreTick(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        PlayerRegionParallelRuntime.flushAllMoves();
        MultiWorldTickRuntime.runParallelWorldPreTick((MinecraftServer) (Object) this, hasTimeLeft);
    }

    @Inject(method = "tickChildren(Ljava/util/function/BooleanSupplier;)V", at = @At("RETURN"))
    private void prts$drainDeferredChunkEventsAfterTick(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        OwnerReadDemand.drainDeferredLifecycleEvents();
    }

    @WrapOperation(method = "tickChildren(Ljava/util/function/BooleanSupplier;)V",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;fillReportDetails(Lnet/minecraft/CrashReport;)Lnet/minecraft/CrashReportCategory;"))
    private CrashReportCategory prts$preservePrimaryCrashOnFillFailure(
        ServerLevel level, CrashReport report, Operation<CrashReportCategory> original) {
        try {
            return original.call(level, report);
        } catch (Throwable secondary) {
            Throwable primary = report != null ? report.getException() : null;
            PRTS$LOGGER.error("Secondary failure while filling crash report details for world {}",
                level != null ? level.dimension().location() : "unknown", secondary);
            if (primary != null) {
                PRTS$LOGGER.error("Preserved primary world-tick exception:", primary);
                if (primary != secondary) {
                    primary.addSuppressed(secondary);
                }
            }
            if (report != null) {
                return null;
            }
            throw secondary;
        }
    }
}
