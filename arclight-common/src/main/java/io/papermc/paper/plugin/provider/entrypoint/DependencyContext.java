/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.provider.entrypoint;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface DependencyContext {

    public boolean isTransitiveDependency(io.papermc.paper.plugin.configuration.PluginMeta arg0, io.papermc.paper.plugin.configuration.PluginMeta arg1);

    public boolean hasDependency(java.lang.String arg0);
}
