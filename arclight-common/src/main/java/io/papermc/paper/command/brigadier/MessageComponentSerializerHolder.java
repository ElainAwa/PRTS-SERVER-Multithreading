/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command.brigadier;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
final class MessageComponentSerializerHolder {
    static final java.util.Optional<io.papermc.paper.command.brigadier.MessageComponentSerializer> PROVIDER = null;

    MessageComponentSerializerHolder() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
