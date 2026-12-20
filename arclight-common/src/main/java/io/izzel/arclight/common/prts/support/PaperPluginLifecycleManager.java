/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager;
import io.papermc.paper.plugin.lifecycle.event.handler.configuration.LifecycleEventHandlerConfiguration;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.function.BooleanSupplier;

/**
 * Stores a plugin's lifecycle handlers until the matching event fires.
 */
public final class PaperPluginLifecycleManager implements LifecycleEventManager<Plugin> {

    private final JavaPlugin plugin;
    private final BooleanSupplier registrationOpen;

    public PaperPluginLifecycleManager(JavaPlugin plugin, BooleanSupplier registrationOpen) {
        this.plugin = plugin;
        this.registrationOpen = registrationOpen;
    }

    @Override
    public void registerEventHandler(LifecycleEventHandlerConfiguration<? super Plugin> handler) {
        if (this.registrationOpen != null && !this.registrationOpen.getAsBoolean()) {
            throw new IllegalStateException("Plugin lifecycle registration is closed");
        }
        PaperLifecycleEventRunner.INSTANCE.register(this.plugin, handler);
    }

    public static void fireCommands() {
        PaperLifecycleEventRunner.INSTANCE.firePluginCommands();
    }

    public static void unregister(Plugin plugin) {
        PaperLifecycleEventRunner.INSTANCE.unregister(plugin);
        PaperBrigadierCommands.INSTANCE.unregister(plugin);
    }
}
