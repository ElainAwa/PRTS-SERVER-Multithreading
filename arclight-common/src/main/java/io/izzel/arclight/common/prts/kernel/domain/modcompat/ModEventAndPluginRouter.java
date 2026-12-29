/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.AuthorNagException;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.RegisteredListener;

import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Coordinates NeoForge event-listener lane routing and Bukkit per-plugin lane dispatch. Mixed
 * listener chains always stay on the conservative host serial path; never splits a chain mid-flight,
 * never replays listeners, and never spoofs {@code Bukkit.isPrimaryThread()}. */
public final class ModEventAndPluginRouter {

    /** Classification outcome for a NeoForge or Bukkit listener chain. */
    public enum ChainDisposition {
        EMPTY,
        SINGLE_LANE,
        MIXED_HOST
    }

    /** Verdict for dispatching one event chain, carrying the single lane key when eligible. */
    public record ChainVerdict(ChainDisposition disposition, String laneKey, int listenerCount) {
        public boolean canRunInLane() {
            return disposition == ChainDisposition.SINGLE_LANE && laneKey != null && !laneKey.isEmpty();
        }
    }

    /** Read-only telemetry snapshot for event/plugin lane routing. */
    public record Stats(long pluginLaneDispatched, long pluginHostFallbacks,
                        long neoforgeLaneDispatched, long neoforgeHostFallbacks,
                        Set<String> admittedPlugins) {
    }

    private static final Logger FALLBACK_LOGGER = Logger.getLogger("Minecraft");
    private static final Set<String> ADMITTED_PLUGINS = ConcurrentHashMap.newKeySet();
    private static volatile Set<String> configuredPlugins = Set.of();

    static synchronized void replaceConfiguredPlugins(Collection<String> plugins) {
        Set<String> normalized = new HashSet<>();
        for (String name : plugins) {
            if (name != null && !name.isBlank()) {
                normalized.add(name.trim().toLowerCase(Locale.ROOT));
            }
        }
        configuredPlugins = Set.copyOf(normalized);
    }
    private static final AtomicLong PLUGIN_LANE_DISPATCHED = new AtomicLong();
    private static final AtomicLong PLUGIN_HOST_FALLBACKS = new AtomicLong();
    private static final AtomicLong NEOFORGE_LANE_DISPATCHED = new AtomicLong();
    private static final AtomicLong NEOFORGE_HOST_FALLBACKS = new AtomicLong();

    private ModEventAndPluginRouter() {
    }

    /** Explicitly admits a Bukkit plugin (case-insensitive name) for single-plugin lane execution. */
    public static void admitPlugin(String pluginName) {
        if (pluginName != null && !pluginName.isBlank()) {
            ADMITTED_PLUGINS.add(pluginName.trim().toLowerCase(Locale.ROOT));
        }
    }

    /** Revokes a plugin's single-plugin lane admission. */
    public static synchronized void revokePlugin(String pluginName) {
        if (pluginName != null) {
            String norm = pluginName.trim().toLowerCase(Locale.ROOT);
            ADMITTED_PLUGINS.remove(norm);
            if (configuredPlugins.contains(norm)) {
                Set<String> remaining = new HashSet<>(configuredPlugins);
                remaining.remove(norm);
                configuredPlugins = Set.copyOf(remaining);
            }
        }
    }

    /** Whether {@code pluginName} is explicitly admitted and not demoted to L0. */
    public static boolean isPluginAdmitted(String pluginName) {
        if (pluginName == null || pluginName.isBlank()) {
            return false;
        }
        String norm = pluginName.trim().toLowerCase(Locale.ROOT);
        if (!ADMITTED_PLUGINS.contains(norm) && !configuredPlugins.contains(norm)) {
            return false;
        }
        ModDomain.Tier tier = ModCircuitBreaker.effectiveTier(
            "plugin:" + norm, ModDomain.Kind.CENTRAL_HUB, ModDomain.Tier.L1_LANE);
        return tier.allowsParallelWave();
    }

    /** Classifies a NeoForge listener class chain: only chains belonging entirely to one non-L0
     * lane group may run off-main in that lane; mixed or unknown chains stay on host. */
    public static ChainVerdict classifyNeoForgeListeners(Collection<Class<?>> listenerClasses) {
        if (listenerClasses == null || listenerClasses.isEmpty()) {
            return new ChainVerdict(ChainDisposition.EMPTY, "", 0);
        }
        String singleGroup = null;
        int count = 0;
        for (Class<?> cls : listenerClasses) {
            if (cls == null) {
                return new ChainVerdict(ChainDisposition.MIXED_HOST, "", count);
            }
            count++;
            String group = ModIdentityResolver.laneGroupOf(cls);
            if ("unknown".equals(group) || ModCircuitBreaker.isHardPinnedL0(group)) {
                return new ChainVerdict(ChainDisposition.MIXED_HOST, "", count);
            }
            ModDomain.Tier tier = ModCircuitBreaker.effectiveTier(
                group, ModDomain.Kind.CENTRAL_HUB, ModDomain.Tier.L1_LANE);
            if (!tier.allowsParallelWave()) {
                return new ChainVerdict(ChainDisposition.MIXED_HOST, "", count);
            }
            if (singleGroup == null) {
                singleGroup = group;
            } else if (!singleGroup.equals(group)) {
                return new ChainVerdict(ChainDisposition.MIXED_HOST, "", count);
            }
        }
        if (singleGroup == null) {
            return new ChainVerdict(ChainDisposition.EMPTY, "", 0);
        }
        return new ChainVerdict(ChainDisposition.SINGLE_LANE, "lane:" + singleGroup, count);
    }

    /** Executes a NeoForge single-lane event dispatch under process-wide lane exclusion when the
     * chain verdict allows it and the lane is uncontended; returns false for host fallback. */
    public static boolean tryRunNeoForgeSingleLane(Collection<Class<?>> listenerClasses, Runnable dispatch) {
        if (dispatch == null) {
            return false;
        }
        ChainVerdict verdict = classifyNeoForgeListeners(listenerClasses);
        if (verdict.disposition() == ChainDisposition.EMPTY) {
            return true;
        }
        if (!verdict.canRunInLane()) {
            NEOFORGE_HOST_FALLBACKS.incrementAndGet();
            return false;
        }
        if (!ModLaneCoordinator.tryAcquire(verdict.laneKey())) {
            NEOFORGE_HOST_FALLBACKS.incrementAndGet();
            return false;
        }
        try {
            dispatch.run();
            NEOFORGE_LANE_DISPATCHED.incrementAndGet();
            return true;
        } catch (Throwable fault) {
            String group = verdict.laneKey().startsWith("lane:")
                ? verdict.laneKey().substring(5) : verdict.laneKey();
            ModCircuitBreaker.recordFailure(group, ModDomain.Kind.CENTRAL_HUB, ModDomain.Tier.L1_LANE, fault);
            throw fault;
        } finally {
            ModLaneCoordinator.release(verdict.laneKey());
        }
    }

    /** Classifies a Bukkit event listener chain without executing it. Only chains whose enabled
     * listeners all belong to one explicitly admitted plugin qualify for plugin-lane dispatch. */
    public static ChainVerdict classifyBukkitEvent(Event event) {
        return classifyListeners(listenersOf(event), null);
    }

    private static RegisteredListener[] listenersOf(Event event) {
        HandlerList handlers = event == null ? null : event.getHandlers();
        return handlers == null ? null : handlers.getRegisteredListeners();
    }

    private static ChainVerdict classifyListeners(RegisteredListener[] listeners, RegisteredListener[] admitted) {
        if (listeners == null || listeners.length == 0) {
            return new ChainVerdict(ChainDisposition.EMPTY, "", 0);
        }
        String singlePlugin = null;
        int activeCount = 0;
        for (RegisteredListener reg : listeners) {
            Plugin plugin = reg.getPlugin();
            if (plugin == null || !plugin.isEnabled()) {
                continue;
            }
            if (admitted != null) {
                admitted[activeCount] = reg;
            }
            activeCount++;
            String name = plugin.getName();
            if (!isPluginAdmitted(name)) {
                return new ChainVerdict(ChainDisposition.MIXED_HOST, "", activeCount);
            }
            String norm = name.trim().toLowerCase(Locale.ROOT);
            if (singlePlugin == null) {
                singlePlugin = norm;
            } else if (!singlePlugin.equals(norm)) {
                return new ChainVerdict(ChainDisposition.MIXED_HOST, "", activeCount);
            }
        }
        if (singlePlugin == null) {
            return new ChainVerdict(ChainDisposition.EMPTY, "", 0);
        }
        return new ChainVerdict(ChainDisposition.SINGLE_LANE, "plugin:" + singlePlugin, activeCount);
    }

    /** Attempts to dispatch a Bukkit event inside its single admitted plugin lane while holding a
     * valid {@code plugin-lane:} permit on the current worker thread. Never spoofs
     * {@code Bukkit.isPrimaryThread()}; returns false when the caller must fall back to host. */
    public static boolean tryDispatchInPluginLane(Event event) {
        if (event == null || !OwnerUnitPermit.authorized()) {
            return false;
        }
        // A registration or enable between classification and dispatch must never add an
        // unvetted listener. Preserve the enabled subset in Bukkit registration order.
        RegisteredListener[] listeners = listenersOf(event);
        RegisteredListener[] admitted = listeners == null ? null : new RegisteredListener[listeners.length];
        ChainVerdict verdict = classifyListeners(listeners, admitted);
        if (verdict.disposition() == ChainDisposition.EMPTY) {
            return true;
        }
        if (!verdict.canRunInLane()) {
            PLUGIN_HOST_FALLBACKS.incrementAndGet();
            return false;
        }
        if (!ModLaneCoordinator.tryAcquire(verdict.laneKey())) {
            PLUGIN_HOST_FALLBACKS.incrementAndGet();
            return false;
        }
        String priorLease = OwnerUnitPermit.leasedDomain();
        try {
            if (!isPluginAdmitted(verdict.laneKey().substring("plugin:".length()))) {
                PLUGIN_HOST_FALLBACKS.incrementAndGet();
                return false;
            }
            OwnerUnitPermit.bindLease("plugin-lane:" + verdict.laneKey());
            for (int i = 0; i < verdict.listenerCount(); i++) {
                RegisteredListener reg = admitted[i];
                Plugin plugin = reg.getPlugin();
                if (plugin == null || !plugin.isEnabled()) {
                    continue;
                }
                try {
                    reg.callEvent(event);
                } catch (AuthorNagException nag) {
                    logNag(plugin, nag);
                } catch (Throwable failure) {
                    ModCircuitBreaker.recordFailure(
                        verdict.laneKey(), ModDomain.Kind.CENTRAL_HUB, ModDomain.Tier.L1_LANE, failure);
                    logger().log(Level.SEVERE, "Could not pass event " + event.getEventName()
                        + " to " + pluginName(plugin), failure);
                }
            }
            PLUGIN_LANE_DISPATCHED.incrementAndGet();
            return true;
        } finally {
            try {
                OwnerUnitPermit.bindLease(priorLease);
            } finally {
                ModLaneCoordinator.release(verdict.laneKey());
            }
        }
    }

    /** Returns read-only event and plugin routing telemetry. */
    public static Stats stats() {
        Set<String> admitted = new HashSet<>(ADMITTED_PLUGINS);
        admitted.addAll(configuredPlugins);
        return new Stats(
            PLUGIN_LANE_DISPATCHED.get(),
            PLUGIN_HOST_FALLBACKS.get(),
            NEOFORGE_LANE_DISPATCHED.get(),
            NEOFORGE_HOST_FALLBACKS.get(),
            Set.copyOf(admitted));
    }

    /** Clears admitted plugin entries and counters (intended for tests). */
    public static void resetForTests() {
        ADMITTED_PLUGINS.clear();
        configuredPlugins = Set.of();
        PLUGIN_LANE_DISPATCHED.set(0);
        PLUGIN_HOST_FALLBACKS.set(0);
        NEOFORGE_LANE_DISPATCHED.set(0);
        NEOFORGE_HOST_FALLBACKS.set(0);
    }

    private static void logNag(Plugin plugin, AuthorNagException nag) {
        if (!plugin.isNaggable()) {
            return;
        }
        plugin.setNaggable(false);
        PluginDescriptionFile desc = plugin.getDescription();
        logger().log(Level.SEVERE, String.format(
            "Nag author(s): '%s' of '%s' about the following: %s",
            desc == null ? "" : desc.getAuthors(),
            desc == null ? "" : desc.getFullName(), nag.getMessage()));
    }

    private static String pluginName(Plugin plugin) {
        PluginDescriptionFile desc = plugin == null ? null : plugin.getDescription();
        return desc == null ? "" : desc.getFullName();
    }

    private static Logger logger() {
        Server server = Bukkit.getServer();
        return server == null ? FALLBACK_LOGGER : server.getLogger();
    }
}
