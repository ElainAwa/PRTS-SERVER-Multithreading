/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command.brigadier.argument;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface SignedMessageResolver {

    public java.lang.String content();

    public java.util.concurrent.CompletableFuture<net.kyori.adventure.chat.SignedMessage> resolveSignedMessage(java.lang.String arg0, com.mojang.brigadier.context.CommandContext<io.papermc.paper.command.brigadier.CommandSourceStack> arg1) throws com.mojang.brigadier.exceptions.CommandSyntaxException;
}
