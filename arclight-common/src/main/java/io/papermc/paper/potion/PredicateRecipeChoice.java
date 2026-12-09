/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.potion;

import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;

import java.util.function.Predicate;

record PredicateRecipeChoice(Predicate<? super ItemStack> itemStackPredicate) implements RecipeChoice {

    @Override
    public ItemStack getItemStack() {
        throw new UnsupportedOperationException("PredicateRecipeChoice does not support this");
    }

    @Override
    public PredicateRecipeChoice clone() {
        try {
            return (PredicateRecipeChoice) super.clone();
        } catch (CloneNotSupportedException ex) {
            throw new AssertionError(ex);
        }
    }

    @Override
    public boolean test(ItemStack itemStack) {
        return this.itemStackPredicate.test(itemStack);
    }
}
