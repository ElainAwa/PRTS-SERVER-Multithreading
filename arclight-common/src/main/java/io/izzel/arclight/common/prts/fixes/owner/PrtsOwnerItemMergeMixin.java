/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Defers cross-component ItemEntity merges to wave settlement so items moving across spatial-cell
 * boundaries never race on stack counts or section removal. */
@Mixin(ItemEntity.class)
public abstract class PrtsOwnerItemMergeMixin {

    @Shadow
    protected abstract void tryToMerge(ItemEntity other);

    @Inject(method = "tryToMerge(Lnet/minecraft/world/entity/item/ItemEntity;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferCrossComponentMerge(ItemEntity other, CallbackInfo ci) {
        if (!OwnerWorkerSideEffects.active() || other == null) {
            return;
        }
        if (OwnerWorkerSideEffects.inSameComponent(other)) {
            return;
        }
        ItemEntity self = (ItemEntity) (Object) this;
        if (OwnerWorkerSideEffects.deferBroadcast(() -> {
            if (!self.isRemoved() && !other.isRemoved()) {
                this.tryToMerge(other);
            }
        })) {
            ci.cancel();
        }
    }
}
