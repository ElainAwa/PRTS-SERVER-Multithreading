/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.event;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
interface RegistryEventTypeProvider {
    java.util.Optional<io.papermc.paper.registry.event.RegistryEventTypeProvider> PROVIDER = null;

    public static io.papermc.paper.registry.event.RegistryEventTypeProvider provider() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public <T, B extends io.papermc.paper.registry.RegistryBuilder<T>> io.papermc.paper.registry.event.type.RegistryEntryAddEventType<T, B> registryEntryAdd(io.papermc.paper.registry.event.RegistryEventProvider<T, B> arg0);

    public <T, B extends io.papermc.paper.registry.RegistryBuilder<T>> io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType.Prioritizable<io.papermc.paper.plugin.bootstrap.BootstrapContext, io.papermc.paper.registry.event.RegistryFreezeEvent<T, B>> registryFreeze(io.papermc.paper.registry.event.RegistryEventProvider<T, B> arg0);
}
