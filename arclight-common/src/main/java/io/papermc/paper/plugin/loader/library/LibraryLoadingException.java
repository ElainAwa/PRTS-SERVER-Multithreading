/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.loader.library;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class LibraryLoadingException extends java.lang.RuntimeException {

    public LibraryLoadingException(java.lang.String arg0) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public LibraryLoadingException(java.lang.String arg0, java.lang.Exception arg1) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
