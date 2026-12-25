/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.neoforge.items;

import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tracks authoritative inventory mutation epochs on vanilla BaseContainerBlockEntity subclasses. */
@Mixin(BaseContainerBlockEntity.class)
public abstract class PrtsBaseContainerBlockEntityEpochMixin implements PrtsInventoryEpoch.EpochTracked {

    @Unique
    private final long prts$epochId = PrtsInventoryEpoch.nextEpochSourceId();
    @Unique
    private final boolean prts$authoritative = PrtsInventoryEpoch.isAuthoritativeVanillaContainer(this.getClass());
    @Unique
    private volatile long prts$epoch;

    @Override
    public long prts$epochId() {
        return this.prts$epochId;
    }

    @Override
    public long prts$inventoryEpoch() {
        return this.prts$epoch;
    }

    @Override
    public boolean prts$isEpochAuthoritative() {
        return this.prts$authoritative;
    }

    @Override
    public void prts$bumpInventoryEpoch() {
        this.prts$epoch++;
    }

    @Inject(method = "setItem", at = @At("RETURN"))
    private void prts$bumpOnSetItem(int slot, ItemStack stack, CallbackInfo ci) {
        this.prts$epoch++;
    }

    @Inject(method = "removeItem", at = @At("RETURN"))
    private void prts$bumpOnRemoveItem(int slot, int amount, CallbackInfoReturnable<ItemStack> cir) {
        if (cir.getReturnValue() != null && !cir.getReturnValue().isEmpty()) {
            this.prts$epoch++;
        }
    }

    @Inject(method = "removeItemNoUpdate", at = @At("RETURN"))
    private void prts$bumpOnRemoveNoUpdate(int slot, CallbackInfoReturnable<ItemStack> cir) {
        if (cir.getReturnValue() != null && !cir.getReturnValue().isEmpty()) {
            this.prts$epoch++;
        }
    }

    @Inject(method = "clearContent", at = @At("RETURN"))
    private void prts$bumpOnClear(CallbackInfo ci) {
        this.prts$epoch++;
    }

    @Inject(method = "loadAdditional", at = @At("RETURN"))
    private void prts$bumpOnLoad(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        this.prts$epoch++;
    }
}
