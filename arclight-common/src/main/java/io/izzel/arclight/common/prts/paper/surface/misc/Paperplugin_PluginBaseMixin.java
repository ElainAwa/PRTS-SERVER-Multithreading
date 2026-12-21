/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.plugin.PluginBase.class, remap = false)
public abstract class Paperplugin_PluginBaseMixin {

    public io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager getLifecycleManager() {
        return io.izzel.arclight.common.prts.papersupport.PaperPluginLifecycles.manager(
                (org.bukkit.plugin.Plugin) (Object) this);
    }

    public io.papermc.paper.plugin.configuration.PluginMeta getPluginMeta() {
        return ((org.bukkit.plugin.Plugin) this).getDescription();
    }
}
