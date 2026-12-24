/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Eliminates redundant empty-slot output simulations and applies short bounded backoff to idle
 * Mechanical Arm input scans so large factory islands do not stall worker waves. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.mechanicalArm.ArmBlockEntity", remap = false)
public abstract class PrtsCreateArmOptimizationMixin {

    @Shadow(remap = false)
    int chasedPointIndex;

    @Unique
    private int prts$emptySearchStreak;

    @Unique
    private int prts$searchCooldown;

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
    private void prts$backoffIdleArmSearch(CallbackInfo ci) {
        if (this.prts$searchCooldown > 0) {
            this.prts$searchCooldown--;
            ci.cancel();
        }
    }

    @Inject(method = "searchForItem()V", at = @At("RETURN"), remap = false)
    private void prts$updateIdleArmStreak(CallbackInfo ci) {
        if (this.chasedPointIndex >= 0) {
            this.prts$emptySearchStreak = 0;
            this.prts$searchCooldown = 0;
        } else {
            int streak = ++this.prts$emptySearchStreak;
            if (streak >= 2) {
                this.prts$searchCooldown = Math.min(3, streak - 1);
            }
        }
    }

    @Inject(method = "redstoneUpdate()V", at = @At("HEAD"), remap = false)
    private void prts$resetCooldownOnRedstone(CallbackInfo ci) {
        this.prts$emptySearchStreak = 0;
        this.prts$searchCooldown = 0;
    }
}
