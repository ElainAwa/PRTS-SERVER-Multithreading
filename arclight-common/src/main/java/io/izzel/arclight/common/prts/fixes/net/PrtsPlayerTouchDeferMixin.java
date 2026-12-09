/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Defers Player.touch(Entity) interactions (item/XP/arrow pickups and collisions) triggered inside
 * parallel player connection ticks back to deterministic post-wave server-thread execution. */
@Mixin(Player.class)
public abstract class PrtsPlayerTouchDeferMixin {

    @Shadow
    private void touch(Entity entity) {
        throw new AssertionError();
    }

    @Inject(method = "touch(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), cancellable = true)
    private void prts$deferWorkerPlayerTouch(Entity entity, CallbackInfo ci) {
        if (!PlayerRegionParallelRuntime.isWorkerActive() || entity == null) {
            return;
        }
        Player self = (Player) (Object) this;
        if (OwnerWorkerSideEffects.deferBroadcast(() -> {
            if (!self.isRemoved() && self.isAlive() && !entity.isRemoved()) {
                this.touch(entity);
            }
        })) {
            ci.cancel();
        }
    }
}
