/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.util;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class JarManifests {

    private JarManifests() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static java.util.jar.Manifest manifest(java.lang.Class<?> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
