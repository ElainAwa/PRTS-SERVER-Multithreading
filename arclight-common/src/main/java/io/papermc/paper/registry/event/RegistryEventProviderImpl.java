/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.event;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
record RegistryEventProviderImpl<T, B extends io.papermc.paper.registry.RegistryBuilder<T>>(io.papermc.paper.registry.RegistryKey<T> registryKey) implements io.papermc.paper.registry.event.RegistryEventProvider<T, B> {

    static <T, B extends io.papermc.paper.registry.RegistryBuilder<T>> io.papermc.paper.registry.event.RegistryEventProvider<T, B> create(io.papermc.paper.registry.RegistryKey<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.registry.event.type.RegistryEntryAddEventType<T, B> entryAdd() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType.Prioritizable<io.papermc.paper.plugin.bootstrap.BootstrapContext, io.papermc.paper.registry.event.RegistryFreezeEvent<T, B>> freeze() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final int hashCode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final boolean equals(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.registry.RegistryKey<T> registryKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
