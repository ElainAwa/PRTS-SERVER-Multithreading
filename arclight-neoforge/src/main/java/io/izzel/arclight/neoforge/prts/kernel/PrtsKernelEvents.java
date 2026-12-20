/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.prts.kernel;

import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.WorldLifecycleWiring;
import io.izzel.arclight.common.prts.config.PrtsConfigManager;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.tick.GameEventFastTrack;
import io.izzel.arclight.common.prts.kernel.observe.BukkitEventOrderObserver;
import io.izzel.arclight.common.prts.kernel.observe.CloseSealWriter;
import io.izzel.arclight.common.prts.kernel.wiring.KernelWiring;
import io.izzel.arclight.common.prts.support.PrtsLoadWatcher;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Drives the kernel scaffolding from the platform tick event; listener and write/wait taps exist only
 * while the category is enabled, and a reload can add or remove them without restarting the process.
 */
public final class PrtsKernelEvents {

    private static final PrtsKernelEvents INSTANCE = new PrtsKernelEvents();
    private static final ResourceTickListener RESOURCE_TICK_LISTENER = new ResourceTickListener();

    /** Always-on low-overhead tick hook feeding the 2-second CPU and thread sampler for /prts status. */
    public static final class ResourceTickListener {

        @SubscribeEvent
        public void onTickPost(ServerTickEvent.Post event) {
            io.izzel.arclight.common.prts.kernel.observe.RuntimeResourceMonitor.onServerTick();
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
        if (!reloadHookInstalled) {
            PrtsConfigManager.addReloadListener(PrtsKernelEvents::syncSubscription);
            PrtsConfigManager.addReloadListener(PrtsKernelEvents::requestReloadReset);
            NeoForge.EVENT_BUS.register(RESOURCE_TICK_LISTENER);
            reloadHookInstalled = true;
        }
        syncSubscription();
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
            io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime
                .installCreateFluidSourceProbe(() -> fluidList == null || fluidList.getListeners().length > 0);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime
                .installMobDespawnProbe(() -> despawnList == null || despawnList.getListeners().length > 0);
            io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime
                .installLevelTickPreProbe(() -> levelPreList == null || levelPreList.getListeners().length > 0);
        } catch (Throwable ignored) {
            io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime
                .installCreateFluidSourceProbe(() -> true);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime
                .installMobDespawnProbe(() -> true);
            io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime
                .installLevelTickPreProbe(() -> true);
        }
    }

    private static synchronized void syncSubscription() {
        boolean wanted = KernelSettings.enabled();
        if (wanted == subscribed) {
            return;
        }
        KernelModule module = KernelModule.instance();
        if (wanted) {
            module.installWritePathTap();
            module.installWaitSiteTap();
            module.installLoadProbe();
            module.installUnloadDelivery();
            BukkitEventOrderObserver.install();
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
        CloseSealWriter seal = CloseSealWriter.forRun();
        seal.entry(worlds, module);
        try {
            seal.flushing();
            WorldLifecycleWiring.onServerStopping(worlds);
            seal.closed(module.closeCommitChain());
        } catch (RuntimeException error) {
            seal.errored(error);
            throw error;
        } finally {
            try {
                seal.terminal(worlds, module);
            } finally {
                // The domains close after the world flush and the terminal snapshot: a pending pass
                // is aborted, the arena is released and the owner settlement is written once.
                module.closeDomains();
            }
        }
    }
}
