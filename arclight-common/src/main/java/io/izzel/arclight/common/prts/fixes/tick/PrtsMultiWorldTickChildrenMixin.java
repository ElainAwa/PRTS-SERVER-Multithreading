/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/** Flushes batched intra-chunk player moves and launches MultiWorldTickRuntime's concurrent
 * world-local phase right before MinecraftServer iterates loaded dimensions in tickChildren. */
@Mixin(MinecraftServer.class)
public abstract class PrtsMultiWorldTickChildrenMixin {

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
}
