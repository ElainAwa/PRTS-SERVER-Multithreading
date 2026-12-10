/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.provider.classloader;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface PluginClassLoaderGroup {

    public java.lang.Class<?> getClassByName(java.lang.String arg0, boolean arg1, io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader arg2);

    public void remove(io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader arg0);

    public void add(io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader arg0);

    public io.papermc.paper.plugin.provider.classloader.ClassLoaderAccess getAccess();
}
