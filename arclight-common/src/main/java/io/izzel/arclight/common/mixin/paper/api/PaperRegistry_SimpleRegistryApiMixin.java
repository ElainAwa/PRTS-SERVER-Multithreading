/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.Registry.SimpleRegistry.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.Registry.SimpleRegistry.class, remap = false)
public abstract class PaperRegistry_SimpleRegistryApiMixin<T extends java.lang.Enum<T> & org.bukkit.Keyed> {

    public org.bukkit.NamespacedKey getKey(T arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasTag(io.papermc.paper.registry.tag.TagKey<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.registry.tag.Tag<T> getTag(io.papermc.paper.registry.tag.TagKey<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
