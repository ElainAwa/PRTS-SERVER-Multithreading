/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.event;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface RegistryEntryAddEvent<T, B extends io.papermc.paper.registry.RegistryBuilder<T>> extends io.papermc.paper.registry.event.RegistryEvent<T> {

    public B builder();

    public io.papermc.paper.registry.TypedKey<T> key();

    public <V extends org.bukkit.Keyed> io.papermc.paper.registry.tag.Tag<V> getOrCreateTag(io.papermc.paper.registry.tag.TagKey<V> arg0);
}
