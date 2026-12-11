/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.event.type;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface RegistryEntryAddEventType<T, B extends io.papermc.paper.registry.RegistryBuilder<T>> extends io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType<io.papermc.paper.plugin.bootstrap.BootstrapContext, io.papermc.paper.registry.event.RegistryEntryAddEvent<T, B>, io.papermc.paper.registry.event.type.RegistryEntryAddConfiguration<T>> {
}
