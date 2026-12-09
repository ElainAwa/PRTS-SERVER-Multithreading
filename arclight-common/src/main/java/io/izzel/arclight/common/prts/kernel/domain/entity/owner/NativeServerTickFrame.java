/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeEntityPhase;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Carries an unfinished tick across iterations of its server's owner loop. */
public final class NativeServerTickFrame {
    /** The suffix extracted from the original level method. */
    public interface LevelStages {
        void prts$levelAfterEntities(ProfilerFiller profiler, BooleanSupplier time, boolean afterEntities);
    }

    /** The dedicated server's original console suffix. */
    public interface DedicatedStages {
        void prts$dedicatedAfterChildren();
    }

    /** The original post-children and post-tick instructions. */
    public interface ServerStages {
        void prts$serverAfterChildren(BooleanSupplier time, long start);
        void prts$afterRunTick(long interval, boolean sprint);
    }

    private static final ThreadLocal<NativeServerTickFrame> ACTIVE = new ThreadLocal<>();
    private final MinecraftServer server;
    private final Thread owner = Thread.currentThread();
    private final Runnable wakeOwner = () -> LockSupport.unpark(owner);
    private boolean pending;
    private long deadline;
    private boolean cancelRequested;
    private boolean overdue;
    private boolean dedicatedSaved;
    private BooleanSupplier timeLeft;
    private long tickStart;
    private boolean runSaved;
    private long interval;
    private boolean sprint;

    private NativeServerTickFrame(MinecraftServer server) {
        this.server = server;
    }

    /** Enters the real tick under the original run-loop exception handlers. */
    public static void tickRoot(MinecraftServer server, BooleanSupplier timeLeft) {
        if (NativeEntityPhase.mode() != NativeEntityPhase.Mode.PARALLEL
            || server.getClass() != DedicatedServer.class || !(server instanceof DedicatedStages)
            || !(server instanceof ServerStages) || ACTIVE.get() != null) {
            server.tickServer(timeLeft);
            return;
        }
        var frame = new NativeServerTickFrame(server);
        frame.deadline = System.nanoTime() + 50_000_000L;
        ACTIVE.set(frame);
        try {
            server.tickServer(timeLeft);
        } finally {
            if (!frame.pending) ACTIVE.remove();
        }
    }

    /** Yields the world loop only when the native owner accepted a live continuation. */
    public static boolean tickWorld(ServerLevel level, BooleanSupplier time, Consumer<Throwable> resume) {
        var frame = ACTIVE.get();
        if (frame == null || frame.server != level.getServer() || !(level instanceof LevelStages)
            || System.nanoTime() - frame.deadline >= 0L) {
            level.tick(time);
            return false;
        }
        frame.pending = ServerAiStepPrefixProgram.tickLevelWithContinuation(level, time, failure -> {
            frame.pending = false;
            resume.accept(failure);
        }, frame.wakeOwner);
        return frame.pending;
    }

    /** Re-enters the original level suffix after entity admission and publication. */
    public static void afterEntities(ServerLevel level, ProfilerFiller profiler, BooleanSupplier time, boolean afterEntities) {
        LevelStages stages = (LevelStages) level;
        if (afterEntities && ACTIVE.get() != null) {
            ServerAiStepPrefixProgram.afterLevelEntities(level, () -> stages.prts$levelAfterEntities(profiler, time, true));
        } else {
            stages.prts$levelAfterEntities(profiler, time, afterEntities);
        }
    }

    /** Saves the dedicated caller on unwind, or executes its original suffix inline. */
    public static void dedicatedAfterChildren(DedicatedServer server, BooleanSupplier time) {
        var frame = ACTIVE.get();
        if (frame != null && frame.pending && frame.server == server) frame.dedicatedSaved = true;
        else ((DedicatedStages) server).prts$dedicatedAfterChildren();
    }

    /** Saves the server tick's original time supplier and start time. */
    public static void serverAfterChildren(MinecraftServer server, BooleanSupplier time, long start) {
        var frame = ACTIVE.get();
        if (frame != null && frame.pending && frame.server == server) {
            frame.timeLeft = time;
            frame.tickStart = start;
        } else ((ServerStages) server).prts$serverAfterChildren(time, start);
    }

    /** Saves the run-loop tail without updating metrics or advancing the logical tick. */
    public static void afterRunTick(MinecraftServer server, long interval, boolean sprint) {
        var frame = ACTIVE.get();
        if (frame != null && frame.pending && frame.server == server) {
            frame.runSaved = true;
            frame.interval = interval;
            frame.sprint = sprint;
        } else ((ServerStages) server).prts$afterRunTick(interval, sprint);
    }

    /** Services one ready obligation at the original run-loop header inside its crash boundary. */
    public static boolean serviceRoot(MinecraftServer server) {
        var frame = ACTIVE.get();
        if (frame == null || !frame.pending || frame.server != server) return false;
        if (!frame.runSaved || frame.timeLeft == null || !frame.dedicatedSaved) {
            throw new IllegalStateException("an unfinished server tick lost a caller");
        }
        if (!frame.overdue && System.nanoTime() - frame.deadline >= 0L) {
            frame.overdue = true;
            SharedRuntime.shared().readings().noteTimeout();
        }
        if (!frame.cancelRequested && !server.isRunning()) {
            frame.cancelRequested = ServerAiStepPrefixProgram.cancelLevelWriter();
        }
        try {
            if (ServerAiStepPrefixProgram.serviceLevelWriter()) {
                if (!frame.pending) {
                    ACTIVE.remove();
                    ((DedicatedStages) server).prts$dedicatedAfterChildren();
                    var stages = (ServerStages) server;
                    stages.prts$serverAfterChildren(frame.timeLeft, frame.tickStart);
                    stages.prts$afterRunTick(frame.interval, frame.sprint);
                }
            } else {
                var pool = SharedRuntime.shared().pool();
                if (pool == null || !pool.serviceFrozenBatch()) server.waitForTasks();
            }
        } catch (RuntimeException | Error failure) {
            if (!frame.pending) ACTIVE.remove();
            throw failure;
        }
        return true;
    }
}
