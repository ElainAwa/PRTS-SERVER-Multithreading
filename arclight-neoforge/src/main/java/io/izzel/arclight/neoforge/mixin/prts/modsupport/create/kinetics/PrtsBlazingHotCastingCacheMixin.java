/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.neoforge.prts.kernel.BlazingHotCastingCache;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Accelerates Create: Blazing Hot casting spout recipe lookups with a bounded read-only
 * candidate cache keyed by clean (Item, Fluid) pairs and invalidated on recipe reloads. */
@LoadIfMod(modid = "blazinghot", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.dudko.blazinghot.content.casting.casting_depot.neoforge.CastingBySpoutImpl", remap = false)
public abstract class PrtsBlazingHotCastingCacheMixin {

    @Inject(
        method = "getRequiredAmountForItem(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lcom/dudko/blazinghot/foundation/multiloader/fluid/MultiFluidStack;)I",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private static void prts$cachedRequiredAmount(Level level, ItemStack stack,
                                                  @Coerce Object multiFluidStack,
                                                  CallbackInfoReturnable<Integer> cir) {
        int cached = BlazingHotCastingCache.getRequiredAmountForItem(level, stack, multiFluidStack);
        if (cached != BlazingHotCastingCache.FALLBACK_AMOUNT) {
            cir.setReturnValue(cached);
        }
    }

    @Inject(
        method = "findRecipe(Lcom/dudko/blazinghot/content/casting/casting_depot/CastingDepotBlockEntity;Lnet/minecraft/world/level/Level;ILnet/minecraft/world/item/ItemStack;Lcom/dudko/blazinghot/foundation/multiloader/fluid/MultiFluidStack;)Lnet/minecraft/world/item/crafting/RecipeHolder;",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private static void prts$cachedFindRecipe(@Coerce Object depot, Level level, int amountOverride,
                                              ItemStack stack, @Coerce Object multiFluidStack,
                                              CallbackInfoReturnable<RecipeHolder<?>> cir) {
        Object cached = BlazingHotCastingCache.findRecipe(depot, level, amountOverride, stack, multiFluidStack);
        if (cached != BlazingHotCastingCache.FALLBACK_RECIPE) {
            cir.setReturnValue((RecipeHolder<?>) cached);
        }
    }
}
