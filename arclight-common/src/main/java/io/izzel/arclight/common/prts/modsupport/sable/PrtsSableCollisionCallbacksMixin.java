/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.sable;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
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
 * Defers Bell, Beehive, and Explosive block collision callbacks until after native physicsTick
 * releases its read lock so explosions and block mutations cannot self-deadlock native write locks.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = {
    "dev.ryanhcode.sable.physics.callback.BellBlockCallback",
    "dev.ryanhcode.sable.physics.callback.BeehiveBlockCallback",
    "dev.ryanhcode.sable.physics.callback.ExplosiveBlockCallback"
}, remap = false)
public abstract class PrtsSableCollisionCallbacksMixin {

    @Inject(method = "onHit", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$deferSubclassOnHit(ServerLevel level, BlockPos pos, BlockState state,
                                         Vector3d impactVelocity, CallbackInfoReturnable<Object> cir) {
        if (!PrtsSableLocks.NativeCalls.enabled() || PrtsSableBridge.isDrainingPhysicsCallbacks()) {
            return;
        }
        boolean consume = this.getClass().getName().endsWith("ExplosiveBlockCallback");
        Object immediate = PrtsSableBridge.deferredCollisionResult(consume);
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
