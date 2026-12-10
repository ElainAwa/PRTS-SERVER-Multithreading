/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.loader;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface PluginLoader {

    public void classloader(io.papermc.paper.plugin.loader.PluginClasspathBuilder arg0);
}
