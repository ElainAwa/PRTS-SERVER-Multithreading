/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.compat;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps Create: Connected ItemSilo non-empty bitmaps coherent across clears and NBT reads and
 * short-circuits steady-state server ticks once initialized with no behaviours or pending merges. */
@LoadIfMod(modid = "create_connected", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.hlysine.create_connected.content.itemsilo.ItemSiloBlockEntity", remap = false)
public abstract class PrtsCreateConnectedItemSiloFastMixin {

    @Shadow(remap = false)
    protected ItemStackHandler inventory;

    @Shadow(remap = false)
    protected BlockPos lastKnownPos;

    @Shadow(remap = false)
    protected boolean updateConnectivity;

    @Unique
    private boolean prts$steadyTickReady;

    @Unique
    private boolean prts$noBehaviours;

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$shortCircuitSteadySiloTick(CallbackInfo ci) {
        if (!this.prts$steadyTickReady || !this.prts$noBehaviours || !KernelSettings.modParallelFast()) {
            return;
        }
        if (this.updateConnectivity || this.lastKnownPos == null) {
            return;
        }
        BlockEntity self = (BlockEntity) (Object) this;
        Level lvl = self.getLevel();
        if (lvl != null && !lvl.isClientSide && this.lastKnownPos.equals(self.getBlockPos())) {
            ci.cancel();
        }
    }

    @Inject(method = "tick()V", at = @At("RETURN"), remap = false)
    private void prts$markSiloInitialized(CallbackInfo ci) {
        if (!this.prts$steadyTickReady) {
            BlockEntity self = (BlockEntity) (Object) this;
            if (self.hasLevel()) {
                this.prts$noBehaviours = PrtsModConcurrency.smartBlockEntityHasNoBehaviours((Object) this);
                this.prts$steadyTickReady = true;
            }
        }
    }

    @Inject(method = "clearContent()V", at = @At("RETURN"), remap = false)
    private void prts$invalidateSiloBitmapOnClear(CallbackInfo ci) {
        if ((Object) this.inventory instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp) {
            bmp.prts$invalidateBitmap();
        }
    }

    @Inject(method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
        at = @At("RETURN"), remap = false)
    private void prts$invalidateSiloBitmapOnRead(
        CompoundTag compound, HolderLookup.Provider registries, boolean clientPacket, CallbackInfo ci) {
        this.prts$steadyTickReady = false;
        if (!clientPacket && (Object) this.inventory instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp) {
            bmp.prts$invalidateBitmap();
        }
    }
}
