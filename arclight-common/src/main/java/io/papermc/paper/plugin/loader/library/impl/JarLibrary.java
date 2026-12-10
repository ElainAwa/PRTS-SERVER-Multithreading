/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.loader.library.impl;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class JarLibrary implements io.papermc.paper.plugin.loader.library.ClassPathLibrary {

    public JarLibrary(java.nio.file.Path arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void register(io.papermc.paper.plugin.loader.library.LibraryStore arg0) throws io.papermc.paper.plugin.loader.library.LibraryLoadingException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
