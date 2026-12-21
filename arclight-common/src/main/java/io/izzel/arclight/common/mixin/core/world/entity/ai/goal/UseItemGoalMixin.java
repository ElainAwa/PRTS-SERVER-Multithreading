/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.entity.ai.goal;

import io.izzel.arclight.common.bridge.core.world.entity.npc.WanderingTraderBridge;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.UseItemGoal;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(UseItemGoal.class)
public abstract class UseItemGoalMixin {

    @Shadow
    @Final
    private Mob mob;

    @Shadow
    @Final
    private ItemStack item;

    @Inject(method = "canUse", cancellable = true, at = @At("RETURN"))
    private void arclight$wanderingTraderDrink(CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() || !(this.mob instanceof WanderingTrader trader)) {
            return;
        }
        WanderingTraderBridge bridge = (WanderingTraderBridge) trader;
        if (this.item.is(Items.POTION) && !bridge.bridge$canDrinkPotion()) {
            cir.setReturnValue(false);
        } else if (this.item.is(Items.MILK_BUCKET) && !bridge.bridge$canDrinkMilk()) {
            cir.setReturnValue(false);
        }
    }
}
