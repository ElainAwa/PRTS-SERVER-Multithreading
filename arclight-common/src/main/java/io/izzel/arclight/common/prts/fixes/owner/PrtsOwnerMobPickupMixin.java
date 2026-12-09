/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Routes cross-component mob item pickups to the parked server thread so villagers, zombies, or
 * piglins running in parallel never race with concurrent ItemEntity merges or duplicate stacks. */
@Mixin(Mob.class)
public abstract class PrtsOwnerMobPickupMixin {

    @Shadow
    protected abstract void pickUpItem(ItemEntity itemEntity);

    @Inject(method = "pickUpItem(Lnet/minecraft/world/entity/item/ItemEntity;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateCrossComponentPickup(ItemEntity itemEntity, CallbackInfo ci) {
        if (!OwnerWorkerSideEffects.active() || itemEntity == null) {
            return;
        }
        if (OwnerWorkerSideEffects.inSameComponent(itemEntity)) {
            return;
        }
        Mob self = (Mob) (Object) this;
        if (OwnerWorkerSideEffects.deferBroadcast(() -> {
            if (!self.isRemoved() && self.isAlive() && !itemEntity.isRemoved()) {
                this.pickUpItem(itemEntity);
            }
        })) {
            ci.cancel();
        }
    }
}
