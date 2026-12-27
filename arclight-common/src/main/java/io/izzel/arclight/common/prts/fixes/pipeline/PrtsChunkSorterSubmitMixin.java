/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import io.izzel.arclight.common.prts.kernel.sites.ChunkPipelineWriteTap;
import io.izzel.arclight.common.prts.kernel.sites.WriteTapContext;
import io.izzel.arclight.common.prts.support.PrtsChunkSorterSubmit;
import io.izzel.arclight.common.prts.support.PrtsPipelineBatches;
import net.minecraft.server.level.ChunkTaskPriorityQueue;
import net.minecraft.server.level.ChunkTaskPriorityQueueSorter;
import net.minecraft.util.Unit;
import net.minecraft.util.thread.ProcessorHandle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.function.Function;
import java.util.function.IntSupplier;

/** Gives a task submitted to the chunk sorter the identity of the submit it came from.
 *
 * <p>The sorter is the only call that holds the function, its cell and its processor together. The
 * submit call is redirected because the wrapped function must be the one the queue holds; only a
 * queue-clearing release may cancel a resident task, so the release lambda is observed at its head.
 * Every point requires one match, so a mapping drift fails the launch. Untracked tasks and unplaced
 * mailboxes are submitted exactly as they arrived.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(ChunkTaskPriorityQueueSorter.class)
public abstract class PrtsChunkSorterSubmitMixin implements ChunkParallelRuntime.WorldScopedQueue {

    @Shadow
    @Final
    private Map<ProcessorHandle<?>, ChunkTaskPriorityQueue<? extends Function<ProcessorHandle<Unit>, ?>>> queues;

    @Unique
    private static final WriteTapContext PRTS$SORTER_CTX =
        new WriteTapContext("", null, 0L, 0L, "chunk", "chunk.sorter.submit");

    @Override
    public void prts$bindWorldId(String worldId) {
        if (this.queues == null) {
            return;
        }
        for (ChunkTaskPriorityQueue<?> queue : this.queues.values()) {
            if ((Object) queue instanceof ChunkParallelRuntime.WorldScopedQueue scoped) {
                scoped.prts$bindWorldId(worldId);
            }
        }
    }

    // Vanilla DistanceManager creates its player-ticket throttler with maxTasks=4, which caps
    // whole-world concurrent player chunk generation to 4 in-flight tickets regardless of CPU cores.
    // Scale concurrency with CPU threads so heavy modded worldgen keeps all worker cores saturated.
    @ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static int prts$scalePlayerTicketConcurrency(int maxTasks) {
        if (!KernelSettings.chunkParallel() || maxTasks <= 0 || maxTasks >= 64) {
            return maxTasks;
        }
        int cpus = Math.max(2, Runtime.getRuntime().availableProcessors());
        return Math.max(maxTasks, Math.min(128, Math.max(48, cpus * 3)));
    }

    @Shadow
    private <T> void submit(ProcessorHandle<T> processor,
                            Function<ProcessorHandle<Unit>, T> task, long chunkPos,
                            IntSupplier level, boolean flush) {
        throw new AssertionError();
    }

    @Inject(method = "message(Ljava/lang/Runnable;JLjava/util/function/IntSupplier;)Lnet/minecraft/server/level/ChunkTaskPriorityQueueSorter$Message;",
        at = @At("HEAD"), cancellable = true, require = 1)
    private static void prts$releaseSorterSlotOnFailure(
            Runnable task, long chunkPos, IntSupplier level,
            CallbackInfoReturnable<ChunkTaskPriorityQueueSorter.Message<Runnable>> cir) {
        // Vanilla skips release.tell(Unit.INSTANCE) when task.run() throws, permanently stalling
        // the sorter mailbox for the dimension. Always release in finally while rethrowing intact.
        cir.setReturnValue(ChunkTaskPriorityQueueSorter.message(
            (ProcessorHandle<Unit> release) -> (Runnable) () -> {
                try {
                    task.run();
                } finally {
                    release.tell(Unit.INSTANCE);
                }
            },
            chunkPos,
            level));
    }

    @WrapOperation(method = "lambda$getProcessor$3", require = 1, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ChunkTaskPriorityQueueSorter;submit"
            + "(Lnet/minecraft/util/thread/ProcessorHandle;Ljava/util/function/Function;J"
            + "Ljava/util/function/IntSupplier;Z)V"))
    private <T> void prts$submitWithIdentity(ChunkTaskPriorityQueueSorter sorter,
                                             ProcessorHandle<T> processor,
                                             Function<ProcessorHandle<Unit>, T> task,
                                             long chunkPos, IntSupplier level, boolean flush,
                                             Operation<Void> original) {
        if (!ChunkPipelineWriteTap.INSTANCE.allows(PRTS$SORTER_CTX, null)) {
            return;
        }
        original.call(sorter, processor, PrtsChunkSorterSubmit.wrap(sorter, processor, task, chunkPos),
            chunkPos, level, flush);
    }

    @Inject(method = "lambda$submit$12", require = 1, at = @At("HEAD"))
    private void prts$markResident(ProcessorHandle<?> processor, IntSupplier level, long chunkPos,
                                   Function<ProcessorHandle<Unit>, ?> task, boolean flush,
                                   CallbackInfo ci) {
        PrtsPipelineBatches.enqueued(task);
    }

    @Inject(method = "lambda$release$11", require = 1, at = @At("HEAD"))
    private void prts$releaseClearsQueue(ProcessorHandle<?> processor, long chunkPos,
                                         boolean clearQueue, Runnable task, CallbackInfo ci) {
        PrtsChunkSorterSubmit.release(processor, chunkPos, clearQueue);
    }
}
