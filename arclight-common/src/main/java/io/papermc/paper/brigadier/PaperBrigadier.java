/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.brigadier;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class PaperBrigadier {

    private PaperBrigadier() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.Message message(net.kyori.adventure.text.ComponentLike arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static net.kyori.adventure.text.Component componentFromMessage(com.mojang.brigadier.Message arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
