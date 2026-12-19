/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.bukkit.plugin;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import org.bukkit.Server;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.java.JavaPluginLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.File;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

// Spigot constructs PluginClassLoader inside loadPlugin. Paper's loader method is a stub, so this stays off NeoForge.
@OnlyInPlatform({ArclightPlatform.VANILLA, ArclightPlatform.FORGE, ArclightPlatform.FABRIC})
@Mixin(value = JavaPluginLoader.class, remap = false)
public abstract class JavaPluginLoaderConstructorMixin {

    @Unique
    private MethodHandle arclight$mh_ctorPcl;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void arclight$initMH(Server instance, CallbackInfo ci) {
        try {
            Class<?> clz = Class.forName("org.bukkit.plugin.java.PluginClassLoader", true, getClass().getClassLoader());
            arclight$mh_ctorPcl = MethodHandles.lookup().findConstructor(clz, MethodType.methodType(void.class,
                String.class, JavaPluginLoader.class, ClassLoader.class, PluginDescriptionFile.class, File.class,
                File.class, ClassLoader.class));
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }

    @Redirect(
        method = "loadPlugin",
        at = @At(
            value = "NEW",
            target = "(Lorg/bukkit/plugin/java/JavaPluginLoader;Ljava/lang/ClassLoader;"
                + "Lorg/bukkit/plugin/PluginDescriptionFile;Ljava/io/File;Ljava/io/File;"
                + "Ljava/lang/ClassLoader;)Lorg/bukkit/plugin/java/PluginClassLoader;"
        )
    )
    @Coerce
    private Object arclight$debug$redirectConstructor(JavaPluginLoader loader, ClassLoader parent,
                                                      PluginDescriptionFile desc, File file, File file2,
                                                      ClassLoader ex) {
        try {
            return arclight$mh_ctorPcl.invoke(desc.getName(), loader, parent, desc, file, file2, ex);
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }
}
