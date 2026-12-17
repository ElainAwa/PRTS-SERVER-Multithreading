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

    static <T> RegistryKey<T> of(ResourceKey<? extends Registry<?>> registry) {
        ResourceLocation location = registry.location();
        return new RegistryKeyImpl<>(Key.key(location.getNamespace(), location.getPath()));
    }
}
