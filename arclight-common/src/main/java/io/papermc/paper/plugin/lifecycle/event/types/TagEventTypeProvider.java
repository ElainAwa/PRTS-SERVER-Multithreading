/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.lifecycle.event.types;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface TagEventTypeProvider {

    public <T> io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType.Prioritizable<io.papermc.paper.plugin.bootstrap.BootstrapContext, io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent<io.papermc.paper.tag.PreFlattenTagRegistrar<T>>> preFlatten(io.papermc.paper.registry.RegistryKey<T> arg0);

    public <T> io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventType.Prioritizable<io.papermc.paper.plugin.bootstrap.BootstrapContext, io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent<io.papermc.paper.tag.PostFlattenTagRegistrar<T>>> postFlatten(io.papermc.paper.registry.RegistryKey<T> arg0);
}
