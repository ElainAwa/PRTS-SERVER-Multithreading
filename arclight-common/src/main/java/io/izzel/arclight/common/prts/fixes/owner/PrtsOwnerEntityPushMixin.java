/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Defers velocity pushes directed at foreign entities while running inside an owner worker body,
 * so neighbouring entities never race on deltaMovement and all pushes apply in frozen seat order. */
@Mixin(Entity.class)
public abstract class PrtsOwnerEntityPushMixin {

    @Inject(method = "push(DDD)V", at = @At("HEAD"), cancellable = true)
    private void prts$deferForeignPush(double dx, double dy, double dz, CallbackInfo ci) {
        if (OwnerWorkerSideEffects.deferPushIfForeign((Entity) (Object) this, dx, dy, dz)) {
            ci.cancel();
        }
    }
}
