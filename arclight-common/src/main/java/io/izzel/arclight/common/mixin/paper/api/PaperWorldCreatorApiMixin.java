/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.WorldCreator.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.WorldCreator.class, remap = false)
public abstract class PaperWorldCreatorApiMixin {

    public org.bukkit.NamespacedKey key() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.util.TriState keepSpawnLoaded() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.WorldCreator keepSpawnLoaded(net.kyori.adventure.util.TriState arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
