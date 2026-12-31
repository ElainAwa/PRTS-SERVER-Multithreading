/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Caches BatchMechanicalCrafter redstone neighbor checks behind a neighbor-change dirty flag
 * with periodic 16-tick indirect-power revalidation and eliminates duplicate same-tick probes. */
@LoadIfMod(modid = "createimp", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.molox.createimp.block.batch_mechanical_crafter.BatchMechanicalCrafterBlockEntity", remap = false)
public abstract class PrtsCreateImpBatchCrafterRedstoneFastMixin implements PrtsModConcurrency.RedstoneDirtyBridge {

    @Shadow(remap = false)
    public boolean wasPoweredBefore;

    @Unique
    private volatile boolean prts$redstoneDirty = true;

    @Unique
    private boolean prts$lastCheckedPowered;

    @Unique
    private long prts$lastCheckedTick = Long.MIN_VALUE;

    @Override
    public void prts$markRedstoneDirty() {
        this.prts$redstoneDirty = true;
        this.prts$lastCheckedTick = Long.MIN_VALUE;
    }

    @Inject(method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
        at = @At("RETURN"), remap = false)
    private void prts$markDirtyOnRead(CompoundTag compound, HolderLookup.Provider registries,
                                      boolean clientPacket, CallbackInfo ci) {
        if (!clientPacket) {
            this.prts$redstoneDirty = true;
            this.prts$lastCheckedTick = Long.MIN_VALUE;
        }
    }

    @WrapOperation(method = "tick()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;hasNeighborSignal(Lnet/minecraft/core/BlockPos;)Z"),
        remap = false)
    private boolean prts$cachedNeighborSignal(Level level, BlockPos pos, Operation<Boolean> original) {
        if (!KernelSettings.modParallelFast() || level == null || level.isClientSide) {
            return original.call(level, pos);
        }
        long tick = level.getGameTime();
        if (this.prts$lastCheckedTick == tick) {
            return this.prts$lastCheckedPowered;
        }
        if (!this.prts$redstoneDirty && (((pos.hashCode() + (int) tick) & 15) != 0)) {
            return this.wasPoweredBefore;
        }
        boolean powered = original.call(level, pos);
        this.prts$redstoneDirty = false;
        this.prts$lastCheckedPowered = powered;
        this.prts$lastCheckedTick = tick;
        return powered;
    }
}
