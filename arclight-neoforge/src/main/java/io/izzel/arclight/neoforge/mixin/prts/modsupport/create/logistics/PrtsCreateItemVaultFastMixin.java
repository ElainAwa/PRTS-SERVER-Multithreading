/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps per-block ItemVault non-empty slot bitmaps and mutation epochs coherent across
 * direct stack-list clears and server NBT deserialization. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity", remap = false)
public abstract class PrtsCreateItemVaultFastMixin {

    @Shadow(remap = false)
    protected ItemStackHandler inventory;

    @Inject(method = "clearContent()V", at = @At("RETURN"), remap = false)
    private void prts$invalidateVaultBitmapOnClear(CallbackInfo ci) {
        if ((Object) this.inventory instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp) {
            bmp.prts$invalidateBitmap();
        }
    }

    @Inject(method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
        at = @At("RETURN"), remap = false)
    private void prts$invalidateVaultBitmapOnRead(
        CompoundTag compound, HolderLookup.Provider registries, boolean clientPacket, CallbackInfo ci) {
        if (!clientPacket && (Object) this.inventory instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp) {
            bmp.prts$invalidateBitmap();
        }
    }
}
