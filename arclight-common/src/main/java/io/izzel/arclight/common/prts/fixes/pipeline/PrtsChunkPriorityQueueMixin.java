/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.mojang.datafixers.util.Either;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkColdExecutor;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.chunk.PlayerFlightPredictor;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ChunkTaskPriorityQueue;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Selects the highest-priority forward-corridor chunk when popping from a concurrency-throttled
 * {@link ChunkTaskPriorityQueue} (the player-ticket throttler) during fast directional flight.
 * Falls back unchanged to vanilla FIFO bucket popping whenever no player is flying fast or the
 * queue is unthrottled.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(ChunkTaskPriorityQueue.class)
public abstract class PrtsChunkPriorityQueueMixin<T> implements ChunkParallelRuntime.WorldScopedQueue {

    @Shadow
    @Final
    private List<Long2ObjectLinkedOpenHashMap<List<Optional<T>>>> taskQueue;

    @Shadow
    private volatile int firstQueue;

    @Shadow
    @Final
    private LongSet acquired;

    @Shadow
    @Final
    private int maxTasks;

    @Shadow
    public abstract boolean hasWork();

    @Shadow
    private Runnable acquire(long pos) {
        throw new AssertionError();
    }

    @Unique
    private volatile String prts$worldId;

    @Override
    public void prts$bindWorldId(String worldId) {
        this.prts$worldId = worldId;
    }

    @Unique
    private static final int PRTS_COLD_QUEUE_HIGH_WATER =
        Math.max(64, Math.max(2, Runtime.getRuntime().availableProcessors()) * 3);

    @Unique
    private static final int PRTS_COLD_BACKPRESSURE_FLOOR = 24;

    @Inject(method = "pop", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$popDirectionalForwardFirst(CallbackInfoReturnable<Stream<Either<T, Runnable>>> cir) {
        if (this.maxTasks == Integer.MAX_VALUE || !KernelSettings.chunkParallelFast()) {
            return;
        }
        int effectiveMax = this.maxTasks;
        ChunkColdExecutor cold = KernelModule.instance().chunkColdExecutor();
        if (cold != null && cold.queued() >= PRTS_COLD_QUEUE_HIGH_WATER) {
            effectiveMax = Math.min(effectiveMax, PRTS_COLD_BACKPRESSURE_FLOOR);
        }
        if (this.acquired.size() >= effectiveMax) {
            cir.setReturnValue(null);
            return;
        }
        String worldId = this.prts$worldId;
        if (worldId == null) {
            return;
        }
        PlayerFlightPredictor predictor = PlayerFlightPredictor.instance();
        if (!predictor.hasFastFlight(worldId)) {
            return;
        }
        if (!this.hasWork()) {
            cir.setReturnValue(null);
            return;
        }
        int bestQueueIdx = -1;
        long bestPos = 0L;
        int bestScore = Integer.MAX_VALUE;
        int queueCount = this.taskQueue.size();
        for (int q = this.firstQueue; q < queueCount; q++) {
            Long2ObjectLinkedOpenHashMap<List<Optional<T>>> bucket = this.taskQueue.get(q);
            if (bucket.isEmpty()) {
                continue;
            }
            LongIterator it = bucket.keySet().iterator();
            while (it.hasNext()) {
                long pos = it.nextLong();
                int score = predictor.scoreAdmissionForWorld(worldId, ChunkPos.getX(pos), ChunkPos.getZ(pos));
                if (score < bestScore) {
                    bestScore = score;
                    bestPos = pos;
                    bestQueueIdx = q;
                    if (score <= 36) {
                        break;
                    }
                }
            }
            if (bestScore <= 36) {
                break;
            }
        }
        if (bestQueueIdx < 0) {
            cir.setReturnValue(null);
            return;
        }
        Long2ObjectLinkedOpenHashMap<List<Optional<T>>> chosenBucket = this.taskQueue.get(bestQueueIdx);
        List<Optional<T>> list = chosenBucket.remove(bestPos);
        if (list == null) {
            return;
        }
        while (this.hasWork() && this.taskQueue.get(this.firstQueue).isEmpty()) {
            this.firstQueue++;
        }
        final long poppedPos = bestPos;
        cir.setReturnValue(list.stream().map(opt ->
            opt.<Either<T, Runnable>>map(Either::left).orElseGet(() -> Either.right(this.acquire(poppedPos)))));
    }
}
