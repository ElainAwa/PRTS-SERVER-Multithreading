/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command.brigadier.argument.resolvers;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface ArgumentResolver<T> {

    public T resolve(io.papermc.paper.command.brigadier.CommandSourceStack arg0) throws com.mojang.brigadier.exceptions.CommandSyntaxException;
}
