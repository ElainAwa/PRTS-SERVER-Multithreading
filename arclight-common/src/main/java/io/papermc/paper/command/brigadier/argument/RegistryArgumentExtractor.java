/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command.brigadier.argument;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class RegistryArgumentExtractor {

    public static <T, S> io.papermc.paper.registry.TypedKey<T> getTypedKey(com.mojang.brigadier.context.CommandContext<S> arg0, io.papermc.paper.registry.RegistryKey<T> arg1, java.lang.String arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private RegistryArgumentExtractor() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
