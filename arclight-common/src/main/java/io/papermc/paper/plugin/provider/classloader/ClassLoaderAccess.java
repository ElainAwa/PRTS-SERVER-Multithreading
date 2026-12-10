/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.provider.classloader;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface ClassLoaderAccess {

    public boolean canAccess(io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader arg0);
}
