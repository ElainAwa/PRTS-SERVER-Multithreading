/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.loader;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface PluginClasspathBuilder {

    public io.papermc.paper.plugin.loader.PluginClasspathBuilder addLibrary(io.papermc.paper.plugin.loader.library.ClassPathLibrary arg0);

    public io.papermc.paper.plugin.bootstrap.PluginProviderContext getContext();
}
