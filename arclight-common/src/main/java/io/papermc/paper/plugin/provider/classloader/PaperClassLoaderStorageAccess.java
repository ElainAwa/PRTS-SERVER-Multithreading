/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.provider.classloader;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
class PaperClassLoaderStorageAccess {
    static final io.papermc.paper.plugin.provider.classloader.PaperClassLoaderStorage INSTANCE = null;

    PaperClassLoaderStorageAccess() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
