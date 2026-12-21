/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.plugin;

import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableSet;
import com.google.common.graph.GraphBuilder;
import com.google.common.graph.Graphs;
import com.google.common.graph.MutableGraph;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.papermc.paper.plugin.PermissionManager;
import io.papermc.paper.plugin.configuration.PluginMeta;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.PluginCommandYamlParser;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.permissions.Permissible;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.InvalidPluginException;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginLoader;
import org.bukkit.plugin.RegisteredListener;
import org.bukkit.plugin.SimplePluginManager;
import org.bukkit.plugin.TimedRegisteredListener;
import org.bukkit.plugin.UnknownDependencyException;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Paper forwards plugin lookup to paperPluginManager, which this server never assigns.
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(value = SimplePluginManager.class, remap = false)
public abstract class PaperSimplePluginManagerMixin {

    @Shadow @Final private Server server;
    @Shadow @Final private Map<Pattern, PluginLoader> fileAssociations;
    @Shadow @Final private List<Plugin> plugins;
    @Shadow @Final private Map<String, Plugin> lookupNames;
    @Shadow private MutableGraph<String> dependencyGraph;
    @Shadow private File updateDirectory;
    @Shadow @Final private SimpleCommandMap commandMap;
    @Shadow @Final public Map<String, Permission> permissions;
    @Shadow @Final public Map<Boolean, Set<Permission>> defaultPerms;
    @Shadow @Final public Map<String, Map<Permissible, Boolean>> permSubs;
    @Shadow @Final public Map<Boolean, Map<Permissible, Boolean>> defSubs;
    @Shadow private boolean useTimings;

    @Shadow
    public abstract Plugin[] loadPlugins(File[] files);

    @Shadow
    private void checkUpdate(File file) {
        throw new AssertionError();
    }

    @Shadow
    private void fireEvent(Event event) {
        throw new AssertionError();
    }

    @Shadow
    private HandlerList getEventListeners(Class<? extends Event> type) {
        throw new AssertionError();
    }

    @Shadow
    private void calculatePermissionDefault(Permission perm, boolean dirty) {
        throw new AssertionError();
    }

    @Overwrite
    public Plugin[] loadPlugins(File directory) {
        return loadPlugins(directory, Collections.emptyList());
    }

    @Overwrite
    public Plugin[] loadPlugins(File directory, List<File> extraPluginJars) {
        Preconditions.checkArgument(directory != null, "Directory cannot be null");
        Preconditions.checkArgument(directory.isDirectory(), "Directory must be a directory");

        if (!(server.getUpdateFolder().equals(""))) {
            updateDirectory = new File(directory, server.getUpdateFolder());
        }

        List<Plugin> loaded = new ArrayList<>();
        File[] files = directory.listFiles();
        if (files != null) {
            Collections.addAll(loaded, loadPlugins(files));
        }
        for (File extra : extraPluginJars) {
            try {
                Plugin plugin = loadPlugin(extra);
                if (plugin != null) {
                    loaded.add(plugin);
                }
            } catch (Exception ex) {
                server.getLogger().log(Level.SEVERE, "Plugin loading error!", ex);
            }
        }
        return loaded.toArray(new Plugin[0]);
    }

    @Overwrite
    public synchronized Plugin loadPlugin(File file) throws InvalidPluginException, UnknownDependencyException {
        Preconditions.checkArgument(file != null, "File cannot be null");

        checkUpdate(file);

        Set<Pattern> filters = fileAssociations.keySet();
        Plugin result = null;

        for (Pattern filter : filters) {
            Matcher match = filter.matcher(file.getName());
            if (match.find()) {
                PluginLoader loader = fileAssociations.get(filter);
                result = loader.loadPlugin(file);
            }
        }

        if (result != null) {
            plugins.add(result);
            lookupNames.put(result.getDescription().getName(), result);
            for (String provided : result.getDescription().getProvides()) {
                lookupNames.putIfAbsent(provided, result);
            }
        }

        return result;
    }

    @Overwrite
    public synchronized Plugin getPlugin(String name) {
        return lookupNames.get(name.replace(' ', '_'));
    }

    @Overwrite
    public synchronized Plugin[] getPlugins() {
        return plugins.toArray(new Plugin[0]);
    }

    @Overwrite
    public boolean isPluginEnabled(String name) {
        return isPluginEnabled(getPlugin(name));
    }

    @Overwrite
    public boolean isPluginEnabled(Plugin plugin) {
        if ((plugin != null) && (plugins.contains(plugin))) {
            return plugin.isEnabled();
        }
        return false;
    }

    @Overwrite
    public void enablePlugin(Plugin plugin) {
        if (!plugin.isEnabled()) {
            List<Command> pluginCommands = PluginCommandYamlParser.parse(plugin);

            if (!pluginCommands.isEmpty()) {
                commandMap.registerAll(plugin.getDescription().getName(), pluginCommands);
            }

            try {
                plugin.getPluginLoader().enablePlugin(plugin);
            } catch (Throwable ex) {
                server.getLogger().log(Level.SEVERE, "Error occurred (in the plugin loader) while enabling "
                    + plugin.getDescription().getFullName() + " (Is it up to date?)", ex);
            }

            io.izzel.arclight.common.prts.papersupport.PaperPluginLifecycles.closeRegistration(plugin);
            HandlerList.bakeAll();
        }
    }

    @Overwrite
    public void disablePlugins() {
        Plugin[] loaded = getPlugins();
        for (int i = loaded.length - 1; i >= 0; i--) {
            disablePlugin(loaded[i]);
        }
    }

    @Overwrite
    public void disablePlugin(Plugin plugin) {
        if (plugin.isEnabled()) {
            try {
                plugin.getPluginLoader().disablePlugin(plugin);
            } catch (Throwable ex) {
                server.getLogger().log(Level.SEVERE, "Error occurred (in the plugin loader) while disabling "
                    + plugin.getDescription().getFullName() + " (Is it up to date?)", ex);
            }

            try {
                server.getScheduler().cancelTasks(plugin);
            } catch (Throwable ex) {
                server.getLogger().log(Level.SEVERE, "Error occurred (in the plugin loader) while cancelling tasks for "
                    + plugin.getDescription().getFullName() + " (Is it up to date?)", ex);
            }

            try {
                server.getServicesManager().unregisterAll(plugin);
            } catch (Throwable ex) {
                server.getLogger().log(Level.SEVERE,
                    "Error occurred (in the plugin loader) while unregistering services for "
                        + plugin.getDescription().getFullName() + " (Is it up to date?)", ex);
            }

            try {
                HandlerList.unregisterAll(plugin);
            } catch (Throwable ex) {
                server.getLogger().log(Level.SEVERE,
                    "Error occurred (in the plugin loader) while unregistering events for "
                        + plugin.getDescription().getFullName() + " (Is it up to date?)", ex);
            }

            io.izzel.arclight.common.prts.papersupport.PaperPluginLifecycleManager.unregister(plugin);

            try {
                server.getMessenger().unregisterIncomingPluginChannel(plugin);
                server.getMessenger().unregisterOutgoingPluginChannel(plugin);
            } catch (Throwable ex) {
                server.getLogger().log(Level.SEVERE,
                    "Error occurred (in the plugin loader) while unregistering plugin channels for "
                        + plugin.getDescription().getFullName() + " (Is it up to date?)", ex);
            }

            try {
                for (World world : server.getWorlds()) {
                    world.removePluginChunkTickets(plugin);
                }
            } catch (Throwable ex) {
                server.getLogger().log(Level.SEVERE,
                    "Error occurred (in the plugin loader) while removing chunk tickets for "
                        + plugin.getDescription().getFullName() + " (Is it up to date?)", ex);
            }
        }
    }

    @Overwrite
    public void clearPlugins() {
        synchronized (this) {
            disablePlugins();
            plugins.clear();
            lookupNames.clear();
            dependencyGraph = GraphBuilder.directed().build();
            HandlerList.unregisterAll();
            fileAssociations.clear();
            permissions.clear();
            defaultPerms.get(true).clear();
            defaultPerms.get(false).clear();
        }
    }

    @Overwrite
    public void callEvent(Event event) {
        if (event.isAsynchronous()) {
            if (Thread.holdsLock(this)) {
                throw new IllegalStateException(
                    event.getEventName() + " cannot be triggered asynchronously from inside synchronized code.");
            }
            if (server.isPrimaryThread()) {
                throw new IllegalStateException(
                    event.getEventName() + " cannot be triggered asynchronously from primary server thread.");
            }
        } else {
            if (!server.isPrimaryThread()) {
                throw new IllegalStateException(
                    event.getEventName() + " cannot be triggered asynchronously from another thread.");
            }
        }

        fireEvent(event);
    }

    @Overwrite
    public void registerEvents(Listener listener, Plugin plugin) {
        if (!plugin.isEnabled()) {
            throw new org.bukkit.plugin.IllegalPluginAccessException(
                "Plugin attempted to register " + listener + " while not enabled");
        }

        for (Map.Entry<Class<? extends Event>, Set<RegisteredListener>> entry
            : plugin.getPluginLoader().createRegisteredListeners(listener, plugin).entrySet()) {
            getEventListeners(entry.getKey()).registerAll(entry.getValue());
        }
    }

    @Overwrite
    public void registerEvent(Class<? extends Event> event, Listener listener, EventPriority priority,
                              EventExecutor executor, Plugin plugin, boolean ignoreCancelled) {
        Preconditions.checkArgument(listener != null, "Listener cannot be null");
        Preconditions.checkArgument(priority != null, "Priority cannot be null");
        Preconditions.checkArgument(executor != null, "Executor cannot be null");
        Preconditions.checkArgument(plugin != null, "Plugin cannot be null");

        if (!plugin.isEnabled()) {
            throw new org.bukkit.plugin.IllegalPluginAccessException(
                "Plugin attempted to register " + event + " while not enabled");
        }

        if (useTimings) {
            getEventListeners(event).register(
                new TimedRegisteredListener(listener, executor, priority, plugin, ignoreCancelled));
        } else {
            getEventListeners(event).register(
                new RegisteredListener(listener, executor, priority, plugin, ignoreCancelled));
        }
    }

    @Overwrite
    public Permission getPermission(String name) {
        return permissions.get(name.toLowerCase(Locale.ROOT));
    }

    @Overwrite
    public void addPermission(Permission perm) {
        addPermission(perm, true);
    }

    @Overwrite
    @Deprecated
    public void addPermission(Permission perm, boolean dirty) {
        String name = perm.getName().toLowerCase(Locale.ROOT);

        if (permissions.containsKey(name)) {
            throw new IllegalArgumentException("The permission " + name + " is already defined!");
        }

        permissions.put(name, perm);
        calculatePermissionDefault(perm, dirty);
    }

    @Overwrite
    public Set<Permission> getDefaultPermissions(boolean op) {
        return ImmutableSet.copyOf(defaultPerms.get(op));
    }

    @Overwrite
    public void removePermission(Permission perm) {
        removePermission(perm.getName());
    }

    @Overwrite
    public void removePermission(String name) {
        permissions.remove(name.toLowerCase(Locale.ROOT));
    }

    @Overwrite
    public void recalculatePermissionDefaults(Permission perm) {
        if (perm != null && permissions.containsKey(perm.getName().toLowerCase(Locale.ROOT))) {
            defaultPerms.get(true).remove(perm);
            defaultPerms.get(false).remove(perm);
            calculatePermissionDefault(perm, true);
        }
    }

    @Overwrite
    public void subscribeToPermission(String permission, Permissible permissible) {
        String name = permission.toLowerCase(Locale.ROOT);
        Map<Permissible, Boolean> map = permSubs.get(name);

        if (map == null) {
            map = new WeakHashMap<>();
            permSubs.put(name, map);
        }

        map.put(permissible, true);
    }

    @Overwrite
    public void unsubscribeFromPermission(String permission, Permissible permissible) {
        String name = permission.toLowerCase(Locale.ROOT);
        Map<Permissible, Boolean> map = permSubs.get(name);

        if (map != null) {
            map.remove(permissible);

            if (map.isEmpty()) {
                permSubs.remove(name);
            }
        }
    }

    @Overwrite
    public Set<Permissible> getPermissionSubscriptions(String permission) {
        String name = permission.toLowerCase(Locale.ROOT);
        Map<Permissible, Boolean> map = permSubs.get(name);

        if (map == null) {
            return ImmutableSet.of();
        }
        return ImmutableSet.copyOf(map.keySet());
    }

    @Overwrite
    public void subscribeToDefaultPerms(boolean op, Permissible permissible) {
        Map<Permissible, Boolean> map = defSubs.get(op);

        if (map == null) {
            map = new WeakHashMap<>();
            defSubs.put(op, map);
        }

        map.put(permissible, true);
    }

    @Overwrite
    public void unsubscribeFromDefaultPerms(boolean op, Permissible permissible) {
        Map<Permissible, Boolean> map = defSubs.get(op);

        if (map != null) {
            map.remove(permissible);

            if (map.isEmpty()) {
                defSubs.remove(op);
            }
        }
    }

    @Overwrite
    public Set<Permissible> getDefaultPermSubscriptions(boolean op) {
        Map<Permissible, Boolean> map = defSubs.get(op);

        if (map == null) {
            return ImmutableSet.of();
        }
        return ImmutableSet.copyOf(map.keySet());
    }

    @Overwrite
    public Set<Permission> getPermissions() {
        return new HashSet<>(permissions.values());
    }

    @Overwrite
    public boolean useTimings() {
        return useTimings;
    }

    @Overwrite
    public void clearPermissions() {
        permissions.clear();
        defaultPerms.get(true).clear();
        defaultPerms.get(false).clear();
    }

    @Overwrite
    public boolean isTransitiveDependency(PluginMeta plugin, PluginMeta depend) {
        if (dependencyGraph.nodes().contains(plugin.getName())) {
            Set<String> reachableNodes = Graphs.reachableNodes(dependencyGraph, plugin.getName());
            if (reachableNodes.contains(depend.getName())) {
                return true;
            }
            for (String provided : depend.getProvidedPlugins()) {
                if (reachableNodes.contains(provided)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Overwrite
    public void overridePermissionManager(Plugin plugin, PermissionManager permissionManager) {
    }

    @Overwrite
    public void addPermissions(List<Permission> perm) {
        for (Permission permission : perm) {
            if (getPermission(permission.getName()) == null) {
                addPermission(permission);
            }
        }
    }
}
