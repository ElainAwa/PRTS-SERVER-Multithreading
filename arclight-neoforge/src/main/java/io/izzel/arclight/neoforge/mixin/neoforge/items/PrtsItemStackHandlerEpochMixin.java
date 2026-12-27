/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.neoforge.items;

import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tracks authoritative mutation epochs and compact non-empty slot bitmaps on ItemStackHandler. */
@Mixin(ItemStackHandler.class)
public abstract class PrtsItemStackHandlerEpochMixin
    implements PrtsInventoryEpoch.EpochTracked, PrtsInventoryEpoch.NonEmptyBitmapHandler {

    @Shadow(remap = false)
    protected NonNullList<ItemStack> stacks;

    @Unique
    private final long prts$epochId = PrtsInventoryEpoch.nextEpochSourceId();
    @Unique
    private final boolean prts$authoritative = PrtsInventoryEpoch.isAuthoritativeItemStackHandler(this.getClass());
    @Unique
    private final boolean prts$bitmapCapable = PrtsInventoryEpoch.isBitmapCapableItemStackHandler(this.getClass());
    @Unique
    private volatile long prts$epoch;
    @Unique
    private final PrtsInventoryEpoch.SlotBitmap prts$bitmap = new PrtsInventoryEpoch.SlotBitmap();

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
        return this.prts$authoritative || (this instanceof PrtsInventoryEpoch.VerifiedExternalEpochHandler);
    }

    @Override
    public void prts$bumpInventoryEpoch() {
        this.prts$epoch++;
    }

    @Override
    public boolean prts$bitmapReady() {
        if (!this.prts$bitmapCapable) {
            return false;
        }
        prts$ensureBitmap();
        return this.prts$bitmap.isValid();
    }

    @Override
    public int prts$nextNonEmptySlot(int fromSlot) {
        prts$ensureBitmap();
        return this.prts$bitmap.nextNonEmptySlot(fromSlot);
    }

    @Override
    public int prts$nonEmptyCount() {
        prts$ensureBitmap();
        return this.prts$bitmap.nonEmptyCount();
    }

    @Override
    public void prts$invalidateBitmap() {
        this.prts$bitmap.invalidate();
        this.prts$epoch++;
    }

    @Unique
    private void prts$ensureBitmap() {
        if (this.prts$bitmap.isValid()) {
            return;
        }
        NonNullList<ItemStack> list = this.stacks;
        int n = list == null ? 0 : list.size();
        this.prts$bitmap.rebuild(n, i -> !list.get(i).isEmpty());
    }

    @Unique
    private void prts$syncSlotAndBump(int slot) {
        if (this.prts$bitmap.isValid()) {
            NonNullList<ItemStack> list = this.stacks;
            if (list != null && slot >= 0 && slot < list.size()) {
                this.prts$bitmap.updateSlot(slot, !list.get(slot).isEmpty());
            } else {
                this.prts$bitmap.invalidate();
            }
        }
        this.prts$epoch++;
    }

    @Inject(method = "onContentsChanged", at = @At("HEAD"), remap = false)
    private void prts$onContentsChangedEpoch(int slot, CallbackInfo ci) {
        prts$syncSlotAndBump(slot);
    }

    @Inject(method = "setStackInSlot", at = @At("RETURN"), remap = false)
    private void prts$onSetStackEpoch(int slot, ItemStack stack, CallbackInfo ci) {
        prts$syncSlotAndBump(slot);
    }

    @Inject(method = "insertItem", at = @At("RETURN"), remap = false)
    private void prts$onInsertEpoch(int slot, ItemStack stack, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if (!simulate && cir.getReturnValue() != stack) {
            prts$syncSlotAndBump(slot);
        }
    }

    @Inject(method = "extractItem", at = @At("RETURN"), remap = false)
    private void prts$onExtractEpoch(int slot, int amount, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if (!simulate && cir.getReturnValue() != null && !cir.getReturnValue().isEmpty()) {
            prts$syncSlotAndBump(slot);
        }
    }

    @Inject(method = "setSize", at = @At("RETURN"), remap = false)
    private void prts$onSetSizeEpoch(int size, CallbackInfo ci) {
        if (this.prts$bitmap != null) {
            this.prts$bitmap.invalidate();
        }
        this.prts$epoch++;
    }

    @Inject(method = "deserializeNBT(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/CompoundTag;)V",
        at = @At("RETURN"), remap = false)
    private void prts$onDeserializeEpoch(HolderLookup.Provider provider, CompoundTag nbt, CallbackInfo ci) {
        if (this.prts$bitmap != null) {
            this.prts$bitmap.invalidate();
        }
        this.prts$epoch++;
    }
}
