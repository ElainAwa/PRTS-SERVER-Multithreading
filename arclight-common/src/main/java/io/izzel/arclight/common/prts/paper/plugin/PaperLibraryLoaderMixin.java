/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.plugin;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.mod.util.remapper.generated.RemappingURLClassLoader;
import org.bukkit.plugin.PluginDescriptionFile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.List;

// Paper's one-argument createLoader only delegates. The URLClassLoader construction lives on the two-argument method.
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(targets = "org.bukkit.plugin.java.LibraryLoader", remap = false)
public class PaperLibraryLoaderMixin {

    @Redirect(
        method = "createLoader(Lorg/bukkit/plugin/PluginDescriptionFile;Ljava/util/List;)Ljava/lang/ClassLoader;",
        at = @At(value = "NEW", target = "java/net/URLClassLoader")
    )
    private URLClassLoader paper$useRemapped(URL[] urls, ClassLoader loader, PluginDescriptionFile desc,
                                             List<?> extra) {
        return new RemappingURLClassLoader(String.format("%s/L", desc.getName()), urls, loader);
    }
}
