/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.plugin;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.bridge.bukkit.PluginClassLoaderBridge;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.mod.util.log.ArclightPluginLogger;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginLoader;
import org.bukkit.plugin.java.JavaPlugin;
import org.objectweb.asm.Opcodes;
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

    // Paper init looks up a PluginLoader service this server does not ship.
    @Redirect(
        method = "init(Lorg/bukkit/Server;Lorg/bukkit/plugin/PluginDescriptionFile;Ljava/io/File;"
            + "Ljava/io/File;Ljava/lang/ClassLoader;"
            + "Lio/papermc/paper/plugin/configuration/PluginMeta;Ljava/util/logging/Logger;)V",
        remap = false,
        at = @At(
            value = "FIELD",
            opcode = Opcodes.GETSTATIC,
            target = "Lorg/bukkit/plugin/java/JavaPlugin$DummyPluginLoaderImplHolder;"
                + "INSTANCE:Lorg/bukkit/plugin/PluginLoader;"
        )
    )
    private PluginLoader paper$existingLoader() {
        ClassLoader classLoader = ((Plugin) this).getClass().getClassLoader();
        if (classLoader instanceof PluginClassLoaderBridge bridge) {
            return bridge.arclight$pluginLoader();
        }
        throw new IllegalStateException("JavaPlugin requires the Bukkit plugin class loader");
    }
}
