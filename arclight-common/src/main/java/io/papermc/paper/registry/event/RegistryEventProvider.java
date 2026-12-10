/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.event;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface RegistryEventProvider<T, B extends io.papermc.paper.registry.RegistryBuilder<T>> {

    public io.papermc.paper.registry.event.type.RegistryEntryAddEventType<T, B> entryAdd();

    public io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType.Prioritizable<io.papermc.paper.plugin.bootstrap.BootstrapContext, io.papermc.paper.registry.event.RegistryFreezeEvent<T, B>> freeze();

    public io.papermc.paper.registry.RegistryKey<T> registryKey();
}
