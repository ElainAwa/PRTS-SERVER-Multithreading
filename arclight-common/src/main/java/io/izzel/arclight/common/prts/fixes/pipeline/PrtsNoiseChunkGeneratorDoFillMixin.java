/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.chunk.stage.UncheckedPaletteSetter;
import net.minecraft.core.Holder;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Eliminates per-block palette readback, fluid-state lookups, and incremental block counting inside
 * {@link NoiseBasedChunkGenerator#doFill} when {@code chunk-parallel} is enabled, then recomputes
 * exact section block and fluid counters once per populated section on return. Wrapping only the
 * inner section write preserves all mod injections into {@code doFill}.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class PrtsNoiseChunkGeneratorDoFillMixin {

    @Shadow
    @Final
    private Holder<NoiseGeneratorSettings> settings;

    @WrapOperation(
        method = {"createBiomes", "fillFromNoise"},
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/concurrent/CompletableFuture;supplyAsync(Ljava/util/function/Supplier;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"),
        require = 2)
    private <U> CompletableFuture<U> prts$inlineAsyncWhenOnColdWorker(
            Supplier<U> supplier,
            Executor executor,
            Operation<CompletableFuture<U>> original) {
        if (!ChunkParallelRuntime.isInlineGenActive()) {
            return original.call(supplier, executor);
        }
        try {
            return CompletableFuture.completedFuture(supplier.get());
        } catch (Throwable thrown) {
            return CompletableFuture.failedFuture(thrown);
        }
    }

    @SuppressWarnings("unchecked")
    @WrapOperation(
        method = "doFill",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;"),
        require = 1)
    private BlockState prts$fastPaletteWrite(
            LevelChunkSection section,
            int x,
            int y,
            int z,
            BlockState state,
            boolean useLocks,
            Operation<BlockState> original) {
        if (!KernelSettings.chunkParallelFast()) {
            return original.call(section, x, y, z, state, useLocks);
        }
        ((UncheckedPaletteSetter<BlockState>) (Object) section.getStates()).prts$setUnchecked(x, y, z, state);
        return Blocks.AIR.defaultBlockState();
    }

    @Inject(method = "doFill", at = @At("RETURN"), require = 1)
    private void prts$recalcFilledSections(
            Blender blender,
            StructureManager structureManager,
            RandomState randomState,
            ChunkAccess chunk,
            int minCellY,
            int cellCountY,
            CallbackInfoReturnable<ChunkAccess> cir) {
        if (!KernelSettings.chunkParallelFast() || cellCountY <= 0) {
            return;
        }
        int cellHeight = this.settings.value().noiseSettings().getCellHeight();
        int minBlockY = minCellY * cellHeight;
        int maxBlockY = (minCellY + cellCountY) * cellHeight - 1;
        int minSection = Math.max(0, chunk.getSectionIndex(minBlockY));
        int maxSection = Math.min(chunk.getSectionsCount() - 1, chunk.getSectionIndex(maxBlockY));
        for (int s = minSection; s <= maxSection; s++) {
            chunk.getSection(s).recalcBlockCounts();
        }
    }
}
