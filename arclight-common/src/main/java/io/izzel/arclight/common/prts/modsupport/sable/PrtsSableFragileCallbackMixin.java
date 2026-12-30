/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.sable;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.support.PrtsNativeReadings;
import io.izzel.arclight.common.prts.support.PrtsSableBridge;
import io.izzel.arclight.common.prts.support.PrtsSableLocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Counts the Fragile callback entry (Bell, Beehive and Explosive inherit this method) and defers
 * FragileBlockCallback.onHit until after the native physics step returns so destroyBlock never
 * re-enters native changeBlock while Rust still holds its read lock.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.physics.callback.FragileBlockCallback", remap = false)
public abstract class PrtsSableFragileCallbackMixin {

    @Inject(method = "sable$onCollision", at = @At("HEAD"), remap = false)
    private void prts$countFragileCallback(CallbackInfoReturnable<Object> cir) {
        PrtsNativeReadings.noteCallback();
    }

    @Inject(method = "onHit", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$deferFragileOnHit(ServerLevel level, BlockPos pos, BlockState state,
                                        Vector3d impactVelocity, CallbackInfoReturnable<Object> cir) {
        if (!PrtsSableLocks.NativeCalls.enabled() || PrtsSableBridge.isDrainingPhysicsCallbacks()) {
            return;
        }
        Object immediate = PrtsSableBridge.deferredCollisionResult(true);
        if (immediate == null) {
            return;
        }
        Object self = this;
        BlockPos immutablePos = pos.immutable();
        Object velCopy = PrtsSableBridge.copyVector3d(impactVelocity);
        PrtsSableBridge.enqueueDeferredPhysicsCallback(level, () ->
            PrtsSableBridge.invokeCollisionOnHit(self, level, immutablePos, state, velCopy));
        cir.setReturnValue(immediate);
    }
}
