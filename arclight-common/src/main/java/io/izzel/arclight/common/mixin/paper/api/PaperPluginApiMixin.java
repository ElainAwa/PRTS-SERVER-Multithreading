/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.plugin.Plugin.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.plugin.Plugin.class, remap = false)
public interface PaperPluginApiMixin {

    public default java.nio.file.Path getDataPath() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.plugin.configuration.PluginMeta getPluginMeta() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.logger.slf4j.ComponentLogger getComponentLogger() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.slf4j.Logger getSLF4JLogger() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.apache.logging.log4j.Logger getLog4JLogger() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager<org.bukkit.plugin.Plugin> getLifecycleManager(
            ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
