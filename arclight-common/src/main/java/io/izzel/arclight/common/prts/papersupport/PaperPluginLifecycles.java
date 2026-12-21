/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Returns a plugin lifecycle manager for plugin types that are not JavaPlugin.
 */
public final class PaperPluginLifecycles {

    private static final Map<Plugin, Holder> HOLDERS = new WeakHashMap<>();
    private static final Map<Plugin, Boolean> CLOSED = new WeakHashMap<>();

    private PaperPluginLifecycles() {
    }

    public static LifecycleEventManager<Plugin> manager(Plugin plugin) {
        if (plugin instanceof JavaPlugin javaPlugin) {
            return javaPlugin.getLifecycleManager();
        }
        synchronized (HOLDERS) {
            Holder holder = HOLDERS.computeIfAbsent(plugin, Holder::new);
            if (CLOSED.containsKey(plugin)) {
                holder.open.set(false);
            }
            return holder.manager;
        }
    }

    public static void closeRegistration(Plugin plugin) {
        if (plugin instanceof JavaPlugin) {
            return;
        }
        synchronized (HOLDERS) {
            CLOSED.put(plugin, Boolean.TRUE);
            Holder holder = HOLDERS.get(plugin);
            if (holder != null) {
                holder.open.set(false);
            }
        }
    }

    private static final class Holder {
        private final AtomicBoolean open = new AtomicBoolean(true);
        private final PaperPluginLifecycleManager manager;

        private Holder(Plugin plugin) {
            this.manager = new PaperPluginLifecycleManager(plugin, this.open::get);
        }
    }
}
