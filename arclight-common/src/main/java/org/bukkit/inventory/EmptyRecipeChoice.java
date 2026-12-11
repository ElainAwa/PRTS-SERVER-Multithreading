/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit.inventory;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
record EmptyRecipeChoice() implements org.bukkit.inventory.RecipeChoice {
    static final org.bukkit.inventory.RecipeChoice INSTANCE = null;

    public org.bukkit.inventory.ItemStack getItemStack() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.RecipeChoice clone() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean test(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.RecipeChoice validate(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final int hashCode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final boolean equals(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
