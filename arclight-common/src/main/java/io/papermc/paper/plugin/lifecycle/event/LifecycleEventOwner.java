/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.lifecycle.event;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface LifecycleEventOwner {

    public io.papermc.paper.plugin.configuration.PluginMeta getPluginMeta();
}
