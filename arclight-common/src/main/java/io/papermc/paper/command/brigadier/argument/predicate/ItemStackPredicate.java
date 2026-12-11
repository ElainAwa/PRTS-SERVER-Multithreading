/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command.brigadier.argument.predicate;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface ItemStackPredicate extends java.util.function.Predicate<org.bukkit.inventory.ItemStack> {
}
