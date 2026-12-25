/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.ai;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Synchronizes MineColonies Pathfinding executor creation and scales its worker pool from 1 to
 * Math.clamp(cpus / 3, 2, 8) threads when parallel mod scheduling is enabled. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.entity.pathfinding.Pathfinding", remap = false)
public abstract class PrtsMineColoniesPathfindingPoolMixin {

    @Unique
    private static final Object prts$initLock = new Object();

    @Unique
    private static final Logger PRTS_PATH_LOG = LogManager.getLogger("PRTS-Pathfinding");
    @Unique
    private static final AtomicInteger PRTS_THREAD_ID = new AtomicInteger();

    @Final
    @Shadow(remap = false)
    private static ArrayBlockingQueue<Runnable> jobQueue;

    @Shadow(remap = false)
    private static ThreadPoolExecutor executor;

    @WrapMethod(method = "getExecutor()Ljava/util/concurrent/ThreadPoolExecutor;", remap = false)
    private static ThreadPoolExecutor prts$scaledPathfindingExecutor(Operation<ThreadPoolExecutor> original) {
        ThreadPoolExecutor existing = executor;
        if (existing != null) {
            return existing;
        }
        synchronized (prts$initLock) {
            if (executor != null) {
                return executor;
            }
            if (!KernelSettings.modParallel()) {
                return original.call();
            }
            int cpus = Runtime.getRuntime().availableProcessors();
            int threads = Math.clamp(cpus / 3, 2, 8);
            ThreadFactory factory = runnable -> {
                Thread t = new Thread(runnable, "Minecolonies Pathfinding Worker #" + PRTS_THREAD_ID.getAndIncrement());
                t.setDaemon(true);
                t.setUncaughtExceptionHandler((thread, err) ->
                    PRTS_PATH_LOG.error("Minecolonies Pathfinding Thread errored!", err));
                return t;
            };
            ThreadPoolExecutor created = new ThreadPoolExecutor(
                threads, threads, 300L, TimeUnit.SECONDS, jobQueue, factory);
            executor = created;
            return created;
        }
    }
}
