/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.loader.library;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface ClassPathLibrary {

    public void register(io.papermc.paper.plugin.loader.library.LibraryStore arg0) throws io.papermc.paper.plugin.loader.library.LibraryLoadingException;
}
