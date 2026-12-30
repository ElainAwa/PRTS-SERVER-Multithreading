/* SPDX-License-Identifier: GPL-3.0-or-later */
/* The platform bindings of the ownership fixture; the verdict of its host entry decides the cancel
 * flag here, so the row counted as skipped is the row that is cancelled. */

package io.izzel.arclight.neoforge.prts.kernel;

import java.util.concurrent.atomic.LongAdder;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.FaultInjection;
import io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership;
import io.izzel.arclight.common.prts.support.EntityTickBindingPolicy;
import io.izzel.arclight.common.prts.support.PrtsHostTickCalls;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Binds the ownership fixture to the platform tick events; nothing is bound while it is off. */
public final class PrtsEntityOwnershipEvents {

    private static final PrtsEntityOwnershipEvents INSTANCE = new PrtsEntityOwnershipEvents();
    private static volatile boolean subscribed;
    private static volatile net.neoforged.bus.ListenerList preListenerList;
    private static volatile net.neoforged.bus.ListenerList postListenerList;
    private static volatile net.neoforged.bus.api.EventListener soloPreListener;
    private static volatile net.neoforged.bus.api.EventListener soloPostListener;
    private static final LongAdder SERVER_PRE = new LongAdder();
    private static final LongAdder ENTITY_PRE = new LongAdder();
    private static final LongAdder ENTITY_POST = new LongAdder();

    private PrtsEntityOwnershipEvents() {
    }

    /** Binds the real entity-tick entry while the kernel is enabled; the ownership action itself
     * remains behind the explicit fixture property, so this changes no default behavior. */
    public static synchronized void registerIfDeclared() {
        syncSubscription(KernelSettings.enabled());
        bindingDiagnostic();
    }

    /** Test-only binding diagnostics, gated by a JVM property; no formal output key. */
    public static synchronized void bindingDiagnostic() {
        if (!Boolean.getBoolean("arclight.prts.bindingDiag")) {
            return;
        }
        boolean kernel = KernelSettings.enabled();
        System.out.println("[PRTS] binding diag live=" + EntityTickOwnership.live()
            + " armed=" + EntityTickOwnership.armed()
            + " kernel=" + kernel
            + " shouldBind=" + EntityTickBindingPolicy.shouldBind(kernel)
            + " subscribed=" + subscribed
            + " entityOwnership=" + System.getProperty("arclight.prts.entityOwnership")
            + " entityCensus=" + System.getProperty("arclight.prts.entityCensus"));
    }

    public static synchronized boolean subscribedForDiagnostics() {
        return subscribed;
    }

    /** Follows the kernel subscription on/off. It is the real host entry; an unarmed fixture still
     * returns immediately, so no row is claimed unless the ownership fixture was explicitly armed. */
    public static synchronized void syncSubscription(boolean kernelEnabled) {
        boolean wanted = EntityTickBindingPolicy.shouldBind(kernelEnabled);
        if (wanted == subscribed) {
            return;
        }
        if (wanted) {
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .setPostReplay(PrtsEntityOwnershipEvents::replayPost);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .setPostReplayBatch(PrtsEntityOwnershipEvents::isSoloPostListener,
                    PrtsEntityOwnershipEvents::recordFastPostBatch);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .setPreBatch(PrtsEntityOwnershipEvents::isSoloPreListener,
                    PrtsEntityOwnershipEvents::recordFastPreBatch);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .setPreDispatcher(PrtsEntityOwnershipEvents::dispatchPreAllowed);
            net.neoforged.bus.ListenerList preList = listenerListOf(EntityTickEvent.Pre.class);
            net.neoforged.bus.ListenerList postList = listenerListOf(EntityTickEvent.Post.class);
            net.neoforged.bus.ListenerList playerPreList =
                listenerListOf(net.neoforged.neoforge.event.tick.PlayerTickEvent.Pre.class);
            net.neoforged.bus.ListenerList playerPostList =
                listenerListOf(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post.class);
            java.util.Set<net.neoforged.bus.api.EventListener> beforePre = snapshotListeners(preList);
            java.util.Set<net.neoforged.bus.api.EventListener> beforePost = snapshotListeners(postList);
            NeoForge.EVENT_BUS.register(INSTANCE);
            subscribed = true;
            preListenerList = preList;
            postListenerList = postList;
            soloPreListener = findAddedListener(preList, beforePre);
            soloPostListener = findAddedListener(postList, beforePost);
            EntityTickEventPartitioner.bindAll(
                preList, soloPreListener, PrtsEntityOwnershipEvents::recordPrtsPreAccounting,
                postList, soloPostListener, PrtsEntityOwnershipEvents::recordPrtsPostAccounting,
                playerPreList, playerPostList);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .setWorkerPreDispatcher(
                    EntityTickEventPartitioner::dispatchWorkerPreAllowed,
                    EntityTickEventPartitioner::dispatchHostPreAllowed,
                    EntityTickEventPartitioner::hasHostPreListeners);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .setWorkerPostDispatcher(
                    EntityTickEventPartitioner::dispatchWorkerPost,
                    EntityTickEventPartitioner::dispatchHostPost,
                    EntityTickEventPartitioner::hasHostPostListeners);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .setEntityHostPostFilter(EntityTickEventPartitioner::entityNeedsHostPost);
            io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                .installHostPlayerEventDispatchers(
                    EntityTickEventPartitioner::hasHostPlayerPreListeners,
                    EntityTickEventPartitioner::dispatchHostPlayerPre,
                    EntityTickEventPartitioner::hasHostPlayerPostListeners,
                    EntityTickEventPartitioner::dispatchHostPlayerPost);
        } else {
            soloPreListener = null;
            soloPostListener = null;
            EntityTickEventPartitioner.unbind();
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .setEntityHostPostFilter(null);
            io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                .installHostPlayerEventDispatchers(null, null, null, null);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .setWorkerPreDispatcher(null, null, null);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .setWorkerPostDispatcher(null, null, null);
            NeoForge.EVENT_BUS.unregister(INSTANCE);
            subscribed = false;
        }
        bindingDiagnostic();
    }

    /** Direct Pre dispatch for region-batched entity waves: returns true when the entity tick is
     * not canceled by any NeoForge {@link EntityTickEvent.Pre} listener. */
    private static boolean dispatchPreAllowed(net.minecraft.world.entity.Entity entity) {
        if (isSoloPreListener()) {
            ENTITY_PRE.increment();
            return true;
        }
        return !EventHooks.fireEntityTickPre(entity).isCanceled();
    }

    private static final boolean PER_TICK_DIAG = Boolean.getBoolean("arclight.prts.perTickDiag");

    private static void recordPrtsPreAccounting(net.minecraft.world.entity.Entity entity) {
        if (PER_TICK_DIAG || KernelSettings.diagnosticsLogging()) {
            ENTITY_PRE.increment();
        }
    }

    /** Direct post replay: skips event object allocation and bus dispatch when PRTS is the only
     * registered listener on {@link EntityTickEvent.Post}, falling back automatically to
     * {@link EventHooks#fireEntityTickPost} the moment any other listener registers. */
    private static void replayPost(net.minecraft.world.entity.Entity entity) {
        if (isSoloPostListener()) {
            recordPrtsPostAccounting(entity);
            return;
        }
        EventHooks.fireEntityTickPost(entity);
    }

    private static void recordPrtsPostAccounting(net.minecraft.world.entity.Entity entity) {
        if (PER_TICK_DIAG || KernelSettings.diagnosticsLogging()) {
            ENTITY_POST.increment();
        }
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
            .notePost(entity);
        EntityTickOwnership.endLegacyPoiScope();
        if (PrtsHostTickCalls.ARMED) {
            PrtsHostTickCalls.notePath(entity);
        }
    }

    /** Records a batch of solo-listener Post replays with one adder update. */
    public static void recordFastPostBatch(int count) {
        ENTITY_POST.add(count);
    }

    /** True only while PRTS is the sole registered listener on {@link EntityTickEvent.Pre}. */
    public static boolean isSoloPreListener() {
        return isSoleListener(preListenerList, soloPreListener);
    }

    /** True only while PRTS is the sole registered listener on {@link EntityTickEvent.Post}. */
    public static boolean isSoloPostListener() {
        return isSoleListener(postListenerList, soloPostListener);
    }

    private static boolean isSoleListener(net.neoforged.bus.ListenerList list,
                                          net.neoforged.bus.api.EventListener solo) {
        if (!subscribed || list == null || solo == null) {
            return false;
        }
        net.neoforged.bus.api.EventListener[] cur = list.getListeners();
        return cur.length == 1 && cur[0] == solo;
    }

    /** Records a Pre event handled via the solo-listener fast path. */
    public static void recordFastPre() {
        ENTITY_PRE.increment();
    }

    /** Records a batch of solo-listener Pre checks with one adder update. */
    public static void recordFastPreBatch(int count) {
        if (count > 0) {
            ENTITY_PRE.add(count);
        }
    }

    private static net.neoforged.bus.ListenerList listenerListOf(Class<?> eventClass) {
        if (!(NeoForge.EVENT_BUS instanceof net.neoforged.bus.EventBus bus)) {
            return null;
        }
        try {
            java.lang.reflect.Method getList =
                net.neoforged.bus.EventBus.class.getDeclaredMethod("getListenerList", Class.class);
            getList.setAccessible(true);
            return (net.neoforged.bus.ListenerList) getList.invoke(bus, eventClass);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static java.util.Set<net.neoforged.bus.api.EventListener> snapshotListeners(
            net.neoforged.bus.ListenerList list) {
        java.util.Set<net.neoforged.bus.api.EventListener> set =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        if (list != null) {
            for (net.neoforged.bus.api.EventListener listener : list.getListeners()) {
                set.add(listener);
            }
        }
        return set;
    }

    private static net.neoforged.bus.api.EventListener findAddedListener(
            net.neoforged.bus.ListenerList list,
            java.util.Set<net.neoforged.bus.api.EventListener> before) {
        if (list == null) {
            return null;
        }
        net.neoforged.bus.api.EventListener found = null;
        for (net.neoforged.bus.api.EventListener listener : list.getListeners()) {
            if (!before.contains(listener)) {
                if (found != null) {
                    return null;
                }
                found = listener;
            }
        }
        return found;
    }

    @SubscribeEvent
    public void onServerTickPre(ServerTickEvent.Pre event) {
        SERVER_PRE.increment();
        if (Boolean.getBoolean("arclight.prts.perTickDiag") && SERVER_PRE.sum() % 20L == 0L) {
            System.out.println("[PRTS] per-tick server_pre=" + SERVER_PRE.sum()
                + " entity_pre=" + ENTITY_PRE.sum() + " entity_post=" + ENTITY_POST.sum()
                + " ownershipRecords="
                + io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityOwnershipCensus.recordCalls()
                + " " + EntityTickOwnership.planDiagnostic());
        }
        EntityTickOwnership.onServerTickPre(event.getServer());
    }

    /** Cancelling the event skips the original tick of the row; the verdict of the entry, counted
     * right there, decides the flag. */
    @SubscribeEvent
    public void onEntityTickPre(EntityTickEvent.Pre event) {
        ENTITY_PRE.increment();
        if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
            .hasPending(event.getEntity())) {
            return;
        }
        int verdict = EntityTickOwnership.onEntityTickPre(event.getEntity());
        if (verdict == EntityTickOwnership.SKIP_HOST_TICK && !FaultInjection.ownershipSkipsIgnored()) {
            event.setCanceled(true);
        }
    }

    /** The host path ran the tick of this row; the independent counter records it. */
    @SubscribeEvent
    public void onEntityTickPost(EntityTickEvent.Post event) {
        ENTITY_POST.increment();
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
            .notePost(event.getEntity());
        EntityTickOwnership.endLegacyPoiScope();
        if (PrtsHostTickCalls.ARMED) {
            PrtsHostTickCalls.notePath(event.getEntity());
        }
    }

    @SubscribeEvent
    public void onServerTickPost(ServerTickEvent.Post event) {
        EntityTickOwnership.onServerTickPost();
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        if (!io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
            .awaitInFlightOnStop(5_000L)) {
            org.apache.logging.log4j.LogManager.getLogger("PRTS").warn(
                "owner batch bodies are still running while the server stops");
        }
        if (KernelSettings.diagnosticsLogging() || Boolean.getBoolean("arclight.prts.perTickDiag")) {
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .stopSummary();
        }
        if (Boolean.getBoolean("arclight.prts.perTickDiag")) {
            io.izzel.arclight.common.prts.kernel.KernelModule module =
                io.izzel.arclight.common.prts.kernel.KernelModule.instance();
            io.izzel.arclight.common.prts.kernel.commit.CommitController controller =
                module.commitController();
            io.izzel.arclight.common.prts.kernel.commit.CommitLog commits = module.commits();
            System.out.println("[PRTS] commit controller_publisher="
                + (controller == null ? "NONE" : controller.publisherWiring())
                + " controller_executable=" + (controller != null && controller.executable() ? 1 : 0)
                + " adoption_calls=" + module.commitAdoptionCalls()
                + " reservation_refusals=" + commits.reservationRefusals()
                + " ticket_stored=" + commits.ticketStored()
                + " typed_stored=" + commits.typedStored()
                + " binding_refusal=" + module.commitBindingRefusal()
                + " declarations_state=" + module.declarations().state() + "/"
                + module.declarations().size()
                + " plan_sequence=" + (module.plans().latest() == null ? -1L
                    : module.plans().latest().planSequence()));
            System.out.println("[PRTS] per-tick final server_pre=" + SERVER_PRE.sum()
                + " entity_pre=" + ENTITY_PRE.sum() + " entity_post=" + ENTITY_POST.sum()
                + " ownershipRecords="
                + io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityOwnershipCensus.recordCalls()
                + " " + EntityTickOwnership.planDiagnostic());
        }
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerNavigationWorker.close();
        EntityTickOwnership.clearResidualPoiScopes();
        if (Boolean.getBoolean("arclight.prts.perTickDiag")) {
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.StageCounters.dump();
        }
        EntityTickOwnership.shutdown();
    }
}