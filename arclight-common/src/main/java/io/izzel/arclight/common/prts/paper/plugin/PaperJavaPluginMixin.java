/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.plugin;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.mod.util.log.ArclightPluginLogger;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.java.JavaPlugin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.logging.Logger;

// Paper's Bukkit init path asks PaperPluginLogger for the plugin logger.
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(JavaPlugin.class)
public abstract class PaperJavaPluginMixin {

    @Redirect(
        method = "init(Lorg/bukkit/plugin/PluginLoader;Lorg/bukkit/Server;"
            + "Lorg/bukkit/plugin/PluginDescriptionFile;Ljava/io/File;Ljava/io/File;Ljava/lang/ClassLoader;)V",
        remap = false,
        at = @At(
            value = "INVOKE",
            target = "Lcom/destroystokyo/paper/utils/PaperPluginLogger;"
                + "getLogger(Lorg/bukkit/plugin/PluginDescriptionFile;)Ljava/util/logging/Logger;"
        )
    )
    private Logger paper$pluginLogger(PluginDescriptionFile description) {
        return new ArclightPluginLogger((Plugin) this);
    }
}
