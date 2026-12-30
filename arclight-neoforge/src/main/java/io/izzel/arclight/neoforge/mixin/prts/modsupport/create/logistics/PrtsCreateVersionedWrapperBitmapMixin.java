/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency.LockCallbackDeferral;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** Exposes authoritative epoch tracking, non-empty slot bitmap traversal, and per-wrapper
 * mutation synchronization on Create VersionedInventoryWrapper instances. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryWrapper", remap = false)
public abstract class PrtsCreateVersionedWrapperBitmapMixin
    implements PrtsInventoryEpoch.EpochTracked, PrtsInventoryEpoch.NonEmptyBitmapHandler,
    PrtsModConcurrency.InventoryMutexBridge {

    @Shadow(remap = false)
    private IItemHandlerModifiable inventory;

    @Shadow(remap = false)
    private int version;

    @Shadow(remap = false)
    private int id;

    @Shadow(remap = false)
    public abstract void incrementVersion();

    @Unique
    private static final String PRTS_EXACT_CLASS_NAME =
        "com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryWrapper";

    @Unique
    private final Object prts$mutex = new Object();

    @Unique
    private final boolean prts$exactClass = PRTS_EXACT_CLASS_NAME.equals(this.getClass().getName());

    @Override
    public Object prts$inventoryMutex() {
        return this.prts$mutex;
    }

    @WrapMethod(method = "insertItem(ILnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;", remap = false)
    private ItemStack prts$syncInsertItem(
        int slot, ItemStack stack, boolean simulate, Operation<ItemStack> original) {
        LockCallbackDeferral.enter();
        try {
            synchronized (this.prts$mutex) {
                return original.call(slot, stack, simulate);
            }
        } finally {
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "extractItem(IIZ)Lnet/minecraft/world/item/ItemStack;", remap = false)
    private ItemStack prts$syncExtractItem(
        int slot, int amount, boolean simulate, Operation<ItemStack> original) {
        LockCallbackDeferral.enter();
        try {
            synchronized (this.prts$mutex) {
                return original.call(slot, amount, simulate);
            }
        } finally {
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "setStackInSlot(ILnet/minecraft/world/item/ItemStack;)V", remap = false)
    private void prts$syncSetStackInSlot(int slot, ItemStack stack, Operation<Void> original) {
        LockCallbackDeferral.enter();
        try {
            synchronized (this.prts$mutex) {
                original.call(slot, stack);
            }
        } finally {
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @Override
    public long prts$epochId() {
        return 0x8000000000000000L | Integer.toUnsignedLong(this.id);
    }

    @Override
    public long prts$inventoryEpoch() {
        long ver = Integer.toUnsignedLong(this.version);
        if (this.inventory instanceof PrtsInventoryEpoch.EpochTracked et && et.prts$isEpochAuthoritative()) {
            return PrtsInventoryEpoch.mixChildEpoch(ver, et.prts$inventoryEpoch());
        }
        return ver;
    }

    @Override
    public boolean prts$isEpochAuthoritative() {
        return this.prts$exactClass;
    }

    @Override
    public void prts$bumpInventoryEpoch() {
        this.incrementVersion();
    }

    @Override
    public boolean prts$bitmapReady() {
        return this.prts$exactClass
            && this.inventory instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp
            && bmp.prts$bitmapReady();
    }

    @Override
    public int prts$nextNonEmptySlot(int fromSlot) {
        if (this.prts$exactClass && this.inventory instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp) {
            return bmp.prts$nextNonEmptySlot(fromSlot);
        }
        return -1;
    }

    @Override
    public int prts$nonEmptyCount() {
        if (this.prts$exactClass && this.inventory instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp) {
            return bmp.prts$nonEmptyCount();
        }
        return 0;
    }

    @Override
    public void prts$invalidateBitmap() {
        this.incrementVersion();
        if (this.prts$exactClass && this.inventory instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp) {
            bmp.prts$invalidateBitmap();
        }
    }
}
