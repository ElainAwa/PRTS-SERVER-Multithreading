/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.sophisticated;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.BooleanSupplier;
import java.util.function.IntPredicate;

/** Marks SophisticatedCore InventoryHandler as epoch-authoritative only while this mixin is active
 * and bumps the parent ItemStackHandler epoch on every slot, capacity, filter, and lock mutation. */
@LoadIfMod(modid = "sophisticatedcore", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.inventory.InventoryHandler", remap = false)
public abstract class PrtsSophisticatedInventoryHandlerEpochMixin
    implements PrtsInventoryEpoch.VerifiedExternalEpochHandler {

    @Unique
    private void prts$bumpSophisticatedEpoch() {
        if ((Object) this instanceof PrtsInventoryEpoch.EpochTracked tracked) {
            tracked.prts$bumpInventoryEpoch();
        }
    }

    @Inject(method = "changeSlots(I)V", at = @At("RETURN"), remap = false)
    private void prts$onChangeSlots(int diff, CallbackInfo ci) {
        prts$bumpSophisticatedEpoch();
    }

    @Inject(method = "setStackInSlot(ILnet/minecraft/world/item/ItemStack;)V", at = @At("RETURN"), remap = false)
    private void prts$onSetStackInSlot(int slot, ItemStack stack, CallbackInfo ci) {
        prts$bumpSophisticatedEpoch();
    }

    @Inject(
        method = "insertItemInternal(ILnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;",
        at = @At("RETURN"),
        remap = false)
    private void prts$onInsertItemInternal(
        int slot, ItemStack stack, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if (!simulate && cir.getReturnValue() != stack) {
            prts$bumpSophisticatedEpoch();
        }
    }

    @Inject(
        method = "insertItemOnlyToSlot(ILnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;",
        at = @At("RETURN"),
        remap = false)
    private void prts$onInsertItemOnlyToSlot(
        int slot, ItemStack stack, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if (!simulate && cir.getReturnValue() != stack) {
            prts$bumpSophisticatedEpoch();
        }
    }

    @Inject(
        method = "extractItemInternal(IIZ)Lnet/minecraft/world/item/ItemStack;",
        at = @At("RETURN"),
        remap = false)
    private void prts$onExtractItemInternal(
        int slot, int amount, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if (!simulate && cir.getReturnValue() != null && !cir.getReturnValue().isEmpty()) {
            prts$bumpSophisticatedEpoch();
        }
    }

    @Inject(
        method = "deserializeNBT(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/CompoundTag;)V",
        at = @At("RETURN"),
        remap = false)
    private void prts$onDeserializeNbt(HolderLookup.Provider provider, CompoundTag nbt, CallbackInfo ci) {
        prts$bumpSophisticatedEpoch();
    }

    @Inject(method = "setBaseSlotLimit(I)V", at = @At("RETURN"), remap = false)
    private void prts$onSetBaseSlotLimit(int baseSlotLimit, CallbackInfo ci) {
        prts$bumpSophisticatedEpoch();
    }

    @Inject(method = "onSlotFilterChanged(I)V", at = @At("RETURN"), remap = false)
    private void prts$onSlotFilterChanged(int slot, CallbackInfo ci) {
        prts$bumpSophisticatedEpoch();
    }

    @Inject(method = "onFilterItemsChanged()V", at = @At("RETURN"), remap = false)
    private void prts$onFilterItemsChanged(CallbackInfo ci) {
        prts$bumpSophisticatedEpoch();
    }

    @Inject(
        method = "setSlotBlockedPredicate(Ljava/util/function/IntPredicate;Ljava/util/function/IntPredicate;)V",
        at = @At("RETURN"),
        remap = false)
    private void prts$onSetSlotBlockedPredicate(
        IntPredicate isSlotBlocked, IntPredicate isSlotBlockedForExtract, CallbackInfo ci) {
        prts$bumpSophisticatedEpoch();
    }

    @Inject(
        method = "setShouldInsertIntoEmpty(Ljava/util/function/BooleanSupplier;)V",
        at = @At("RETURN"),
        remap = false)
    private void prts$onSetShouldInsertIntoEmpty(BooleanSupplier shouldInsertIntoEmpty, CallbackInfo ci) {
        prts$bumpSophisticatedEpoch();
    }

    @Inject(method = "onInit()V", at = @At("RETURN"), remap = false)
    private void prts$onInit(CallbackInfo ci) {
        prts$bumpSophisticatedEpoch();
    }
}
