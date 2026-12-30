/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.sable;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.support.PrtsSableBridge;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Returns a ThreadLocal LevelReusedVectors scratchpad for PRTS worker threads. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Mixin(value = Level.class, priority = 1500)
public abstract class PrtsSableReusedVectorsMixin {

    @Inject(method = "sable$getJOMLSink", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$threadLocalReusedVectors(CallbackInfoReturnable<Object> cir) {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread) {
            Object local = PrtsSableBridge.threadLocalReusedVectors();
            if (local != null) {
                cir.setReturnValue(local);
            }
        }
    }
}
