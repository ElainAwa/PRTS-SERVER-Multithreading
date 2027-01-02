/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.sophisticated;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Delegates epoch queries on SophisticatedCore CachedFailedInsertInventoryHandler to its wrapped
 * handler and synchronizes per-tick cache rotation without holding locks across insertItem calls. */
@LoadIfMod(modid = "sophisticatedcore", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.inventory.CachedFailedInsertInventoryHandler", remap = false)
public abstract class PrtsSophisticatedCachedHandlerEpochMixin implements PrtsInventoryEpoch.EpochTracked {

    @Shadow(remap = false)
    private Supplier<IItemHandlerModifiable> wrappedHandlerGetter;

    @Shadow(remap = false)
    private LongSupplier timeSupplier;

    @Shadow(remap = false)
    private long currentCacheTime;

    @Shadow(remap = false)
    @Mutable
    @Final
    private Set<ItemStack> failedInsertStacks;

    @Unique
    private final Object prts$cacheLock = new Object();

    @Inject(
        method = "<init>(Ljava/util/function/Supplier;Ljava/util/function/LongSupplier;)V",
        at = @At("RETURN"),
        remap = false)
    private void prts$useSynchronizedFailedSet(
        Supplier<?> wrappedGetter, LongSupplier timeGetter, CallbackInfo ci) {
        this.failedInsertStacks = Collections.synchronizedSet(new HashSet<>());
    }

    @WrapMethod(
        method = "insertItem(ILnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;",
        remap = false)
    private ItemStack prts$threadSafeInsertItem(
        int slot, ItemStack stack, boolean simulate, Operation<ItemStack> original) {
        if (simulate || !KernelSettings.modParallelFast()) {
            return original.call(slot, stack, simulate);
        }
        long now = this.timeSupplier.getAsLong();
        synchronized (this.prts$cacheLock) {
            if (this.currentCacheTime != now) {
                this.failedInsertStacks.clear();
                this.currentCacheTime = now;
            }
            if (stack != null && this.failedInsertStacks.contains(stack)) {
                return stack;
            }
        }
        IItemHandlerModifiable wrapped = this.wrappedHandlerGetter.get();
        ItemStack remaining = wrapped.insertItem(slot, stack, false);
        if (remaining == stack && stack != null) {
            synchronized (this.prts$cacheLock) {
                if (this.currentCacheTime == now) {
                    this.failedInsertStacks.add(stack);
                }
            }
        }
        return remaining;
    }

    @Unique
    private PrtsInventoryEpoch.EpochTracked prts$authoritativeDelegate() {
        Supplier<IItemHandlerModifiable> getter = this.wrappedHandlerGetter;
        if (getter == null) {
            return null;
        }
        Object wrapped = getter.get();
        if (wrapped instanceof PrtsInventoryEpoch.EpochTracked tracked && tracked.prts$isEpochAuthoritative()) {
            return tracked;
        }
        return null;
    }

    @Override
    public long prts$epochId() {
        PrtsInventoryEpoch.EpochTracked delegate = prts$authoritativeDelegate();
        return delegate != null ? delegate.prts$epochId() : 0L;
    }

    @Override
    public long prts$inventoryEpoch() {
        PrtsInventoryEpoch.EpochTracked delegate = prts$authoritativeDelegate();
        return delegate != null ? delegate.prts$inventoryEpoch() : 0L;
    }

    @Override
    public boolean prts$isEpochAuthoritative() {
        return prts$authoritativeDelegate() != null;
    }

    @Override
    public void prts$bumpInventoryEpoch() {
        PrtsInventoryEpoch.EpochTracked delegate = prts$authoritativeDelegate();
        if (delegate != null) {
            delegate.prts$bumpInventoryEpoch();
        }
    }
}
