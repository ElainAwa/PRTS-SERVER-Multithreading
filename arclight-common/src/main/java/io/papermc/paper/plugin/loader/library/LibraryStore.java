/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.loader.library;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface LibraryStore {

    public void addLibrary(java.nio.file.Path arg0);
}
