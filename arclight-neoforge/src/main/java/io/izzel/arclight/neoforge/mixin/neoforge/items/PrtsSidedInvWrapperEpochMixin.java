/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.neoforge.items;

import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.wrapper.SidedInvWrapper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Delegates authoritative inventory epochs from SidedInvWrapper to its wrapped WorldlyContainer. */
@Mixin(SidedInvWrapper.class)
public abstract class PrtsSidedInvWrapperEpochMixin implements PrtsInventoryEpoch.EpochTracked {

    @Shadow(remap = false)
    @Final
    protected WorldlyContainer inv;

    @Unique
    private final boolean prts$exactClass = ((Object) this).getClass() == SidedInvWrapper.class;

    @Override
    public long prts$epochId() {
        return this.inv instanceof PrtsInventoryEpoch.EpochTracked et ? et.prts$epochId() : 0L;
    }

    @Override
    public long prts$inventoryEpoch() {
        return this.inv instanceof PrtsInventoryEpoch.EpochTracked et ? et.prts$inventoryEpoch() : 0L;
    }

    @Override
    public boolean prts$isEpochAuthoritative() {
        return this.prts$exactClass
            && this.inv instanceof PrtsInventoryEpoch.EpochTracked et
            && et.prts$isEpochAuthoritative();
    }

    @Override
    public void prts$bumpInventoryEpoch() {
        if (this.inv instanceof PrtsInventoryEpoch.EpochTracked et) {
            et.prts$bumpInventoryEpoch();
        }
    }

    @Inject(method = "insertItem", at = @At("RETURN"), remap = false)
    private void prts$bumpOnInsert(int slot, ItemStack stack, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if (!simulate && cir.getReturnValue() != stack && this.inv instanceof PrtsInventoryEpoch.EpochTracked et) {
            et.prts$bumpInventoryEpoch();
        }
    }

    @Inject(method = "extractItem", at = @At("RETURN"), remap = false)
    private void prts$bumpOnExtract(int slot, int amount, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if (!simulate && cir.getReturnValue() != null && !cir.getReturnValue().isEmpty()
            && this.inv instanceof PrtsInventoryEpoch.EpochTracked et) {
            et.prts$bumpInventoryEpoch();
        }
    }

    @Inject(method = "setStackInSlot", at = @At("RETURN"), remap = false)
    private void prts$bumpOnSet(int slot, ItemStack stack, CallbackInfo ci) {
        if (this.inv instanceof PrtsInventoryEpoch.EpochTracked et) {
            et.prts$bumpInventoryEpoch();
        }
    }
}
