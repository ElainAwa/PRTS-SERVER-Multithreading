/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.brigadier;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface BukkitBrigadierCommand<S extends com.destroystokyo.paper.brigadier.BukkitBrigadierCommandSource> extends com.mojang.brigadier.Command<S>, java.util.function.Predicate<S>, com.mojang.brigadier.suggestion.SuggestionProvider<S> {
}
