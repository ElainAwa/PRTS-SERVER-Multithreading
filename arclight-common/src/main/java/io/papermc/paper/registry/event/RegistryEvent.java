/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.event;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface RegistryEvent<T> extends io.papermc.paper.plugin.lifecycle.event.LifecycleEvent {

    public io.papermc.paper.registry.RegistryKey<T> registryKey();
}
