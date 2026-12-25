/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Accelerates idle and large-vault Mechanical Arm scans using authoritative inventory-epoch sleep
 * with zero-tick wakeup, non-empty slot bitmap skipping, and bounded fallback backoff. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.mechanicalArm.ArmBlockEntity", remap = false)
public abstract class PrtsCreateArmOptimizationMixin {

    @Shadow(remap = false)
    List<?> inputs;

    @Shadow(remap = false)
    List<?> outputs;

    @Shadow(remap = false)
    int chasedPointIndex;

    @Shadow(remap = false)
    protected int lastInputIndex;

    @Shadow(remap = false)
    protected boolean redstoneLocked;

    @Shadow(remap = false)
    protected abstract void selectIndex(boolean input, int index);

    @Unique
    private int prts$emptySearchStreak;

    @Unique
    private int prts$searchCooldown;

    @Unique
    private boolean prts$epochSleeping;

    @Unique
    private long prts$sleptEpoch;

    @Unique
    private boolean prts$partialRoundRobinScan;

    @WrapOperation(
        method = "getDistributableAmount(Lcom/simibubi/create/content/kinetics/mechanicalArm/ArmInteractionPoint;I)I",
        at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/mechanicalArm/ArmBlockEntity;simulateInsertion(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"),
        remap = false)
    private ItemStack prts$shortCircuitEmptyExtract(@Coerce Object self, ItemStack stack,
                                                    Operation<ItemStack> original) {
        return stack.isEmpty() ? ItemStack.EMPTY : original.call(self, stack);
    }

    @Inject(method = "searchForItem()V", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$fastIdleAndBitmapArmSearch(CallbackInfo ci) {
        this.prts$partialRoundRobinScan = false;
        if (this.redstoneLocked) {
            return;
        }
        boolean parallel = KernelSettings.modParallelFast();
        String mode = null;
        if (this.prts$epochSleeping) {
            if (parallel) {
                mode = PrtsModConcurrency.armSelectionModeName((Object) this);
                long cur = PrtsModConcurrency.computeAuthoritativeArmEpoch(
                    this.inputs, this.outputs, (Object) this, this.lastInputIndex, mode);
                if (cur != Long.MIN_VALUE && cur == this.prts$sleptEpoch) {
                    ci.cancel();
                    return;
                }
            }
            this.prts$epochSleeping = false;
        } else if (this.prts$searchCooldown > 0) {
            this.prts$searchCooldown--;
            ci.cancel();
            return;
        }
        if (mode == null) {
            mode = PrtsModConcurrency.armSelectionModeName((Object) this);
        }
        this.prts$partialRoundRobinScan = this.lastInputIndex >= 0 && "ROUND_ROBIN".equals(mode);
        if (!parallel || mode == null || !PrtsModConcurrency.hasReadyBitmapInput(this.inputs, (Object) this)) {
            return;
        }
        int size = this.inputs.size();
        int startIndex = "PREFER_FIRST".equals(mode) ? 0 : this.lastInputIndex + 1;
        int endIndex = "FORCED_ROUND_ROBIN".equals(mode) ? this.lastInputIndex + 2 : size;
        if (endIndex > size) {
            endIndex = size;
        }
        boolean found = false;
        for (int i = startIndex; i < endIndex; i++) {
            Object point = this.inputs.get(i);
            if (!(point instanceof PrtsModConcurrency.ArmPointHandlerBridge bridge) || !bridge.prts$isPointValid()) {
                continue;
            }
            int slot = -1;
            if (bridge.prts$usesDirectItemHandler()
                && bridge.prts$getPointHandler((Object) this) instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp
                && bmp.prts$bitmapReady()) {
                if (bmp.prts$nonEmptyCount() > 0) {
                    for (int s = bmp.prts$nextNonEmptySlot(0); s >= 0; s = bmp.prts$nextNonEmptySlot(s + 1)) {
                        if (PrtsModConcurrency.armGetDistributableAmount((Object) this, point, s) != 0) {
                            slot = s;
                            break;
                        }
                    }
                }
            } else {
                int slotCount = bridge.prts$getPointSlotCount((Object) this);
                for (int s = 0; s < slotCount; s++) {
                    if (PrtsModConcurrency.armGetDistributableAmount((Object) this, point, s) != 0) {
                        slot = s;
                        break;
                    }
                }
            }
            if (slot >= 0) {
                this.selectIndex(true, i);
                found = true;
                break;
            }
        }
        if (!found && "ROUND_ROBIN".equals(mode)) {
            this.lastInputIndex = -1;
        }
        if (this.lastInputIndex == size - 1) {
            this.lastInputIndex = -1;
        }
        this.prts$recordSearchOutcome();
        ci.cancel();
    }

    @Inject(method = "searchForItem()V", at = @At("RETURN"), remap = false)
    private void prts$updateIdleArmStreak(CallbackInfo ci) {
        this.prts$recordSearchOutcome();
    }

    @Unique
    private void prts$recordSearchOutcome() {
        boolean partialRoundRobin = this.prts$partialRoundRobinScan;
        this.prts$partialRoundRobinScan = false;
        if (this.chasedPointIndex >= 0) {
            this.prts$emptySearchStreak = 0;
            this.prts$searchCooldown = 0;
            this.prts$epochSleeping = false;
            return;
        }
        if (partialRoundRobin) {
            // Only the tail [lastInputIndex+1..size) was scanned; let the next tick wrap from 0.
            this.prts$epochSleeping = false;
            return;
        }
        if (KernelSettings.modParallelFast()) {
            long epoch = PrtsModConcurrency.computeAuthoritativeArmEpoch(
                this.inputs, this.outputs, (Object) this, this.lastInputIndex);
            if (epoch != Long.MIN_VALUE) {
                this.prts$sleptEpoch = epoch;
                this.prts$epochSleeping = true;
                this.prts$emptySearchStreak = 0;
                this.prts$searchCooldown = 0;
                return;
            }
        }
        this.prts$epochSleeping = false;
        int streak = ++this.prts$emptySearchStreak;
        if (streak >= 2) {
            this.prts$searchCooldown = Math.min(3, streak - 1);
        }
    }

    @Inject(method = "redstoneUpdate()V", at = @At("HEAD"), remap = false)
    private void prts$resetCooldownOnRedstone(CallbackInfo ci) {
        this.prts$emptySearchStreak = 0;
        this.prts$searchCooldown = 0;
        this.prts$epochSleeping = false;
        this.prts$partialRoundRobinScan = false;
    }

    @Inject(
        method = "initInteractionPoints()V",
        at = @At(value = "INVOKE", target = "Ljava/util/List;clear()V", ordinal = 0),
        remap = false)
    private void prts$resetCooldownOnPointsInit(CallbackInfo ci) {
        this.prts$emptySearchStreak = 0;
        this.prts$searchCooldown = 0;
        this.prts$epochSleeping = false;
        this.prts$partialRoundRobinScan = false;
    }
}
