/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.be;

import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Serializes hopper ground-item pickups through the parked host thread during parallel BE waves
 * so two distinct hopper components never race to consume the same dropped ItemEntity. */
@Mixin(HopperBlockEntity.class)
public abstract class PrtsHopperParallelGuardMixin {

    @Inject(method = "addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z",
        at = @At("HEAD"), cancellable = true)
    private static void prts$guardGroundItemPickup(Container container, ItemEntity itemEntity,
                                                   CallbackInfoReturnable<Boolean> cir) {
        if ((!BlockEntityParallelRuntime.active() && !ModWaveScope.active())
                || !OwnerHostEventDispatch.active()) {
            return;
        }
        cir.setReturnValue(Boolean.TRUE.equals(
            OwnerHostEventDispatch.callOnHost(() -> HopperBlockEntity.addItem(container, itemEntity))));
    }
}
