/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.Registry.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.Registry.class, remap = false)
public interface PaperRegistryApiMixin<T extends org.bukkit.Keyed> {

    public default T get(net.kyori.adventure.key.Key arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default T get(io.papermc.paper.registry.TypedKey<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default T getOrThrow(net.kyori.adventure.key.Key arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default T getOrThrow(io.papermc.paper.registry.TypedKey<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.NamespacedKey getKeyOrThrow(T arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.NamespacedKey getKey(T arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasTag(io.papermc.paper.registry.tag.TagKey<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.registry.tag.Tag<T> getTag(io.papermc.paper.registry.tag.TagKey<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
