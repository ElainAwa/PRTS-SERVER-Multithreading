/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command.brigadier;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface MessageComponentSerializer extends net.kyori.adventure.text.serializer.ComponentSerializer<net.kyori.adventure.text.Component, net.kyori.adventure.text.Component, com.mojang.brigadier.Message> {

    public static io.papermc.paper.command.brigadier.MessageComponentSerializer message() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
