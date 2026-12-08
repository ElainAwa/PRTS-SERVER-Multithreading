/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.light.LightParallelRuntime;
import net.minecraft.Util;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.lighting.LightEngine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import javax.annotation.Nullable;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;

/**
 * Parallelizes independent block-light and sky-light solves inside {@link LevelLightEngine#runLightUpdates}
 * over the shared background executor when {@code chunk-parallel} is enabled and both engines have queued
 * work. Submitting directly to the background pool prevents world-generation slot saturation from stalling
 * dual-engine light solves, and disjoint storage keeps converged light values bit-identical.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(LevelLightEngine.class)
public abstract class PrtsLevelLightEngineMixin {

    @Shadow
    @Final
    @Nullable
    private LightEngine<?, ?> blockEngine;

    @Shadow
    @Final
    @Nullable
    private LightEngine<?, ?> skyEngine;

    @WrapMethod(method = "runLightUpdates")
    private int prts$runBlockAndSkyInParallel(Operation<Integer> original) {
        if (!KernelSettings.chunkParallel() || this.blockEngine == null || this.skyEngine == null) {
            return original.call();
        }
        ExecutorService background = Util.backgroundExecutor();
        if (background == null || background.isShutdown() || background.isTerminated()) {
            return original.call();
        }
        Executor submitter = task -> {
            if (background.isShutdown() || background.isTerminated()) {
                task.run();
                return;
            }
            try {
                background.execute(task);
            } catch (RuntimeException rejected) {
                task.run();
            }
        };
        return LightParallelRuntime.instance().runDualEngines(
            this.blockEngine::hasLightWork,
            this.blockEngine::runLightUpdates,
            this.skyEngine::hasLightWork,
            this.skyEngine::runLightUpdates,
            submitter);
    }
}
