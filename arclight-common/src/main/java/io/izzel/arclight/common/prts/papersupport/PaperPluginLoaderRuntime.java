/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import io.papermc.paper.plugin.bootstrap.PluginProviderContext;
import io.papermc.paper.plugin.configuration.PluginMeta;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager;
import io.papermc.paper.plugin.lifecycle.event.handler.configuration.LifecycleEventHandlerConfiguration;
import io.papermc.paper.plugin.loader.PluginClasspathBuilder;
import io.papermc.paper.plugin.loader.PluginLoader;
import io.papermc.paper.plugin.loader.library.ClassPathLibrary;
import io.papermc.paper.plugin.loader.library.LibraryStore;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.bukkit.plugin.InvalidPluginException;
import org.bukkit.plugin.PluginDescriptionFile;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Executes {@code paper-plugin.yml} {@link PluginLoader} classpath resolution and
 * {@link PluginBootstrap} lifecycle registration before {@code PluginClassLoader} construction.
 */
public final class PaperPluginLoaderRuntime {

    private static final Logger LOGGER = Logger.getLogger("PaperPluginLoader");
    private static final java.util.Set<String> PAPER_PLUGINS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private PaperPluginLoaderRuntime() {
    }

    /** @return whether the named plugin was loaded from an archive carrying {@code paper-plugin.yml} */
    public static boolean isPaperPlugin(String pluginName) {
        return pluginName != null && PAPER_PLUGINS.contains(pluginName);
    }

    /**
     * Resolves optional Paper {@code loader} libraries for a Paper-only plugin archive.
     * Returns {@code baseLibraryLoader} unchanged for Bukkit jars or Paper jars without a loader hook.
     */
    public static ClassLoader preparePaperLibraries(
            File jarFile,
            File dataFolder,
            PluginDescriptionFile description,
            ClassLoader baseLibraryLoader,
            ClassLoader parentLoader
    ) throws InvalidPluginException {
        if (jarFile == null || description == null) {
            return baseLibraryLoader;
        }
        PaperPluginJars.PaperMetadata metadata;
        try {
            metadata = PaperPluginJars.readPaperMetadata(jarFile.toPath());
        } catch (Exception ex) {
            throw new InvalidPluginException("Failed reading paper-plugin.yml from " + jarFile.getName(), ex);
        }
        if (metadata != null) {
            PAPER_PLUGINS.add(description.getName());
        }
        if (metadata == null || metadata.loaderClass() == null) {
            return baseLibraryLoader;
        }

        Path pluginSource = jarFile.toPath();
        Path dataDir = dataFolder.toPath();
        ComponentLogger logger = ComponentLogger.logger(description.getName());
        PluginProviderContext providerContext = new SimpleProviderContext(description, dataDir, logger, pluginSource);

        List<Path> resolvedPaths = runPluginLoader(
            metadata.loaderClass(), jarFile, providerContext, parentLoader);
        if (resolvedPaths.isEmpty()) {
            return baseLibraryLoader;
        }
        URL[] urls = new URL[resolvedPaths.size()];
        try {
            for (int i = 0; i < resolvedPaths.size(); i++) {
                urls[i] = resolvedPaths.get(i).toUri().toURL();
            }
        } catch (Exception ex) {
            throw new InvalidPluginException(
                "Failed converting resolved Paper library path to URL for " + description.getName(), ex);
        }
        ClassLoader libParent = baseLibraryLoader != null ? baseLibraryLoader : parentLoader;
        return new PaperLibraryClassLoader(urls, libParent);
    }

    /** Child-first library classloader for Paper {@link PluginLoader} dependencies so resolved jars
     * (such as configurate/kyori-option) never split packages with Arclight's parent module while
     * keeping JVM, Minecraft, NeoForge, Bukkit, Paper, logging, and Adventure APIs parent-first. */
    public static final class PaperLibraryClassLoader extends URLClassLoader {

        private static final String[] PARENT_FIRST_PREFIXES = {
            "java.", "javax.", "jdk.", "sun.", "com.sun.",
            "org.bukkit.", "org.spigotmc.", "com.destroystokyo.paper.", "io.papermc.",
            "net.minecraft.", "com.mojang.", "net.neoforged.", "cpw.mods.", "io.izzel.arclight.",
            "org.apache.logging.log4j.", "org.slf4j.", "net.kyori.adventure."
        };

        static {
            registerAsParallelCapable();
        }

        public PaperLibraryClassLoader(URL[] urls, ClassLoader parent) {
            super(urls, parent);
        }

        public static boolean isParentFirst(String name) {
            for (String prefix : PARENT_FIRST_PREFIXES) {
                if (name.startsWith(prefix)) {
                    return true;
                }
            }
            return false;
        }

        public Class<?> findOrLoadChildFirst(String name, boolean resolve) {
            if (isParentFirst(name)) {
                return null;
            }
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                if (c == null) {
                    try {
                        c = findClass(name);
                    } catch (ClassNotFoundException ignored) {
                        return null;
                    }
                }
                if (resolve) {
                    resolveClass(c);
                }
                return c;
            }
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            Class<?> local = findOrLoadChildFirst(name, resolve);
            if (local != null) {
                return local;
            }
            return super.loadClass(name, resolve);
        }
    }

    /**
     * Runs an optional Paper {@code bootstrapper} inside the plugin's own {@link ClassLoader} so
     * lifecycle callbacks and shared static state stay valid for the plugin's entire lifetime.
     */
    public static void runPaperBootstrapper(
            File jarFile,
            File dataFolder,
            PluginDescriptionFile description,
            ClassLoader pluginClassLoader
    ) throws InvalidPluginException {
        if (jarFile == null || description == null || pluginClassLoader == null) {
            return;
        }
        PaperPluginJars.PaperMetadata metadata;
        try {
            metadata = PaperPluginJars.readPaperMetadata(jarFile.toPath());
        } catch (Exception ex) {
            throw new InvalidPluginException("Failed reading paper-plugin.yml from " + jarFile.getName(), ex);
        }
        if (metadata == null || metadata.bootstrapperClass() == null) {
            return;
        }
        runPluginBootstrapper(
            metadata.bootstrapperClass(),
            description,
            dataFolder.toPath(),
            ComponentLogger.logger(description.getName()),
            jarFile.toPath(),
            pluginClassLoader);
    }

    private static List<Path> runPluginLoader(
            String loaderClassName,
            File jarFile,
            PluginProviderContext context,
            ClassLoader parentLoader
    ) throws InvalidPluginException {
        List<ClassPathLibrary> libraries = new ArrayList<>();
        PluginClasspathBuilder builder = new PluginClasspathBuilder() {
            @Override
            public PluginClasspathBuilder addLibrary(ClassPathLibrary library) {
                if (library != null) {
                    libraries.add(library);
                }
                return this;
            }

            @Override
            public PluginProviderContext getContext() {
                return context;
            }
        };

        try (URLClassLoader tempLoader = new URLClassLoader(
                new URL[]{jarFile.toURI().toURL()}, parentLoader)) {
            Class<?> raw = Class.forName(loaderClassName, true, tempLoader);
            if (!PluginLoader.class.isAssignableFrom(raw)) {
                throw new InvalidPluginException(
                    "Paper loader " + loaderClassName + " does not implement PluginLoader");
            }
            PluginLoader instance = (PluginLoader) raw.getDeclaredConstructor().newInstance();
            instance.classloader(builder);
        } catch (InvalidPluginException ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new InvalidPluginException(
                "Failed executing Paper PluginLoader " + loaderClassName + " for "
                    + context.getConfiguration().getName(), ex);
        }

        List<Path> resolved = new ArrayList<>();
        LibraryStore store = path -> {
            if (path != null) {
                resolved.add(path);
            }
        };
        for (ClassPathLibrary library : libraries) {
            try {
                library.register(store);
            } catch (Throwable ex) {
                throw new InvalidPluginException(
                    "Failed resolving Paper ClassPathLibrary for " + context.getConfiguration().getName(), ex);
            }
        }
        return resolved;
    }

    private static void runPluginBootstrapper(
            String bootstrapperClassName,
            PluginMeta meta,
            Path dataDir,
            ComponentLogger logger,
            Path pluginSource,
            ClassLoader pluginClassLoader
    ) throws InvalidPluginException {
        boolean[] open = {true};
        SimpleBootstrapContext bootstrapContext = new SimpleBootstrapContext(
            meta, dataDir, logger, pluginSource, open);
        try {
            Class<?> raw = Class.forName(bootstrapperClassName, true, pluginClassLoader);
            if (!PluginBootstrap.class.isAssignableFrom(raw)) {
                throw new InvalidPluginException(
                    "Paper bootstrapper " + bootstrapperClassName + " does not implement PluginBootstrap");
            }
            PluginBootstrap bootstrap = (PluginBootstrap) raw.getDeclaredConstructor().newInstance();
            bootstrap.bootstrap(bootstrapContext);
        } catch (InvalidPluginException ex) {
            throw ex;
        } catch (Throwable ex) {
            LOGGER.log(Level.WARNING,
                "Paper PluginBootstrap " + bootstrapperClassName + " for " + meta.getName()
                    + " failed; continuing plugin load", ex);
        } finally {
            open[0] = false;
        }
    }

    private record SimpleProviderContext(
            PluginMeta configuration,
            Path dataDirectory,
            ComponentLogger logger,
            Path pluginSource
    ) implements PluginProviderContext {
        @Override
        public PluginMeta getConfiguration() {
            return configuration;
        }

        @Override
        public Path getDataDirectory() {
            return dataDirectory;
        }

        @Override
        public ComponentLogger getLogger() {
            return logger;
        }

        @Override
        public Path getPluginSource() {
            return pluginSource;
        }
    }

    private static final class SimpleBootstrapContext implements BootstrapContext {

        private final PluginMeta configuration;
        private final Path dataDirectory;
        private final ComponentLogger logger;
        private final Path pluginSource;
        private final LifecycleEventManager<BootstrapContext> lifecycleManager;

        SimpleBootstrapContext(
                PluginMeta configuration,
                Path dataDirectory,
                ComponentLogger logger,
                Path pluginSource,
                boolean[] open
        ) {
            this.configuration = configuration;
            this.dataDirectory = dataDirectory;
            this.logger = logger;
            this.pluginSource = pluginSource;
            this.lifecycleManager = new LifecycleEventManager<>() {
                @Override
                public void registerEventHandler(
                        LifecycleEventHandlerConfiguration<? super BootstrapContext> handler) {
                    if (!open[0]) {
                        throw new IllegalStateException("Bootstrap lifecycle registration is closed");
                    }
                    PaperLifecycleEventRunner.INSTANCE.register(SimpleBootstrapContext.this, handler);
                }
            };
        }

        @Override
        public PluginMeta getConfiguration() {
            return configuration;
        }

        @Override
        public PluginMeta getPluginMeta() {
            return configuration;
        }

        @Override
        public Path getDataDirectory() {
            return dataDirectory;
        }

        @Override
        public ComponentLogger getLogger() {
            return logger;
        }

        @Override
        public Path getPluginSource() {
            return pluginSource;
        }

        @Override
        public LifecycleEventManager<BootstrapContext> getLifecycleManager() {
            return lifecycleManager;
        }
    }
}
