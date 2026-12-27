/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.neoforge.items;

import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import net.minecraft.world.inventory.Slot;
import net.neoforged.neoforge.items.SlotItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Propagates in-place menu stack merges on SlotItemHandler (which mutate ItemStack counts directly
 * and call Slot.setChanged() without touching ItemStackHandler write methods) to inventory epochs. */
@Mixin(Slot.class)
public abstract class PrtsSlotEpochMixin {

    @Inject(method = "setChanged()V", at = @At("HEAD"))
    private void prts$notifyItemHandlerSlotChanged(CallbackInfo ci) {
        if ((Object) this instanceof SlotItemHandler sih) {
            PrtsInventoryEpoch.notifySlotChanged(sih.getItemHandler(), sih.getContainerSlot());
        }
    }
}
