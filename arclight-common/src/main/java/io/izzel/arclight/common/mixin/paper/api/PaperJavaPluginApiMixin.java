/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.plugin.java.JavaPlugin.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.plugin.java.JavaPlugin.class, remap = false)
public abstract class PaperJavaPluginApiMixin {

    public io.papermc.paper.plugin.configuration.PluginMeta getPluginMeta() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void init(
            org.bukkit.Server arg0, org.bukkit.plugin.PluginDescriptionFile arg1, java.io.File arg2, java.io.File arg3, java.lang.ClassLoader arg4, io.papermc.paper.plugin.configuration.PluginMeta arg5, java.util.logging.Logger arg6) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager<org.bukkit.plugin.Plugin> getLifecycleManager(
            ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
