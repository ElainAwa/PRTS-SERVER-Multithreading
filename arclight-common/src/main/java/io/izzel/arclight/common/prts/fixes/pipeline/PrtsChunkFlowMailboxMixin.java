/* SPDX-License-Identifier: GPL-3.0-or-later */
/* Counts the two ends of a chunk pipeline mailbox: what is handed to it and what it takes out. The
 * counts and the depth are read only while the load probe is installed, and no item is cancelled,
 * delayed or reordered by this carrier. */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.sites.ChunkPipelineWriteTap;
import io.izzel.arclight.common.prts.kernel.sites.WriteTapContext;
import io.izzel.arclight.common.prts.support.PrtsChunkFlow;
import io.izzel.arclight.common.prts.support.PrtsPipelineRows;
import net.minecraft.Util;
import net.minecraft.util.thread.ProcessorMailbox;
import net.minecraft.util.thread.StrictQueue;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reports the mailbox flow of the chunk pipeline; the queue size is the mailbox's own, read at the
 * two points where it changes, so no second model of the queue can drift from it. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(ProcessorMailbox.class)
public abstract class PrtsChunkFlowMailboxMixin {

    @Unique
    private static final WriteTapContext PRTS$FLOW_CTX =
        new WriteTapContext("", null, 0L, 0L, "chunk", "chunk.flow.mailbox");

    @Shadow
    @Final
    private StrictQueue<?, ? extends Runnable> queue;

    @Shadow
    @Final
    private String name;

    @Shadow
    protected abstract boolean shouldProcess();

    @Shadow
    public abstract String name();

    @Shadow
    public abstract int size();

    @Inject(method = "tell", at = @At("HEAD"))
    private void prts$countSubmission(Object task, CallbackInfo ci) {
        if (!ChunkPipelineWriteTap.INSTANCE.allows(PRTS$FLOW_CTX, null)) {
            return;
        }
        if (PrtsChunkFlow.installed()) {
            PrtsChunkFlow.submitted(name(), size());
        }
    }

    /** @author PRTS @reason Eliminate per-poll CallbackInfoReturnable and MixinExtras Operation closure allocations on chunk mailboxes. */
    @Overwrite
    private boolean pollTask() {
        if (!this.shouldProcess()) {
            return false;
        }
        Runnable task = this.queue.pop();
        if (task == null) {
            return false;
        }
        boolean trackRows = PrtsPipelineRows.installed();
        long startedAt = trackRows ? System.nanoTime() : 0L;
        Util.wrapThreadWithTaskName(this.name, task).run();
        if (trackRows) {
            PrtsPipelineRows.task(this, this.name, System.nanoTime() - startedAt);
            PrtsPipelineRows.ownerTask(this, this.name);
        }
        if (PrtsChunkFlow.installed()) {
            PrtsChunkFlow.completed(this.name, this.size());
        }
        return true;
    }
}
