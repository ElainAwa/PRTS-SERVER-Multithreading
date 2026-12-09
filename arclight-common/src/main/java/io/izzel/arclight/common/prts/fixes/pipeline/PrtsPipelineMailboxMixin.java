/* SPDX-License-Identifier: GPL-3.0-or-later */
/* Counts the chunk pipeline's own work items where the pipeline runs them. */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.support.PrtsPipelineRows;
import net.minecraft.util.thread.ProcessorMailbox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Counts a drain round of the chunk pipeline's own mailboxes; per-task timing lives in
 * {@link PrtsChunkFlowMailboxMixin} to avoid stacking per-poll wrapper closures. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(ProcessorMailbox.class)
public abstract class PrtsPipelineMailboxMixin {

    @Shadow
    public abstract String name();

    @Inject(method = "run", at = @At("RETURN"))
    private void prts$countPipelineRound(CallbackInfo ci) {
        PrtsPipelineRows.round(this, name());
        PrtsPipelineRows.ownerRound(this, name());
    }
}
