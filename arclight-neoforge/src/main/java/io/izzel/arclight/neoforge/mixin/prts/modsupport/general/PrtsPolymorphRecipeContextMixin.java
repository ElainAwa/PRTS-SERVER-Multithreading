/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.general;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Isolates Polymorph's RecipeManager block-entity context per thread so concurrent worker
 * block-entity ticks never overwrite each other's recipe context or contend on one cache line. */
@LoadIfMod(modid = "polymorph", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "net.minecraft.world.item.crafting.RecipeManager", priority = 1500, remap = false)
public abstract class PrtsPolymorphRecipeContextMixin {

    @Unique
    private final ThreadLocal<Object[]> prts$contextSlot = PrtsModConcurrency.newThreadLocalSlot();

    @Inject(method = "polymorph$getContext()Ljava/lang/Object;", at = @At("HEAD"),
        cancellable = true, require = 0, expect = 1, remap = false)
    private void prts$getThreadLocalContext(CallbackInfoReturnable<Object> cir) {
        cir.setReturnValue(this.prts$contextSlot.get()[0]);
    }

    @Inject(method = "polymorph$setContext(Ljava/lang/Object;)V", at = @At("HEAD"),
        cancellable = true, require = 0, expect = 1, remap = false)
    private void prts$setThreadLocalContext(Object context, CallbackInfo ci) {
        Object[] slot = this.prts$contextSlot.get();
        if (slot[0] != context) {
            slot[0] = context;
        }
        ci.cancel();
    }
}
