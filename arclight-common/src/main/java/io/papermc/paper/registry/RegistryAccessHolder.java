/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
final class RegistryAccessHolder {
    static final java.util.Optional<io.papermc.paper.registry.RegistryAccess> INSTANCE = null;

    private RegistryAccessHolder() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
