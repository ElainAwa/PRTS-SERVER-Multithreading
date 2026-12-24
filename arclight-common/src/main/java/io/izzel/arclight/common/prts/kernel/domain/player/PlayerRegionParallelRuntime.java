/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.player;

import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.event.player.PlayerMoveEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Spatial-region parallel coordinator for intra-chunk player movement physics and healthy in-play
 * connection ticks. Separates Bukkit/NeoForge event decisions from pure collision/physics work so
 * plugins listening to PlayerMoveEvent or PlayerTickEvent keep exact main-thread semantics while
 * spatially disjoint player regions execute concurrently on the shared {@link WorkerPool}. */
public final class PlayerRegionParallelRuntime {

    /** Bridge on ServerGamePacketListenerImpl backing per-connection move batching and eligibility. */
    public interface MovePacketBridge {
        boolean prts$isMoveBatchEligible(ServerboundMovePlayerPacket packet);

        boolean prts$isTickParallelEligible(boolean foodListeners);

        void prts$queueMovePacket(ServerboundMovePlayerPacket packet);

        boolean prts$hasQueuedMoves();

        List<ServerboundMovePlayerPacket> prts$drainQueuedMoves();

        void prts$queuePostMoveAction(Runnable action);

        boolean prts$hasPostMoveActions();

        List<Runnable> prts$drainPostMoveActions();

        net.minecraft.world.InteractionHand prts$drainQueuedSwing();
    }

    /** Bridge on ServerGamePacketListenerImpl for non-blunt server-thread PlayerMoveEvent approval. */
    public interface MoveEventPreApprovalBridge {
        boolean prts$preApproveMoveEvent(ServerboundMovePlayerPacket packet);

        void prts$markMoveEventPreApproved(ServerboundMovePlayerPacket packet);

        boolean prts$consumeMoveEventPreApproved(ServerboundMovePlayerPacket packet);
    }

    /** Bridge on ServerPlayerGameMode to inspect active block-break state. */
    public interface GameModeBridge {
        boolean prts$isDestroyingOrDelayed();

        boolean prts$hasDelayedDestroy();
    }

    /** Bridge on Connection to coalesce high-frequency tick broadcast flushes to once per tick. */
    public interface CoalescedFlushBridge {
        boolean prts$consumeFlushDirty();
    }

    private static final GenericCancel NO_CANCEL = new GenericCancel() {
        @Override
        public boolean cancelled() {
            return false;
        }

        @Override
        public boolean cancel() {
            return false;
        }
    };

    private static final int REGION_SHIFT = 5; // 32x32 block spatial cells; 8-adjacent cells merge (64-block isolation)
    public static final String PLAYER_TICK_WITH_LISTENERS_MIN_PROPERTY =
        "arclight.prts.playerTickWithListenersMinPlayers";
    private static final int DEFAULT_PLAYER_TICK_WITH_LISTENERS_MIN = 2;
    private static final AtomicInteger NON_WORKER_ACTIVE = new AtomicInteger();
    private static final ThreadLocal<Boolean> FALLBACK_WORKER = new ThreadLocal<>();

    private static final List<ServerGamePacketListenerImpl> PENDING_MOVE_HANDLERS = new ArrayList<>(512);
    private static boolean flushingMoves;

    private static volatile BooleanSupplier neoForgePlayerTickPreProbe = () -> true;
    private static volatile BooleanSupplier neoForgePlayerTickPostProbe = () -> true;
    private static volatile BooleanSupplier hostPlayerPrePresentProbe;
    private static volatile BooleanSupplier hostPlayerPostPresentProbe;
    private static volatile Consumer<net.minecraft.world.entity.player.Player> hostPlayerPreDispatcher;
    private static volatile Consumer<net.minecraft.world.entity.player.Player> hostPlayerPostDispatcher;
    private static volatile boolean batchedHostPlayerEventsActive;
    private static final java.util.concurrent.ConcurrentLinkedQueue<net.minecraft.world.entity.player.Player>
        DEFERRED_HOST_PLAYER_POST = new java.util.concurrent.ConcurrentLinkedQueue<>();

    private static final AtomicLong PARALLEL_MOVE_WAVES = new AtomicLong();
    private static final AtomicLong PARALLEL_MOVE_PACKETS = new AtomicLong();
    private static final AtomicLong PARALLEL_TICK_WAVES = new AtomicLong();
    private static final AtomicLong PARALLEL_TICK_CONNECTIONS = new AtomicLong();
    private static final AtomicLong SERIAL_FALLBACK_CONNECTIONS = new AtomicLong();

    private static final ClassValue<Boolean> PURE_ENTITY_INSIDE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> c = type; c != null && c != BlockBehaviour.class; c = c.getSuperclass()) {
                if (!c.getName().startsWith("net.minecraft.")) {
                    return Boolean.FALSE;
                }
                try {
                    c.getDeclaredMethod("entityInside",
                        BlockState.class, Level.class, net.minecraft.core.BlockPos.class, Entity.class);
                    return Boolean.FALSE;
                } catch (NoSuchMethodException ignored) {
                } catch (Throwable ignored) {
                    return Boolean.FALSE;
                }
            }
            return Boolean.TRUE;
        }
    };

    private static final ClassValue<Boolean> PURE_STEP_ON = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> c = type; c != null && c != Block.class; c = c.getSuperclass()) {
                if (!c.getName().startsWith("net.minecraft.")) {
                    return Boolean.FALSE;
                }
            }
            try {
                return type.getMethod("stepOn",
                    Level.class, net.minecraft.core.BlockPos.class, BlockState.class, Entity.class)
                    .getDeclaringClass() == Block.class;
            } catch (Throwable ignored) {
                return Boolean.FALSE;
            }
        }
    };

    private PlayerRegionParallelRuntime() {
    }

    /** Installs live NeoForge EventBus listener probes for PlayerTickEvent.Pre and Post. */
    public static void installNeoForgePlayerTickProbes(BooleanSupplier preProbe,
                                                       BooleanSupplier postProbe) {
        neoForgePlayerTickPreProbe = preProbe != null ? preProbe : () -> true;
        neoForgePlayerTickPostProbe = postProbe != null ? postProbe : () -> true;
    }

    /** Installs host-only PlayerTickEvent.Pre/Post batch dispatchers so worker player waves avoid
     * 2xN synchronous callOnHost round-trips. */
    public static void installHostPlayerEventDispatchers(
            BooleanSupplier hasHostPre,
            Consumer<net.minecraft.world.entity.player.Player> hostPre,
            BooleanSupplier hasHostPost,
            Consumer<net.minecraft.world.entity.player.Player> hostPost) {
        hostPlayerPrePresentProbe = hasHostPre;
        hostPlayerPreDispatcher = hostPre;
        hostPlayerPostPresentProbe = hasHostPost;
        hostPlayerPostDispatcher = hostPost;
    }

    /** True while a player connection wave has already pre-dispatched host Pre listeners and will
     * batch-replay host Post listeners on the host thread after workers finish. */
    public static boolean isBatchedHostPlayerEventsActive() {
        return batchedHostPlayerEventsActive;
    }

    /** Records a player that reached PlayerTickEvent.Post on a worker for host-thread batch replay. */
    public static void recordDeferredHostPlayerPost(net.minecraft.world.entity.player.Player player) {
        if (player != null) {
            DEFERRED_HOST_PLAYER_POST.add(player);
        }
    }

    /** Whether any NeoForge mod listener is registered for PlayerTickEvent.Pre. */
    public static boolean hasNeoForgePlayerTickPreListeners() {
        return neoForgePlayerTickPreProbe.getAsBoolean();
    }

    /** Whether any NeoForge mod listener is registered for PlayerTickEvent.Post. */
    public static boolean hasNeoForgePlayerTickPostListeners() {
        return neoForgePlayerTickPostProbe.getAsBoolean();
    }

    /** Whether flushAllMoves/flushConnection is currently replaying moves or post-move actions. */
    public static boolean isFlushingMoves() {
        return flushingMoves;
    }

    /** Whether the calling thread is executing inside a player-region parallel worker wave. */
    public static boolean isWorkerActive() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            return wt.playerRegionWorker;
        }
        return NON_WORKER_ACTIVE.get() != 0 && Boolean.TRUE.equals(FALLBACK_WORKER.get());
    }

    /** Returns true when the block class inherits BlockBehaviour.entityInside without overriding it. */
    public static boolean isPureEntityInsideBlock(Block block) {
        return block != null && isPureEntityInsideType(block.getClass());
    }

    /** Returns true when the block class inherits Block.stepOn without overriding it. */
    public static boolean isPureStepOnBlock(Block block) {
        return block != null && isPureStepOnType(block.getClass());
    }

    static boolean isPureEntityInsideType(Class<?> type) {
        return type != null && PURE_ENTITY_INSIDE.get(type);
    }

    static boolean isPureStepOnType(Class<?> type) {
        return type != null && PURE_STEP_ON.get(type);
    }

    /** Batches an eligible intra-chunk move packet for parallel execution when entityParallel is on. */
    public static boolean tryEnqueueMove(ServerGamePacketListenerImpl handler,
                                         ServerboundMovePlayerPacket packet) {
        if (flushingMoves || isWorkerActive() || !KernelSettings.entityParallel()) {
            return false;
        }
        if (handler != null && handler.player != null
            && handler.player.serverLevel().getServer().getPlayerCount() < 2) {
            return false;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (pool == null || !pool.accepting() || pool.count() < 2) {
            return false;
        }
        if (!((Object) handler instanceof MovePacketBridge bridge)) {
            return false;
        }
        if (!bridge.prts$isMoveBatchEligible(packet)) {
            if (bridge.prts$hasQueuedMoves()) {
                flushConnection(handler);
            }
            return false;
        }
        boolean wasEmpty = !bridge.prts$hasQueuedMoves();
        bridge.prts$queueMovePacket(packet);
        if (wasEmpty) {
            PENDING_MOVE_HANDLERS.add(handler);
        }
        return true;
    }

    /** Flushes moves before a position-sensitive non-move packet arrives on this connection. When
     * enough players already have queued moves, flushes the whole batch in parallel on WorkerPool
     * instead of draining connections serially one by one. */
    public static void flushForNonMovePacket(ServerGamePacketListenerImpl handler) {
        if (handler == null || isWorkerActive()) {
            return;
        }
        if (!((Object) handler instanceof MovePacketBridge bridge)
            || (!bridge.prts$hasQueuedMoves() && !bridge.prts$hasPostMoveActions())) {
            return;
        }
        if (!flushingMoves && PENDING_MOVE_HANDLERS.size() >= 8) {
            flushAllMoves();
            return;
        }
        flushConnection(handler);
    }

    /** Drains one connection's pending moves serially on the server thread before any non-move packet,
     * teleport, or disconnect, preserving strict per-connection packet ordering. */
    public static void flushConnection(ServerGamePacketListenerImpl handler) {
        if (handler == null || isWorkerActive()) {
            return;
        }
        if (!((Object) handler instanceof MovePacketBridge bridge)
            || (!bridge.prts$hasQueuedMoves() && !bridge.prts$hasPostMoveActions())) {
            return;
        }
        List<ServerboundMovePlayerPacket> packets = bridge.prts$drainQueuedMoves();
        net.minecraft.world.InteractionHand swing = bridge.prts$drainQueuedSwing();
        List<Runnable> postActions = bridge.prts$drainPostMoveActions();
        boolean prev = flushingMoves;
        flushingMoves = true;
        try {
            if (packets != null) {
                for (int i = 0, n = packets.size(); i < n; i++) {
                    handler.handleMovePlayer(packets.get(i));
                }
            }
            if (swing != null && handler.player != null && !handler.player.isRemoved()) {
                handler.player.resetLastActionTime();
                handler.player.swing(swing);
            }
            if (postActions != null) {
                for (int i = 0, n = postActions.size(); i < n; i++) {
                    postActions.get(i).run();
                }
            }
        } finally {
            flushingMoves = prev;
        }
    }

    /** Executes all queued intra-chunk move packets across spatially disjoint player clusters. */
    public static void flushAllMoves() {
        if (flushingMoves || isWorkerActive() || PENDING_MOVE_HANDLERS.isEmpty()) {
            return;
        }
        List<ServerGamePacketListenerImpl> snapshot = new ArrayList<>(PENDING_MOVE_HANDLERS);
        PENDING_MOVE_HANDLERS.clear();

        List<ServerGamePacketListenerImpl> activeHandlers = new ArrayList<>(snapshot.size());
        List<List<ServerboundMovePlayerPacket>> activePackets = new ArrayList<>(snapshot.size());
        List<net.minecraft.world.InteractionHand> activeSwings = new ArrayList<>(snapshot.size());
        List<List<Runnable>> activePostActions = new ArrayList<>(snapshot.size());
        int totalPackets = 0;

        for (int i = 0, n = snapshot.size(); i < n; i++) {
            ServerGamePacketListenerImpl h = snapshot.get(i);
            if (!((Object) h instanceof MovePacketBridge bridge)) {
                continue;
            }
            List<ServerboundMovePlayerPacket> pkts = bridge.prts$drainQueuedMoves();
            net.minecraft.world.InteractionHand swing = bridge.prts$drainQueuedSwing();
            List<Runnable> post = bridge.prts$drainPostMoveActions();
            boolean hasPkts = pkts != null && !pkts.isEmpty();
            boolean hasPost = post != null && !post.isEmpty();
            if (!hasPkts && swing == null && !hasPost) {
                continue;
            }
            if (h.player == null || h.player.isRemoved() || !h.player.isAlive()
                || !h.isAcceptingMessages()) {
                continue;
            }
            activeHandlers.add(h);
            activePackets.add(hasPkts ? pkts : List.of());
            activeSwings.add(swing);
            activePostActions.add(hasPost ? post : null);
            if (hasPkts) {
                totalPackets += pkts.size();
            }
        }
        if (activeHandlers.isEmpty()) {
            return;
        }

        WorkerPool pool = SharedRuntime.shared().pool();
        boolean canParallel = KernelSettings.entityParallel()
            && pool != null && pool.accepting() && pool.count() >= 2
            && activeHandlers.size() >= 2;

        boolean hasMoveListeners = PlayerMoveEvent.getHandlerList().getRegisteredListeners().length > 0;
        if (canParallel && hasMoveListeners) {
            // Non-blunt separation: evaluate Bukkit PlayerMoveEvent on Server thread first so
            // cancellations/teleports happen synchronously, while approved moves run physics in parallel.
            List<ServerGamePacketListenerImpl> approvedHandlers = new ArrayList<>(activeHandlers.size());
            List<List<ServerboundMovePlayerPacket>> approvedPackets = new ArrayList<>(activeHandlers.size());
            List<net.minecraft.world.InteractionHand> approvedSwings = new ArrayList<>(activeHandlers.size());
            List<List<Runnable>> approvedPostActions = new ArrayList<>(activeHandlers.size());
            int approvedTotal = 0;
            boolean prev = flushingMoves;
            flushingMoves = true;
            try {
                for (int i = 0, n = activeHandlers.size(); i < n; i++) {
                    ServerGamePacketListenerImpl h = activeHandlers.get(i);
                    List<ServerboundMovePlayerPacket> pkts = activePackets.get(i);
                    net.minecraft.world.InteractionHand swing = activeSwings.get(i);
                    List<Runnable> post = activePostActions.get(i);
                    if (!((Object) h instanceof MoveEventPreApprovalBridge preBridge)) {
                        for (int p = 0, pn = pkts.size(); p < pn; p++) {
                            h.handleMovePlayer(pkts.get(p));
                        }
                        if (swing != null && h.player != null && !h.player.isRemoved()) {
                            h.player.resetLastActionTime();
                            h.player.swing(swing);
                        }
                        runPostActions(h, post);
                        continue;
                    }
                    List<ServerboundMovePlayerPacket> kept = null;
                    for (int p = 0, pn = pkts.size(); p < pn; p++) {
                        ServerboundMovePlayerPacket pkt = pkts.get(p);
                        if (!preBridge.prts$preApproveMoveEvent(pkt)) {
                            break;
                        }
                        preBridge.prts$markMoveEventPreApproved(pkt);
                        if (kept == null) {
                            kept = new ArrayList<>(pn - p);
                        }
                        kept.add(pkt);
                    }
                    if (kept != null && !kept.isEmpty()) {
                        approvedHandlers.add(h);
                        approvedPackets.add(kept);
                        approvedSwings.add(swing);
                        approvedPostActions.add(post);
                        approvedTotal += kept.size();
                    } else {
                        if (swing != null && h.player != null && !h.player.isRemoved()) {
                            h.player.resetLastActionTime();
                            h.player.swing(swing);
                        }
                        runPostActions(h, post);
                    }
                }
            } finally {
                flushingMoves = prev;
            }
            activeHandlers = approvedHandlers;
            activePackets = approvedPackets;
            activeSwings = approvedSwings;
            activePostActions = approvedPostActions;
            totalPackets = approvedTotal;
            if (activeHandlers.isEmpty()) {
                return;
            }
            canParallel = activeHandlers.size() >= 2;
        }

        if (!canParallel) {
            boolean prev = flushingMoves;
            flushingMoves = true;
            try {
                for (int i = 0, n = activeHandlers.size(); i < n; i++) {
                    ServerGamePacketListenerImpl h = activeHandlers.get(i);
                    List<ServerboundMovePlayerPacket> pkts = activePackets.get(i);
                    for (int p = 0, pn = pkts.size(); p < pn; p++) {
                        h.handleMovePlayer(pkts.get(p));
                    }
                    net.minecraft.world.InteractionHand swing = activeSwings.get(i);
                    if (swing != null && h.player != null && !h.player.isRemoved()) {
                        h.player.resetLastActionTime();
                        h.player.swing(swing);
                    }
                    runPostActions(h, activePostActions.get(i));
                }
            } finally {
                flushingMoves = prev;
            }
            return;
        }

        int n = activeHandlers.size();
        long[] worldIds = new long[n];
        int[] cellXs = new int[n];
        int[] cellZs = new int[n];
        for (int i = 0; i < n; i++) {
            ServerPlayer sp = activeHandlers.get(i).player;
            worldIds[i] = worldIncarnationOf(sp.serverLevel());
            cellXs[i] = sp.getBlockX() >> REGION_SHIFT;
            cellZs[i] = sp.getBlockZ() >> REGION_SHIFT;
        }
        int[][] clusters = clusterDisjoint(worldIds, cellXs, cellZs);
        OwnerWorkerSideEffects[] sideEffects = new OwnerWorkerSideEffects[n];
        Throwable[] failures = new Throwable[n];

        final List<ServerGamePacketListenerImpl> handlersRef = activeHandlers;
        final List<List<ServerboundMovePlayerPacket>> packetsRef = activePackets;
        final List<net.minecraft.world.InteractionHand> swingsRef = activeSwings;

        boolean prev = flushingMoves;
        flushingMoves = true;
        try {
            dispatchClustersOnWorkers(pool, clusters, (from, to) -> {
                for (int c = from; c < to; c++) {
                    int[] members = clusters[c];
                    for (int m = 0; m < members.length; m++) {
                        int idx = members[m];
                        ServerGamePacketListenerImpl h = handlersRef.get(idx);
                        List<ServerboundMovePlayerPacket> pkts = packetsRef.get(idx);
                        sideEffects[idx] = runPlayerMoveOnWorker(h, pkts, swingsRef.get(idx), failures, idx);
                    }
                }
            });
            PARALLEL_MOVE_WAVES.incrementAndGet();
            PARALLEL_MOVE_PACKETS.addAndGet(totalPackets);

            for (int i = 0; i < n; i++) {
                if (sideEffects[i] != null) {
                    sideEffects[i].flushOnServerThread();
                }
            }
            for (int i = 0; i < n; i++) {
                if (failures[i] != null) {
                    rethrow(failures[i]);
                }
            }
            for (int i = 0; i < n; i++) {
                runPostActions(handlersRef.get(i), activePostActions.get(i));
            }
        } finally {
            flushingMoves = prev;
        }
    }

    private static void runPostActions(ServerGamePacketListenerImpl h, List<Runnable> post) {
        if (post == null || post.isEmpty()) {
            return;
        }
        if (h.player == null || h.player.isRemoved() || !h.isAcceptingMessages()) {
            return;
        }
        for (int a = 0, an = post.size(); a < an; a++) {
            post.get(a).run();
        }
    }

    /** Executes eligible in-play Connection.tick() calls concurrently across disjoint player clusters,
     * then flushes deferred side effects in deterministic order and runs serial connections on host. */
    public static void runParallelConnectionTicks(List<Connection> snapshot,
                                                  Consumer<Connection> tickOneSerial) {
        int total = snapshot.size();
        if (total == 0) {
            return;
        }
        // When NeoForge mods listen to PlayerTickEvent.Pre/Post, each worker player tick round-trips
        // twice to the host via OwnerHostEventDispatch; keep modest player counts inline to avoid
        // worker/host park-unpark ping-pong while move-packet batching stays parallel.
        if ((hasNeoForgePlayerTickPreListeners() || hasNeoForgePlayerTickPostListeners())
            && total < playerTickWithListenersMinPlayers()) {
            SERIAL_FALLBACK_CONNECTIONS.addAndGet(total);
            for (int i = 0; i < total; i++) {
                Connection conn = snapshot.get(i);
                if (conn != null) {
                    tickOneSerial.accept(conn);
                }
            }
            return;
        }
        List<Connection> parallelConns = new ArrayList<>(total);
        List<ServerPlayer> parallelPlayers = new ArrayList<>(total);
        List<Connection> serialConns = new ArrayList<>(16);

        boolean foodListeners = hasFoodOrRegainListeners();
        WorkerPool pool = SharedRuntime.shared().pool();
        if (total >= 64 && pool != null && pool.accepting() && pool.count() >= 2) {
            ServerPlayer[] eligiblePlayers = new ServerPlayer[total];
            pool.parallelFor(total, 32, (from, to) -> {
                for (int i = from; i < to; i++) {
                    Connection conn = snapshot.get(i);
                    if (conn == null || conn.isConnecting() || !conn.isConnected()) {
                        continue;
                    }
                    if (conn.getPacketListener() instanceof ServerGamePacketListenerImpl sgpl
                        && (Object) sgpl instanceof MovePacketBridge bridge
                        && bridge.prts$isTickParallelEligible(foodListeners)) {
                        eligiblePlayers[i] = sgpl.player;
                    }
                }
            });
            for (int i = 0; i < total; i++) {
                ServerPlayer sp = eligiblePlayers[i];
                Connection conn = snapshot.get(i);
                if (sp != null) {
                    parallelConns.add(conn);
                    parallelPlayers.add(sp);
                } else {
                    serialConns.add(conn);
                }
            }
        } else {
            for (int i = 0; i < total; i++) {
                Connection conn = snapshot.get(i);
                if (conn == null || conn.isConnecting() || !conn.isConnected()) {
                    serialConns.add(conn);
                    continue;
                }
                if (conn.getPacketListener() instanceof ServerGamePacketListenerImpl sgpl
                    && (Object) sgpl instanceof MovePacketBridge bridge
                    && bridge.prts$isTickParallelEligible(foodListeners)) {
                    parallelConns.add(conn);
                    parallelPlayers.add(sgpl.player);
                } else {
                    serialConns.add(conn);
                }
            }
        }

        int n = parallelConns.size();
        if (n >= 2 && pool != null && pool.accepting() && pool.count() >= 2) {
            long[] worldIds = new long[n];
            int[] cellXs = new int[n];
            int[] cellZs = new int[n];
            for (int i = 0; i < n; i++) {
                ServerPlayer sp = parallelPlayers.get(i);
                worldIds[i] = worldIncarnationOf(sp.serverLevel());
                cellXs[i] = sp.getBlockX() >> REGION_SHIFT;
                cellZs[i] = sp.getBlockZ() >> REGION_SHIFT;
            }
            int[][] clusters = clusterDisjoint(worldIds, cellXs, cellZs);
            if (clusters.length < 2) {
                for (int i = 0; i < n; i++) {
                    serialConns.add(parallelConns.get(i));
                }
            } else {
                OwnerWorkerSideEffects[] sideEffects = new OwnerWorkerSideEffects[n];
                Throwable[] failures = new Throwable[n];

                // Partition serial connections into spatially disjoint (can overlap on host while
                // workers run parallel clusters) vs. nearby (must wait until after parallel wave).
                List<Connection> overlapSerial = null;
                List<Connection> postWaveSerial = serialConns;
                if (!serialConns.isEmpty()) {
                    List<Connection> disjoint = null;
                    List<Connection> nearby = null;
                    for (int i = 0, sn = serialConns.size(); i < sn; i++) {
                        Connection sc = serialConns.get(i);
                        if (sc == null) {
                            continue;
                        }
                        if (isSerialConnDisjointFromParallel(sc, worldIds, cellXs, cellZs, n)) {
                            if (disjoint == null) {
                                disjoint = new ArrayList<>(4);
                            }
                            disjoint.add(sc);
                        } else {
                            if (nearby == null) {
                                nearby = new ArrayList<>(4);
                            }
                            nearby.add(sc);
                        }
                    }
                    if (disjoint != null && !disjoint.isEmpty()) {
                        overlapSerial = disjoint;
                        postWaveSerial = nearby != null ? nearby : List.of();
                    }
                }
                Runnable hostOverlap = null;
                if (overlapSerial != null) {
                    final List<Connection> overlapList = overlapSerial;
                    SERIAL_FALLBACK_CONNECTIONS.addAndGet(overlapList.size());
                    hostOverlap = () -> {
                        for (int i = 0, on = overlapList.size(); i < on; i++) {
                            tickOneSerial.accept(overlapList.get(i));
                            OwnerReadDemand.service();
                            OwnerHostEventDispatch.service();
                            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                                .drainWorkerSupportQueueIfHost();
                        }
                    };
                }

                Consumer<net.minecraft.world.entity.player.Player> hostPre = hostPlayerPreDispatcher;
                Consumer<net.minecraft.world.entity.player.Player> hostPost = hostPlayerPostDispatcher;
                boolean batchHostEvents = hostPre != null && hostPost != null
                    && io.izzel.arclight.common.mod.server.ArclightServer.isPrimaryThread();
                if (batchHostEvents) {
                    BooleanSupplier preCheck = hostPlayerPrePresentProbe;
                    if (hasNeoForgePlayerTickPreListeners() && (preCheck == null || preCheck.getAsBoolean())) {
                        for (int i = 0; i < n; i++) {
                            ServerPlayer sp = parallelPlayers.get(i);
                            if (sp != null && !sp.isRemoved()) {
                                hostPre.accept(sp);
                            }
                        }
                    }
                    DEFERRED_HOST_PLAYER_POST.clear();
                    batchedHostPlayerEventsActive = true;
                }
                try {
                    dispatchClustersOnWorkers(pool, clusters, (from, to) -> {
                        for (int c = from; c < to; c++) {
                            int[] members = clusters[c];
                            for (int m = 0; m < members.length; m++) {
                                int idx = members[m];
                                sideEffects[idx] = runConnectionTickOnWorker(
                                    parallelConns.get(idx), parallelPlayers.get(idx), failures, idx);
                            }
                        }
                    }, hostOverlap);
                } finally {
                    batchedHostPlayerEventsActive = false;
                }
                PARALLEL_TICK_WAVES.incrementAndGet();
                PARALLEL_TICK_CONNECTIONS.addAndGet(n);

                for (int i = 0; i < n; i++) {
                    if (sideEffects[i] != null) {
                        sideEffects[i].flushOnServerThread();
                    }
                }
                if (batchHostEvents) {
                    net.minecraft.world.entity.player.Player deferredPlayer;
                    while ((deferredPlayer = DEFERRED_HOST_PLAYER_POST.poll()) != null) {
                        if (!deferredPlayer.isRemoved()) {
                            hostPost.accept(deferredPlayer);
                        }
                    }
                }
                for (int i = 0; i < n; i++) {
                    if (failures[i] != null) {
                        // Re-run failed connection through host exception handler so memory/network
                        // disconnect error reporting matches vanilla ServerConnectionListener exactly.
                        tickOneSerial.accept(parallelConns.get(i));
                    }
                }
                serialConns = postWaveSerial;
            }
        } else {
            for (int i = 0; i < n; i++) {
                serialConns.add(parallelConns.get(i));
            }
        }

        if (!serialConns.isEmpty()) {
            SERIAL_FALLBACK_CONNECTIONS.addAndGet(serialConns.size());
            for (int i = 0, sn = serialConns.size(); i < sn; i++) {
                Connection conn = serialConns.get(i);
                if (conn != null) {
                    tickOneSerial.accept(conn);
                }
            }
        }
    }

    private static int playerTickWithListenersMinPlayers() {
        String raw = System.getProperty(PLAYER_TICK_WITH_LISTENERS_MIN_PROPERTY);
        if (raw == null || raw.isBlank()) {
            return DEFAULT_PLAYER_TICK_WITH_LISTENERS_MIN;
        }
        try {
            return Math.max(2, Integer.parseInt(raw.trim()));
        } catch (NumberFormatException ignored) {
            return DEFAULT_PLAYER_TICK_WITH_LISTENERS_MIN;
        }
    }

    /** Returns true when any Bukkit plugin listens to FoodLevelChangeEvent or EntityRegainHealthEvent. */
    public static boolean hasFoodOrRegainListeners() {
        return org.bukkit.event.entity.FoodLevelChangeEvent.getHandlerList().getRegisteredListeners().length > 0
            || org.bukkit.event.entity.EntityRegainHealthEvent.getHandlerList().getRegisteredListeners().length > 0;
    }

    /** Completed off-host parallel ServerPlayer entity-tick wave awaiting deterministic host flush. */
    public static final class PreparedPlayerWave {
        private final List<ServerPlayer> players;
        private final OwnerWorkerSideEffects[] sideEffects;
        private final Throwable[] failures;

        PreparedPlayerWave(List<ServerPlayer> players, OwnerWorkerSideEffects[] sideEffects,
                           Throwable[] failures) {
            this.players = players;
            this.sideEffects = sideEffects;
            this.failures = failures;
        }

        public List<ServerPlayer> players() {
            return this.players;
        }
    }

    /** Returns true when {@code players} form at least two spatially disjoint 32x32 clusters on an
     * active WorkerPool, allowing callers to pre-dispatch host events without redundant fallback. */
    public static boolean hasDisjointPlayerClusters(List<ServerPlayer> players) {
        int n = players != null ? players.size() : 0;
        WorkerPool pool = SharedRuntime.shared().pool();
        if (n < 2 || pool == null || !pool.accepting() || pool.count() < 2) {
            return false;
        }
        long[] worldIds = new long[n];
        int[] cellXs = new int[n];
        int[] cellZs = new int[n];
        for (int i = 0; i < n; i++) {
            ServerPlayer sp = players.get(i);
            worldIds[i] = worldIncarnationOf(sp.serverLevel());
            cellXs[i] = sp.getBlockX() >> REGION_SHIFT;
            cellZs[i] = sp.getBlockZ() >> REGION_SHIFT;
        }
        return clusterDisjoint(worldIds, cellXs, cellZs).length >= 2;
    }

    /** Executes eligible ServerPlayer entity-list ticks concurrently across spatially disjoint
     * 32x32 player clusters on WorkerPool without flushing side effects yet, allowing multi-world
     * ticks to overlap player entity waves across dimensions before host-thread flush. */
    public static PreparedPlayerWave prepareParallelPlayerEntityTicks(List<ServerPlayer> players) {
        int n = players.size();
        WorkerPool pool = SharedRuntime.shared().pool();
        if (n < 2 || pool == null || !pool.accepting() || pool.count() < 2) {
            return null;
        }
        long[] worldIds = new long[n];
        int[] cellXs = new int[n];
        int[] cellZs = new int[n];
        for (int i = 0; i < n; i++) {
            ServerPlayer sp = players.get(i);
            worldIds[i] = worldIncarnationOf(sp.serverLevel());
            cellXs[i] = sp.getBlockX() >> REGION_SHIFT;
            cellZs[i] = sp.getBlockZ() >> REGION_SHIFT;
        }
        int[][] clusters = clusterDisjoint(worldIds, cellXs, cellZs);
        if (clusters.length < 2) {
            return null;
        }
        OwnerWorkerSideEffects[] sideEffects = new OwnerWorkerSideEffects[n];
        Throwable[] failures = new Throwable[n];

        dispatchClustersOnWorkers(pool, clusters, (from, to) -> {
            for (int c = from; c < to; c++) {
                int[] members = clusters[c];
                for (int m = 0; m < members.length; m++) {
                    int idx = members[m];
                    ServerPlayer sp = players.get(idx);
                    sideEffects[idx] = runPlayerEntityTickOnWorker(sp, failures, idx);
                }
            }
        });
        return new PreparedPlayerWave(players, sideEffects, failures);
    }

    /** Flushes a pre-computed parallel ServerPlayer entity-tick wave on the primary server thread
     * in ascending player order, falling back to serialTick for any player that threw off-host. */
    public static void finishPreparedPlayerEntityTicks(PreparedPlayerWave wave,
                                                       Consumer<ServerPlayer> serialTick) {
        List<ServerPlayer> players = wave.players;
        OwnerWorkerSideEffects[] sideEffects = wave.sideEffects;
        Throwable[] failures = wave.failures;
        for (int i = 0, n = players.size(); i < n; i++) {
            if (sideEffects[i] != null) {
                sideEffects[i].flushOnServerThread();
            }
            if (failures[i] != null) {
                ServerPlayer sp = players.get(i);
                if (!sp.isRemoved()) {
                    serialTick.accept(sp);
                }
            }
        }
    }

    /** Executes eligible ServerPlayer entity-list ticks concurrently across spatially disjoint
     * 32x32 player clusters on WorkerPool, flushing deferred side effects in ascending order. */
    public static void runParallelPlayerEntityTicks(List<ServerPlayer> players,
                                                    Consumer<ServerPlayer> serialTick) {
        runParallelPlayerEntityTicks(players, serialTick, null, null);
    }

    /** Executes eligible ServerPlayer entity-list ticks concurrently across spatially disjoint
     * 32x32 player clusters on WorkerPool while optionally overlapping disjoint host-serial work
     * and reporting per-player worker success into {@code workerSucceeded} (when non-null). */
    public static void runParallelPlayerEntityTicks(List<ServerPlayer> players,
                                                    Consumer<ServerPlayer> serialTick,
                                                    Runnable hostOverlapWork,
                                                    boolean[] workerSucceeded) {
        int n = players.size();
        WorkerPool pool = SharedRuntime.shared().pool();
        if (n < 2 || pool == null || !pool.accepting() || pool.count() < 2) {
            if (hostOverlapWork != null) {
                hostOverlapWork.run();
            }
            for (int i = 0; i < n; i++) {
                ServerPlayer sp = players.get(i);
                if (!sp.isRemoved()) {
                    serialTick.accept(sp);
                }
            }
            return;
        }
        long[] worldIds = new long[n];
        int[] cellXs = new int[n];
        int[] cellZs = new int[n];
        for (int i = 0; i < n; i++) {
            ServerPlayer sp = players.get(i);
            worldIds[i] = worldIncarnationOf(sp.serverLevel());
            cellXs[i] = sp.getBlockX() >> REGION_SHIFT;
            cellZs[i] = sp.getBlockZ() >> REGION_SHIFT;
        }
        int[][] clusters = clusterDisjoint(worldIds, cellXs, cellZs);
        if (clusters.length < 2) {
            if (hostOverlapWork != null) {
                hostOverlapWork.run();
            }
            for (int i = 0; i < n; i++) {
                ServerPlayer sp = players.get(i);
                if (!sp.isRemoved()) {
                    serialTick.accept(sp);
                }
            }
            return;
        }
        OwnerWorkerSideEffects[] sideEffects = new OwnerWorkerSideEffects[n];
        Throwable[] failures = new Throwable[n];
        dispatchClustersOnWorkers(pool, clusters, (from, to) -> {
            for (int c = from; c < to; c++) {
                int[] members = clusters[c];
                for (int m = 0; m < members.length; m++) {
                    int idx = members[m];
                    sideEffects[idx] = runPlayerEntityTickOnWorker(players.get(idx), failures, idx);
                }
            }
        }, hostOverlapWork);
        for (int i = 0; i < n; i++) {
            if (sideEffects[i] != null) {
                sideEffects[i].flushOnServerThread();
            }
            if (failures[i] != null) {
                ServerPlayer sp = players.get(i);
                if (!sp.isRemoved()) {
                    serialTick.accept(sp);
                }
            } else if (workerSucceeded != null && i < workerSucceeded.length) {
                workerSucceeded[i] = true;
            }
        }
    }

    private static OwnerWorkerSideEffects runPlayerEntityTickOnWorker(ServerPlayer player,
                                                                      Throwable[] failures, int index) {
        if (player.isRemoved()) {
            return null;
        }
        if (!(Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt)) {
            try {
                player.setOldPosAndRot();
                player.tickCount++;
                player.tick();
            } catch (Throwable thrown) {
                failures[index] = thrown;
            }
            return null;
        }
        String worldId = player.serverLevel().dimension().location().toString();
        boolean priorWorkerFlag = enterWorkerFlag();
        boolean priorDemand = wt.chunkDemandActive;
        OwnerUnitPermit.enter(worldId);
        OwnerUnitPermit.bindLease("player-entity-tick:" + worldId);
        OwnerBodyMarker.enter();
        wt.chunkDemandActive = true;
        OwnerWorkerSideEffects priorEffects = OwnerWorkerSideEffects.bind(player, null);
        OwnerWorkerSideEffects finished = null;
        try {
            player.setOldPosAndRot();
            player.tickCount++;
            player.tick();
        } catch (Throwable thrown) {
            failures[index] = thrown;
        } finally {
            finished = OwnerWorkerSideEffects.unbind(priorEffects);
            wt.chunkDemandActive = priorDemand;
            wt.clearChunkCache();
            OwnerBodyMarker.exit();
            OwnerUnitPermit.exit();
            exitWorkerFlag(priorWorkerFlag);
        }
        return finished;
    }

    /** Groups items into spatially disjoint clusters by merging 8-adjacent occupied 32x32 cells
     * per world incarnation via Union-Find. Preserves deterministic ascending index order within
     * each cluster and across clusters. */
    public static int[][] clusterDisjoint(long[] worldIds, int[] cellXs, int[] cellZs) {
        int n = worldIds.length;
        if (n == 0) {
            return new int[0][];
        }
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }
        Long2IntOpenHashMap cellRep = new Long2IntOpenHashMap(n * 2);
        cellRep.defaultReturnValue(-1);

        for (int i = 0; i < n; i++) {
            long wHash = worldIds[i] * 0x9E3779B97F4A7C15L;
            int cx = cellXs[i];
            int cz = cellZs[i];
            long selfKey = packCellKey(wHash, cx, cz);
            int existing = cellRep.putIfAbsent(selfKey, i);
            if (existing >= 0 && worldIds[existing] == worldIds[i]) {
                union(parent, i, existing);
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    int neighbor = cellRep.get(packCellKey(wHash, cx + dx, cz + dz));
                    if (neighbor >= 0 && worldIds[neighbor] == worldIds[i]) {
                        union(parent, i, neighbor);
                    }
                }
            }
        }

        int[] counts = new int[n];
        int clusterCount = 0;
        for (int i = 0; i < n; i++) {
            int r = find(parent, i);
            if (counts[r]++ == 0) {
                clusterCount++;
            }
        }
        int[][] result = new int[clusterCount][];
        int[] rootToSlot = new int[n];
        java.util.Arrays.fill(rootToSlot, -1);
        int[] fill = new int[clusterCount];
        int nextSlot = 0;
        for (int i = 0; i < n; i++) {
            int r = find(parent, i);
            int slot = rootToSlot[r];
            if (slot < 0) {
                slot = nextSlot++;
                rootToSlot[r] = slot;
                result[slot] = new int[counts[r]];
            }
            result[slot][fill[slot]++] = i;
        }
        return result;
    }

    private static long packCellKey(long worldSalt, int cx, int cz) {
        long coord = (((long) cx) & 0xFFFFFFFFL) | ((((long) cz) & 0xFFFFFFFFL) << 32);
        return coord ^ worldSalt;
    }

    private static int find(int[] parent, int x) {
        while (parent[x] != x) {
            parent[x] = parent[parent[x]];
            x = parent[x];
        }
        return x;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a);
        int rb = find(parent, b);
        if (ra != rb) {
            if (ra < rb) {
                parent[rb] = ra;
            } else {
                parent[ra] = rb;
            }
        }
    }

    private static long worldIncarnationOf(ServerLevel level) {
        if ((Object) level instanceof MultiWorldTickRuntime.WorldTickBridge bridge) {
            return bridge.prts$worldIncarnation();
        }
        return System.identityHashCode(level);
    }

    @FunctionalInterface
    private interface RangeTask {
        void run(int from, int to);
    }

    private static boolean isSerialConnDisjointFromParallel(Connection conn,
                                                            long[] parallelWorlds,
                                                            int[] parallelCellX,
                                                            int[] parallelCellZ,
                                                            int parallelCount) {
        if (conn.isConnecting() || !conn.isConnected()) {
            return true;
        }
        if (!(conn.getPacketListener() instanceof ServerGamePacketListenerImpl sgpl) || sgpl.player == null) {
            return true;
        }
        ServerPlayer sp = sgpl.player;
        long wid = worldIncarnationOf(sp.serverLevel());
        int cx = sp.getBlockX() >> REGION_SHIFT;
        int cz = sp.getBlockZ() >> REGION_SHIFT;
        for (int i = 0; i < parallelCount; i++) {
            if (parallelWorlds[i] == wid
                && Math.abs(parallelCellX[i] - cx) <= 1
                && Math.abs(parallelCellZ[i] - cz) <= 1) {
                return false;
            }
        }
        return true;
    }

    private static void dispatchClustersOnWorkers(WorkerPool pool, int[][] clusters,
                                                  RangeTask task) {
        dispatchClustersOnWorkers(pool, clusters, task, null);
    }

    private static void dispatchClustersOnWorkers(WorkerPool pool, int[][] clusters,
                                                  RangeTask task, Runnable hostOverlapWork) {
        int count = clusters.length;
        if (count == 0) {
            if (hostOverlapWork != null) {
                hostOverlapWork.run();
            }
            return;
        }
        int step = count >= 64 ? 4 : 1;
        int slices = (count + step - 1) / step;
        boolean primary = io.izzel.arclight.common.mod.server.ArclightServer.isPrimaryThread();
        int cap = primary ? pool.count() : Math.max(12, Math.max(1, pool.count() - 3));
        int workers = Math.min(slices, Math.max(1, cap));
        java.util.concurrent.atomic.AtomicInteger cursor = new java.util.concurrent.atomic.AtomicInteger(0);
        java.util.concurrent.atomic.AtomicInteger remaining = new java.util.concurrent.atomic.AtomicInteger(slices);
        CompletableFuture<Void> waveDone = new CompletableFuture<>();
        int submitted = pool.submitGenericFanout(workers, ignored -> {
            int doneLocal = 0;
            try {
                int s;
                while ((s = cursor.getAndIncrement()) < slices) {
                    int from = s * step;
                    try {
                        task.run(from, Math.min(count, from + step));
                    } finally {
                        doneLocal++;
                    }
                }
            } finally {
                if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                    waveDone.complete(null);
                }
            }
        }, NO_CANCEL);
        if (submitted == 0) {
            task.run(0, count);
            if (hostOverlapWork != null) {
                hostOverlapWork.run();
            }
            return;
        }
        if (primary && hostOverlapWork != null) {
            hostOverlapWork.run();
        }
        if (!primary) {
            int doneLocal = 0;
            try {
                int s;
                while ((s = cursor.getAndIncrement()) < slices) {
                    int from = s * step;
                    try {
                        task.run(from, Math.min(count, from + step));
                    } finally {
                        doneLocal++;
                    }
                }
            } finally {
                if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                    waveDone.complete(null);
                }
            }
        }
        Thread waiter = Thread.currentThread();
        waveDone.whenComplete((ignored, err) -> LockSupport.unpark(waiter));
        OwnerReadDemand.enterWaveDeferral();
        try {
            int spins = 0;
            while (!waveDone.isDone()) {
                boolean serviced = OwnerReadDemand.service();
                if (primary) {
                    OwnerHostEventDispatch.service();
                    io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                        .drainWorkerSupportQueueIfHost();
                }
                if (!waveDone.isDone()) {
                    if (serviced || spins < 64) {
                        spins++;
                        Thread.onSpinWait();
                    } else {
                        LockSupport.parkNanos(25_000L);
                    }
                }
            }
            waveDone.join();
            OwnerReadDemand.service();
            if (primary) {
                OwnerHostEventDispatch.service();
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                    .drainWorkerSupportQueueIfHost();
            }
        } finally {
            OwnerReadDemand.exitWaveDeferral();
        }
    }

    private static OwnerWorkerSideEffects runPlayerMoveOnWorker(ServerGamePacketListenerImpl handler,
                                                                List<ServerboundMovePlayerPacket> pkts,
                                                                net.minecraft.world.InteractionHand swing,
                                                                Throwable[] failures, int index) {
        if (!(Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread)) {
            try {
                for (int i = 0, n = pkts.size(); i < n; i++) {
                    handler.handleMovePlayer(pkts.get(i));
                }
                if (swing != null && handler.player != null && !handler.player.isRemoved()) {
                    handler.player.resetLastActionTime();
                    handler.player.swing(swing);
                }
            } catch (Throwable thrown) {
                failures[index] = thrown;
            }
            return null;
        }
        ServerPlayer player = handler.player;
        String worldId = player.serverLevel().dimension().location().toString();
        boolean priorWorkerFlag = enterWorkerFlag();
        OwnerUnitPermit.enter(worldId);
        OwnerUnitPermit.bindLease("player-region:" + worldId);
        OwnerBodyMarker.enter();
        OwnerWorkerSideEffects priorEffects = OwnerWorkerSideEffects.bind(player, null);
        OwnerWorkerSideEffects finished = null;
        try {
            for (int i = 0, n = pkts.size(); i < n; i++) {
                handler.handleMovePlayer(pkts.get(i));
            }
            if (swing != null && !player.isRemoved() && player.isAlive()) {
                player.resetLastActionTime();
                player.swing(swing);
            }
        } catch (Throwable thrown) {
            failures[index] = thrown;
        } finally {
            finished = OwnerWorkerSideEffects.unbind(priorEffects);
            OwnerBodyMarker.exit();
            OwnerUnitPermit.exit();
            exitWorkerFlag(priorWorkerFlag);
            if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
                wt.clearChunkCache();
            }
        }
        return finished;
    }

    private static OwnerWorkerSideEffects runConnectionTickOnWorker(Connection connection,
                                                                    ServerPlayer player,
                                                                    Throwable[] failures, int index) {
        if (!(Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread)) {
            try {
                connection.tick();
            } catch (Throwable thrown) {
                failures[index] = thrown;
            }
            return null;
        }
        String worldId = player.serverLevel().dimension().location().toString();
        boolean priorWorkerFlag = enterWorkerFlag();
        OwnerUnitPermit.enter(worldId);
        OwnerUnitPermit.bindLease("player-region:" + worldId);
        OwnerBodyMarker.enter();
        OwnerWorkerSideEffects priorEffects = OwnerWorkerSideEffects.bind(player, null);
        OwnerWorkerSideEffects finished = null;
        try {
            connection.tick();
        } catch (Throwable thrown) {
            failures[index] = thrown;
        } finally {
            finished = OwnerWorkerSideEffects.unbind(priorEffects);
            OwnerBodyMarker.exit();
            OwnerUnitPermit.exit();
            exitWorkerFlag(priorWorkerFlag);
            if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
                wt.clearChunkCache();
            }
        }
        return finished;
    }

    private static boolean enterWorkerFlag() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            boolean prev = wt.playerRegionWorker;
            wt.playerRegionWorker = true;
            return prev;
        }
        boolean prev = Boolean.TRUE.equals(FALLBACK_WORKER.get());
        if (!prev) {
            NON_WORKER_ACTIVE.incrementAndGet();
        }
        FALLBACK_WORKER.set(Boolean.TRUE);
        return prev;
    }

    private static void exitWorkerFlag(boolean prev) {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            wt.playerRegionWorker = prev;
            return;
        }
        if (!prev) {
            FALLBACK_WORKER.remove();
            NON_WORKER_ACTIVE.decrementAndGet();
        } else {
            FALLBACK_WORKER.set(Boolean.TRUE);
        }
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable> void rethrow(Throwable t) throws E {
        throw (E) t;
    }

    public static long parallelMoveWaves() {
        return PARALLEL_MOVE_WAVES.get();
    }

    public static long parallelMovePackets() {
        return PARALLEL_MOVE_PACKETS.get();
    }

    public static long parallelTickWaves() {
        return PARALLEL_TICK_WAVES.get();
    }

    public static long parallelTickConnections() {
        return PARALLEL_TICK_CONNECTIONS.get();
    }

    public static long serialFallbackConnections() {
        return SERIAL_FALLBACK_CONNECTIONS.get();
    }
}
