/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.potion;

import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;

import java.util.Objects;
import java.util.function.Predicate;

/**
 * A brewing recipe identified by a key.
 */
public final class PotionMix implements Keyed {

    private final NamespacedKey key;
    private final ItemStack result;
    private final RecipeChoice input;
    private final RecipeChoice ingredient;

    public PotionMix(NamespacedKey key, ItemStack result, RecipeChoice input, RecipeChoice ingredient) {
        this.key = key;
        this.result = result;
        this.input = input;
        this.ingredient = ingredient;
    }

    public static RecipeChoice createPredicateChoice(Predicate<? super ItemStack> predicate) {
        return new PredicateRecipeChoice(predicate);
    }

    @Override
    public NamespacedKey getKey() {
        return this.key;
    }

    public ItemStack getResult() {
        return this.result;
    }

    public RecipeChoice getInput() {
        return this.input;
    }

    public RecipeChoice getIngredient() {
        return this.ingredient;
    }

    @Override
    public String toString() {
        return "PotionMix{result=" + this.result + ", base=" + this.input + ", addition=" + this.ingredient + "}";
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (other == null || this.getClass() != other.getClass()) {
            return false;
        }
        PotionMix mix = (PotionMix) other;
        return this.key.equals(mix.key)
                && this.result.equals(mix.result)
                && this.input.equals(mix.input)
                && this.ingredient.equals(mix.ingredient);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.key, this.result, this.input, this.ingredient);
    }
}
