/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry;

import net.kyori.adventure.key.Key;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

/**
 * Holds the key of a registry the server already exposes.
 */
record RegistryKeyImpl<T>(Key key) implements RegistryKey<T> {
    static final java.util.Set<io.papermc.paper.registry.RegistryKey<?>> REGISTRY_KEYS = null;

    public boolean equals(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int hashCode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static <T> RegistryKey<T> create(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static <T> RegistryKey<T> of(ResourceKey<? extends Registry<?>> registry) {
        ResourceLocation location = registry.location();
        return new RegistryKeyImpl<>(Key.key(location.getNamespace(), location.getPath()));
    }

    static <T> io.papermc.paper.registry.RegistryKey<T> createInternal(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
