/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.plugin;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.papersupport.PaperPluginJars;
import io.izzel.arclight.common.prts.papersupport.PaperPluginLoaderRuntime;
import org.bukkit.Server;
import org.bukkit.plugin.InvalidDescriptionException;
import org.bukkit.plugin.InvalidPluginException;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.UnknownDependencyException;
import org.bukkit.plugin.java.JavaPluginLoader;
import org.bukkit.plugin.java.LibraryLoader;
import org.bukkit.plugin.java.PluginClassLoader;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.logging.Level;

// Paper leaves JavaPluginLoader.loadPlugin as an unsupported stub. Bukkit plugins still enter through that method.
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(value = JavaPluginLoader.class, remap = false)
public abstract class PaperJavaPluginLoaderMixin {

    @Shadow @Final Server server;
    @Shadow @Final private List<PluginClassLoader> loaders;
    @Shadow @Final private LibraryLoader libraryLoader;

    // Paper-only jars have no plugin.yml, so the Bukkit description is built from paper-plugin.yml.
    @Overwrite
    public PluginDescriptionFile getPluginDescription(File file) throws InvalidDescriptionException {
        try {
            return PaperPluginJars.description(file.toPath());
        } catch (IOException ex) {
            throw new InvalidDescriptionException(ex);
        }
    }

    @Unique
    private MethodHandle paper$pluginClassLoader;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void paper$lookupClassLoader(Server instance, CallbackInfo ci) {
        try {
            Class<?> clz = Class.forName("org.bukkit.plugin.java.PluginClassLoader", true, getClass().getClassLoader());
            paper$pluginClassLoader = MethodHandles.lookup().findConstructor(clz, MethodType.methodType(void.class,
                String.class, JavaPluginLoader.class, ClassLoader.class, PluginDescriptionFile.class, File.class,
                File.class, ClassLoader.class));
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }

    // Paper's loadPlugin throws instead of constructing a Bukkit plugin class loader.
    @Overwrite
    public Plugin loadPlugin(File file) throws InvalidPluginException {
        if (file == null) {
            throw new InvalidPluginException("File cannot be null");
        }
        if (!file.exists()) {
            throw new InvalidPluginException(new FileNotFoundException(file.getPath() + " does not exist"));
        }

        final PluginDescriptionFile description;
        try {
            description = getPluginDescription(file);
        } catch (InvalidDescriptionException ex) {
            throw new InvalidPluginException(ex);
        }

        final File parentFile = file.getParentFile();
        final File dataFolder = new File(parentFile, description.getName());
        @SuppressWarnings("deprecation")
        final File oldDataFolder = new File(parentFile, description.getRawName());

        if (!dataFolder.equals(oldDataFolder) && dataFolder.isDirectory() && oldDataFolder.isDirectory()) {
            server.getLogger().warning(String.format(
                "While loading %s (%s) found old-data folder: `%s' next to the new one `%s'",
                description.getFullName(), file, oldDataFolder, dataFolder));
        } else if (!dataFolder.equals(oldDataFolder) && oldDataFolder.isDirectory() && !dataFolder.exists()) {
            if (!oldDataFolder.renameTo(dataFolder)) {
                throw new InvalidPluginException(
                    "Unable to rename old data folder: `" + oldDataFolder + "' to: `" + dataFolder + "'");
            }
            server.getLogger().log(Level.INFO, String.format(
                "While loading %s (%s) renamed data folder: `%s' to `%s'",
                description.getFullName(), file, oldDataFolder, dataFolder));
        }

        if (dataFolder.exists() && !dataFolder.isDirectory()) {
            throw new InvalidPluginException(String.format(
                "Projected datafolder: `%s' for %s (%s) exists and is not a directory",
                dataFolder, description.getFullName(), file));
        }

        for (final String pluginName : description.getDepend()) {
            if (server.getPluginManager().getPlugin(pluginName) == null) {
                throw new UnknownDependencyException(
                    "Unknown dependency " + pluginName + ". Please download and install " + pluginName
                        + " to run this plugin.");
            }
        }

        server.getUnsafe().checkSupported(description);

        final PluginClassLoader loader;
        try {
            ClassLoader baseLibrary = libraryLoader != null ? libraryLoader.createLoader(description) : null;
            ClassLoader library = PaperPluginLoaderRuntime.preparePaperLibraries(
                file, dataFolder, description, baseLibrary, getClass().getClassLoader());
            // MethodHandle.invoke keeps the compile-time receiver type. Pass the loader class, not this mixin.
            JavaPluginLoader self = (JavaPluginLoader) (Object) this;
            loader = (PluginClassLoader) paper$pluginClassLoader.invoke(description.getName(), self,
                getClass().getClassLoader(), description, dataFolder, file, library);
            PaperPluginLoaderRuntime.runPaperBootstrapper(file, dataFolder, description, loader);
        } catch (InvalidPluginException ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new InvalidPluginException(ex);
        }

        loaders.add(loader);
        return loader.getPlugin();
    }
}
