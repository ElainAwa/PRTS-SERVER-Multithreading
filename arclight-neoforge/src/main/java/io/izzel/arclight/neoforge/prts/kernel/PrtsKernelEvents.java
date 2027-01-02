/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.prts.kernel;

import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.WorldLifecycleWiring;
import io.izzel.arclight.common.prts.config.PrtsConfigManager;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.config.OwnerScale;
import io.izzel.arclight.common.prts.kernel.dispatch.DispatchPass;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModMixinRiskStartupScanner;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyRuleRegistry;
import io.izzel.arclight.common.prts.kernel.domain.tick.GameEventFastTrack;
import io.izzel.arclight.common.prts.kernel.observe.BukkitEventOrderObserver;
import io.izzel.arclight.common.prts.kernel.observe.CloseSealWriter;
import io.izzel.arclight.common.prts.kernel.wiring.KernelWiring;
import io.izzel.arclight.common.prts.papersupport.PaperPluginLoaderRuntime;
import io.izzel.arclight.common.prts.perf.PrtsPerfGlowOverlay;
import io.izzel.arclight.common.prts.support.PrtsLoadWatcher;
import io.izzel.arclight.common.prts.support.PrtsPerfSampler;
import io.izzel.arclight.common.prts.support.PrtsSeams;
import io.izzel.arclight.common.prts.support.PrtsStartupLog;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;

/**
 * Drives the kernel scaffolding from the platform tick event; listener and write/wait taps exist only
 * while the category is enabled, and a reload can add or remove them without restarting the process.
 */
public final class PrtsKernelEvents {

    private static final PrtsKernelEvents INSTANCE = new PrtsKernelEvents();
    private static final ResourceTickListener RESOURCE_TICK_LISTENER = new ResourceTickListener();

    /** Always-on low-overhead hook feeding the CPU sampler and emitting structured startup stages. */
    public static final class ResourceTickListener {

        private long lastTickStartNanos;

        @SubscribeEvent
        public void onTickPre(ServerTickEvent.Pre event) {
            PrtsPerfSampler.onServerTickStart(Thread.currentThread());
            this.lastTickStartNanos = PrtsPerfSampler.beginSample();
        }

        @SubscribeEvent
        public void onTickPost(ServerTickEvent.Post event) {
            io.izzel.arclight.common.prts.kernel.observe.RuntimeResourceMonitor.onServerTick();
            if (PrtsPerfSampler.isActive()) {
                long start = this.lastTickStartNanos;
                long wall = start != 0L ? System.nanoTime() - start : 0L;
                MinecraftServer server = event.getServer();
                PrtsPerfSampler.onServerTickEnd(wall, server != null ? server::execute : null);
            }
            PrtsPerfGlowOverlay.onServerTick(event.getServer());
        }

        @SubscribeEvent
        public void onServerStopping(ServerStoppingEvent event) {
            PrtsPerfSampler.abortSession();
            PrtsPerfGlowOverlay.clearAll();
        }

        @SubscribeEvent
        public void onServerAboutToStart(ServerAboutToStartEvent event) {
            ModTopologyRuleRegistry.StartupSummary summary = ModTopologyRuleRegistry.startupSummary();
            PrtsStartupLog.logModCompat(new PrtsStartupLog.ModCompatStage(
                summary.builtInRules(), summary.customRules(), summary.customYamlLoaded(),
                summary.pinnedL0Mods(), PrtsStartupLog.matchedKernelGuards(),
                PrtsStartupLog.matchedModPatches()));
            if (KernelSettings.entityOrChunkParallelFast()) {
                ModMixinRiskStartupScanner.scanAndLogOnce(collectLoadedModJars());
            }
        }

        private static List<ModMixinRiskStartupScanner.ModJarSource> collectLoadedModJars() {
            List<ModMixinRiskStartupScanner.ModJarSource> out = new ArrayList<>();
            try {
                net.neoforged.fml.ModList modList = net.neoforged.fml.ModList.get();
                if (modList == null) {
                    return out;
                }
                for (net.neoforged.neoforgespi.language.IModFileInfo fileInfo : modList.getModFiles()) {
                    if (fileInfo == null || fileInfo.getFile() == null) {
                        continue;
                    }
                    java.nio.file.Path jarPath = fileInfo.getFile().getFilePath();
                    if (jarPath == null || !java.nio.file.Files.isRegularFile(jarPath)) {
                        continue;
                    }
                    String modId = fileInfo.getMods().isEmpty() ? "" : fileInfo.getMods().get(0).getModId();
                    if (modId != null && !modId.isEmpty()) {
                        out.add(new ModMixinRiskStartupScanner.ModJarSource(modId, jarPath));
                    }
                }
            } catch (Throwable ignored) {
            }
            return out;
        }

        @SubscribeEvent
        public void onServerStarted(ServerStartedEvent event) {
            int totalPlugins = 0;
            int paperPlugins = 0;
            try {
                if (Bukkit.getPluginManager() != null) {
                    Plugin[] plugins = Bukkit.getPluginManager().getPlugins();
                    totalPlugins = plugins.length;
                    for (Plugin plugin : plugins) {
                        if (plugin != null && PaperPluginLoaderRuntime.isPaperPlugin(plugin.getName())) {
                            paperPlugins++;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            PrtsStartupLog.logPluginBridge(totalPlugins, paperPlugins, Math.max(0, totalPlugins - paperPlugins));
            List<String> worlds = new ArrayList<>();
            for (ServerLevel level : event.getServer().getAllLevels()) {
                String id = level.dimension().location().toString();
                worlds.add(id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id);
            }
            int cores = Runtime.getRuntime().availableProcessors();
            int effectiveWorkers = DispatchPass.DispatchSettings.workerCount(KernelSettings.workerCountDeclared(), cores);
            boolean kernelOn = KernelSettings.enabled();
            boolean anyParallel = kernelOn
                && (KernelSettings.entityParallel() || KernelSettings.chunkParallel() || KernelSettings.modParallel());
            PrtsStartupLog.logReady(new PrtsStartupLog.ReadyStage(kernelOn, anyParallel,
                KernelModule.instance().activeWorkers(), effectiveWorkers, worlds));
        }
    }
    private static boolean reloadHookInstalled;
    private static boolean subscribed;

    private PrtsKernelEvents() {
    }

    /** Binds the kernel domains, installs the configuration reload hooks and synchronizes the
     * platform subscription once. */
    public static synchronized void register() {
        KernelWiring.installTwoOwners();
        PrtsEntityOwnershipEvents.registerIfDeclared();
        installVanillaGameEventProbe();
        installPlayerTickEventProbes();
        installTickAndDespawnEventProbes();
        installModdedBlockItemHandlerProbe();
        if (!reloadHookInstalled) {
            PrtsConfigManager.addReloadListener(PrtsKernelEvents::syncSubscription);
            PrtsConfigManager.addReloadListener(PrtsKernelEvents::requestReloadReset);
            NeoForge.EVENT_BUS.register(RESOURCE_TICK_LISTENER);
            reloadHookInstalled = true;
        }
        syncSubscription();
        logKernelWiringStage();
    }

    private static void logKernelWiringStage() {
        List<PrtsSeams.SeamState> seamStates = PrtsSeams.states(KernelSettings::categoryEnabled);
        List<String> unreachable = new ArrayList<>();
        for (PrtsSeams.SeamState seam : seamStates) {
            if (!seam.reachable()) {
                unreachable.add(seam.seam().seamId());
            }
        }
        int cores = Runtime.getRuntime().availableProcessors();
        int declared = KernelSettings.workerCountDeclared();
        int effective = DispatchPass.DispatchSettings.workerCount(declared, cores);
        PrtsStartupLog.logKernelWired(new PrtsStartupLog.KernelStage(
            KernelSettings.enabled(), KernelSettings.entityParallel(), KernelSettings.chunkParallel(),
            KernelSettings.modParallel(), declared, effective, OwnerScale.workerCountMax(), cores,
            seamStates.size() - unreachable.size(), seamStates.size(), unreachable));
    }

    private static void installVanillaGameEventProbe() {
        if (!(NeoForge.EVENT_BUS instanceof net.neoforged.bus.EventBus bus)) {
            GameEventFastTrack.installNeoForgeVanillaGameEventProbe(() -> true);
            return;
        }
        try {
            java.lang.reflect.Method getList =
                net.neoforged.bus.EventBus.class.getDeclaredMethod("getListenerList", Class.class);
            getList.setAccessible(true);
            net.neoforged.bus.ListenerList list = (net.neoforged.bus.ListenerList) getList.invoke(
                bus, net.neoforged.neoforge.event.VanillaGameEvent.class);
            GameEventFastTrack.installNeoForgeVanillaGameEventProbe(
                () -> list == null || list.getListeners().length > 0);
        } catch (Throwable ignored) {
            GameEventFastTrack.installNeoForgeVanillaGameEventProbe(() -> true);
        }
    }

    private static void installPlayerTickEventProbes() {
        if (!(NeoForge.EVENT_BUS instanceof net.neoforged.bus.EventBus bus)) {
            io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                .installNeoForgePlayerTickProbes(() -> true, () -> true);
            return;
        }
        try {
            java.lang.reflect.Method getList =
                net.neoforged.bus.EventBus.class.getDeclaredMethod("getListenerList", Class.class);
            getList.setAccessible(true);
            net.neoforged.bus.ListenerList preList = (net.neoforged.bus.ListenerList) getList.invoke(
                bus, net.neoforged.neoforge.event.tick.PlayerTickEvent.Pre.class);
            net.neoforged.bus.ListenerList postList = (net.neoforged.bus.ListenerList) getList.invoke(
                bus, net.neoforged.neoforge.event.tick.PlayerTickEvent.Post.class);
            io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                .installNeoForgePlayerTickProbes(
                    () -> preList == null || preList.getListeners().length > 0,
                    () -> postList == null || postList.getListeners().length > 0);
        } catch (Throwable ignored) {
            io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                .installNeoForgePlayerTickProbes(() -> true, () -> true);
        }
    }

    private static void installTickAndDespawnEventProbes() {
        if (!(NeoForge.EVENT_BUS instanceof net.neoforged.bus.EventBus bus)) {
            io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime
                .installCreateFluidSourceProbe(() -> true);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime
                .installMobDespawnProbe(() -> true);
            io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime
                .installLevelTickPreProbe(() -> true);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityClusterSensorForkJoin
                .installLivingVisibilityListenerProbe(() -> true);
            return;
        }
        try {
            java.lang.reflect.Method getList =
                net.neoforged.bus.EventBus.class.getDeclaredMethod("getListenerList", Class.class);
            getList.setAccessible(true);
            net.neoforged.bus.ListenerList fluidList = (net.neoforged.bus.ListenerList) getList.invoke(
                bus, net.neoforged.neoforge.event.level.block.CreateFluidSourceEvent.class);
            net.neoforged.bus.ListenerList despawnList = (net.neoforged.bus.ListenerList) getList.invoke(
                bus, net.neoforged.neoforge.event.entity.living.MobDespawnEvent.class);
            net.neoforged.bus.ListenerList levelPreList = (net.neoforged.bus.ListenerList) getList.invoke(
                bus, net.neoforged.neoforge.event.tick.LevelTickEvent.Pre.class);
            net.neoforged.bus.ListenerList visibilityList = (net.neoforged.bus.ListenerList) getList.invoke(
                bus, net.neoforged.neoforge.event.entity.living.LivingEvent.LivingVisibilityEvent.class);
            io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime
                .installCreateFluidSourceProbe(() -> fluidList == null || fluidList.getListeners().length > 0);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime
                .installMobDespawnProbe(() -> despawnList == null || despawnList.getListeners().length > 0);
            io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime
                .installLevelTickPreProbe(() -> levelPreList == null || levelPreList.getListeners().length > 0);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityClusterSensorForkJoin
                .installLivingVisibilityListenerProbe(() -> visibilityList == null || visibilityList.getListeners().length > 0);
        } catch (Throwable ignored) {
            io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime
                .installCreateFluidSourceProbe(() -> true);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime
                .installMobDespawnProbe(() -> true);
            io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime
                .installLevelTickPreProbe(() -> true);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityClusterSensorForkJoin
                .installLivingVisibilityListenerProbe(() -> true);
        }
    }

    private static void installModdedBlockItemHandlerProbe() {
        try {
            java.lang.reflect.Field providersField =
                net.neoforged.neoforge.capabilities.BlockCapability.class.getDeclaredField("providers");
            providersField.setAccessible(true);
            Object raw = providersField.get(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK);
            if (raw instanceof java.util.Map<?, ?> map) {
                io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime
                    .installModdedBlockItemHandlerProbe(block -> block != null && map.containsKey(block));
                return;
            }
        } catch (Throwable ignored) {
        }
        io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime
            .installModdedBlockItemHandlerProbe(null);
    }

    private static synchronized void syncSubscription() {
        boolean wanted = KernelSettings.enabled();
        if (wanted == subscribed) {
            return;
        }
        KernelModule module = KernelModule.instance();
        if (wanted) {
            if (KernelSettings.writePathGuard() || KernelSettings.writeVersionSlots()
                || KernelSettings.writeOwnerGrants() || KernelSettings.writeControlledSlot()) {
                module.installWritePathTap();
            } else {
                module.removeWritePathTap();
            }
            module.installWaitSiteTap();
            if (KernelSettings.selfTimers() || KernelSettings.commitLog()) {
                module.installLoadProbe();
                BukkitEventOrderObserver.install();
            }
            module.installUnloadDelivery();
            PrtsEntityOwnershipEvents.syncSubscription(true);
            NeoForge.EVENT_BUS.register(INSTANCE);
            subscribed = true;
            return;
        }
        module.removeWritePathTap();
        module.removeWaitSiteTap();
        module.removeLoadProbe();
        module.removeUnloadDelivery();
        BukkitEventOrderObserver.uninstall();
        PrtsEntityOwnershipEvents.syncSubscription(false);
        NeoForge.EVENT_BUS.unregister(INSTANCE);
        subscribed = false;
    }

    /** Asks the kernel for a whole reset of its readings, named after this session. */
    private static void requestReloadReset() {
        if (!KernelSettings.enabled()) {
            return;
        }
        KernelModule.instance().requestReadingsReset(KernelModule.HOST_RELOAD_RESET_SOURCE);
    }

    /** Opens the tick window the load sampler classifies its waits against. */
    @SubscribeEvent
    public void onServerTickPre(ServerTickEvent.Pre event) {
        PrtsLoadWatcher.tickEntered();
        KernelModule module = KernelModule.instance();
        module.noteTickSource(event.getServer());
        Thread runningThread = event.getServer().getRunningThread();
        module.noteTickThread(runningThread);
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch
            .bindHostThread(runningThread);
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
            .bindHostServer(event.getServer());
        if (KernelSettings.entityParallel() || KernelSettings.chunkParallel()) {
            io.izzel.arclight.common.prts.kernel.SharedRuntime.shared().ensurePool();
        }
        java.util.List<String> worlds = new java.util.ArrayList<>();
        for (ServerLevel level : event.getServer().getAllLevels()) {
            worlds.add(level.dimension().location().toString());
        }
        module.beginTickEarly(worlds);
    }

    /** Advances the kernel by one tick and then answers the requests queued for the owner while it ran;
     * the safe point stands after the whole tick, so it never clears a reading this tick judged. The
     * one chain of the process is adopted at that same boundary, after the safe point of the tick that
     * adopted it has run: the owner is bound inside the tick and a chain is taken at most once. */
    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        PrtsLoadWatcher.tickLeft();
        List<String> worlds = new ArrayList<>();
        for (ServerLevel level : event.getServer().getAllLevels()) {
            worlds.add(level.dimension().location().toString());
        }
        KernelModule module = KernelModule.instance();
        module.serverTick(worlds);
        module.markSafePoint();
        module.adoptCommitChainOnce();
    }

    /** A world the host unloaded hands the kernel its id, under the source the path that raised the
     * event reads as: nothing here names a source by hand. */
    @SubscribeEvent
    public void onLevelUnload(LevelEvent.Unload event) {
        ServerLevel level = (ServerLevel) event.getLevel();
        io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime.onWorldUnload(level);
        KernelModule.instance().noteWorldUnload(level.dimension().location().toString(),
            unloadSourceOf(level.getServer(), level));
    }

    /** The source of one delivery, read from what the two paths that post the event differ in: the
     * platform walks its level map and the world is still in it, while the removal path has already
     * taken the world out before it posts. Neither fact readable names the refusal. */
    private static String unloadSourceOf(MinecraftServer server, ServerLevel level) {
        if (server == null) {
            return KernelModule.UNKNOWN_UNLOAD_SOURCE;
        }
        for (ServerLevel stillListed : server.getAllLevels()) {
            if (stillListed == level) {
                return KernelModule.PLATFORM_UNLOAD_SOURCE;
            }
        }
        return KernelModule.HOST_UNLOAD_SOURCE;
    }

    /** The server is stopping: the entry snapshot is written before any world is touched, every world
     * it still carries is then flushed through the four step set, the chain is closed, and the terminal
     * snapshot is written whether those two succeeded or failed. Which of the flush and the close came
     * first is recorded by the kernel, not assumed here, and the unload the platform raises afterwards
     * leaves this record untouched, so the worlds are walked here. */
    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        KernelModule module = KernelModule.instance();
        module.terminateRconDeferrals();
        List<String> worlds = new ArrayList<>();
        for (ServerLevel level : event.getServer().getAllLevels()) {
            worlds.add(level.dimension().location().toString());
        }
        boolean writeSeal = KernelSettings.diagnosticsLogging() || CloseSealWriter.isDiagnosticDirConfigured();
        CloseSealWriter seal = writeSeal ? CloseSealWriter.forRun() : null;
        if (seal != null) {
            seal.entry(worlds, module);
        }
        try {
            if (seal != null) {
                seal.flushing();
            }
            WorldLifecycleWiring.onServerStopping(worlds);
            KernelModule.CommitClose close = module.closeCommitChain();
            if (seal != null) {
                seal.closed(close);
            }
        } catch (RuntimeException error) {
            if (seal != null) {
                seal.errored(error);
            }
            throw error;
        } finally {
            try {
                if (seal != null) {
                    seal.terminal(worlds, module);
                }
            } finally {
                // The domains close after the world flush and the terminal snapshot: a pending pass
                // is aborted, the arena is released and the owner settlement is written once.
                module.closeDomains();
            }
        }
    }
}
