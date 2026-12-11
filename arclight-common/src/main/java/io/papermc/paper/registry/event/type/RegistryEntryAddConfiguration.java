/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.event.type;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface RegistryEntryAddConfiguration<T> extends io.papermc.paper.plugin.lifecycle.event.handler.configuration.PrioritizedLifecycleEventHandlerConfiguration<io.papermc.paper.plugin.bootstrap.BootstrapContext> {

    public default io.papermc.paper.registry.event.type.RegistryEntryAddConfiguration<T> filter(io.papermc.paper.registry.TypedKey<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.registry.event.type.RegistryEntryAddConfiguration<T> filter(java.util.function.Predicate<io.papermc.paper.registry.TypedKey<T>> arg0);

    public io.papermc.paper.registry.event.type.RegistryEntryAddConfiguration<T> priority(int arg0);

    public io.papermc.paper.registry.event.type.RegistryEntryAddConfiguration<T> monitor();
}
