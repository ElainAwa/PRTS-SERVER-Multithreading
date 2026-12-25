/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.neoforge.items;

import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import io.izzel.arclight.common.prts.support.PrtsWarehouseItemIndex;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ensures BlockEntity.setChanged() increments the inventory epoch for tracked container BEs
 * and notifies indexed racks once their chunk attaches them to a server Level. */
@Mixin(BlockEntity.class)
public abstract class PrtsBlockEntityEpochMixin {

    @Inject(method = "setChanged()V", at = @At("HEAD"))
    private void prts$bumpEpochOnSetChanged(CallbackInfo ci) {
        if ((Object) this instanceof PrtsInventoryEpoch.EpochTracked tracked) {
            tracked.prts$bumpInventoryEpoch();
        }
    }

    @Inject(method = "setLevel(Lnet/minecraft/world/level/Level;)V", at = @At("RETURN"))
    private void prts$notifyRackLevelAttached(Level level, CallbackInfo ci) {
        if (level != null && !level.isClientSide
            && (Object) this instanceof PrtsWarehouseItemIndex.RackIndexBridge rack) {
            rack.prts$onLevelAttached(level);
        }
    }
}
