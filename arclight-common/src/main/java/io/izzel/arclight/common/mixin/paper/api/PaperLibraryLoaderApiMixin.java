/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.plugin.java.LibraryLoader.
// Calls with no server behavior are unsupported.
@Mixin(targets = "org.bukkit.plugin.java.LibraryLoader", remap = false)
public abstract class PaperLibraryLoaderApiMixin {

    public java.lang.ClassLoader createLoader(
            org.bukkit.plugin.PluginDescriptionFile arg0, java.util.List<java.nio.file.Path> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
