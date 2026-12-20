/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntComparators;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.world.entity.player.StackedContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;

/** Safe publication for {@link Ingredient#getStackingIds()} across parallel recipe lookups.
 * Vanilla publishes an empty {@link IntArrayList} before populating/sorting it, corrupting shared
 * ingredients under concurrency. Injects at HEAD with a lock-free volatile steady-state fast path
 * and synchronized local build on miss or invalidation so the returned list is always immutable. */
@Mixin(Ingredient.class)
public abstract class PrtsIngredientThreadSafeMixin {

    @Shadow
    @Nullable
    private IntList stackingIds;

    @Shadow
    public abstract ItemStack[] getItems();

    @Unique
    private volatile IntList prts$safeStackingIds;

    @Inject(method = "getStackingIds", at = @At("HEAD"), cancellable = true)
    private void prts$threadSafeGetStackingIds(CallbackInfoReturnable<IntList> cir) {
        IntList cached = this.prts$safeStackingIds;
        if (cached != null && this.stackingIds == cached) {
            cir.setReturnValue(cached);
            return;
        }
        synchronized (this) {
            IntList existing = this.stackingIds;
            if (existing != null && existing == this.prts$safeStackingIds) {
                cir.setReturnValue(existing);
                return;
            }
            ItemStack[] items = this.getItems();
            IntArrayList built = new IntArrayList(items.length);
            for (ItemStack item : items) {
                built.add(StackedContents.getStackingIndex(item));
            }
            built.sort(IntComparators.NATURAL_COMPARATOR);
            this.stackingIds = built;
            this.prts$safeStackingIds = built;
            cir.setReturnValue(built);
        }
    }
}
