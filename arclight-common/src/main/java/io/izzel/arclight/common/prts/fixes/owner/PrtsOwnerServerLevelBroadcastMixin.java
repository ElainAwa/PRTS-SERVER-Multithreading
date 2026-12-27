/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Defers ServerLevel entity broadcasts initiated inside owner worker bodies so workers never
 * iterate non-concurrent player lists or emit packets out of frozen seat order. */
@Mixin(ServerLevel.class)
public abstract class PrtsOwnerServerLevelBroadcastMixin {

    @Inject(method = "broadcastEntityEvent(Lnet/minecraft/world/entity/Entity;B)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferBroadcastEntityEvent(Entity entity, byte state, CallbackInfo ci) {
        if (!OwnerWorkerSideEffects.active()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        if (OwnerWorkerSideEffects.deferBroadcast(() -> self.broadcastEntityEvent(entity, state))) {
            ci.cancel();
        }
    }
}
