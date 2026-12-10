/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.tag;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface Tag<T extends org.bukkit.Keyed> extends io.papermc.paper.registry.set.RegistryKeySet<T> {

    public io.papermc.paper.registry.tag.TagKey<T> tagKey();
}
