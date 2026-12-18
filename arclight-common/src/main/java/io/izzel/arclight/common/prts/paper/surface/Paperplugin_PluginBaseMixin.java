/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.plugin.PluginBase.class, remap = false)
public abstract class Paperplugin_PluginBaseMixin {

    public io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager getLifecycleManager() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.plugin.configuration.PluginMeta getPluginMeta() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
