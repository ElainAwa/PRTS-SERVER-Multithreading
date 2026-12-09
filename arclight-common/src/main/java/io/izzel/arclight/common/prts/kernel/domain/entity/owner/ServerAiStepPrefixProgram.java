/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.npc.Villager;

import java.util.Set;

/** Runs the {@code Mob.serverAiStep} prefix through the one program entry the transformed host
 * calls: with a bound owner context the prefix is declared as one segment, without one the host
 * stage runs exactly as before. The type and its host entry are public because the transformed
 * {@code net.minecraft.world.entity.Mob} lives in another module and package. */
public final class ServerAiStepPrefixProgram {

    private static final EntityUpdateSegmentPolicy.Segment SEGMENT =
        EntityUpdateSegmentPolicy.Segment.SERVER_AI_STEP_PREFIX;
    private static final Set<EntityUpdateSegmentPolicy.Segment> DECLARED = Set.of(SEGMENT);

    private static final ThreadLocal<LevelFrame> LEVEL = new ThreadLocal<>();

    static final class LevelFrame {
        final net.minecraft.server.level.ServerLevel level;
        final java.util.function.Consumer<Throwable> completed;
        final Runnable wakeOwner;
        NativeEntityPump.NativeReadToken cancel;
        final java.util.concurrent.atomic.AtomicReference<java.util.function.BooleanSupplier> writerStep =
            new java.util.concurrent.atomic.AtomicReference<>();
        boolean tailEntered;
        boolean pending;
        boolean returned;
        boolean writerFaulted;
        Runnable endPhase;
        Runnable suffix;
        Throwable failure;
        java.util.function.Consumer<Throwable> settled;

        void startWriterBatch(NativeEntityPump.NativeReadToken token, java.util.function.BooleanSupplier step) {
            readyWriterStep(step);
            cancel = token;
            pending = true;
        }

        void readyWriterStep(java.util.function.BooleanSupplier step) {
            if (!writerStep.compareAndSet(null, step)) {
                throw new IllegalStateException("a writer step is already ready");
            }
        }

        void fail(Throwable thrown) {
            if (failure == null) failure = thrown;
            else if (failure != thrown) failure.addSuppressed(thrown);
        }

        LevelFrame(net.minecraft.server.level.ServerLevel level, java.util.function.Consumer<Throwable> completed, Runnable wakeOwner) {
            this.level = level;
            this.completed = completed;
            this.wakeOwner = wakeOwner;
        }
    }

    /** Calls the original level tick without enabling suspension. */
    public static void tickProtectedLevel(net.minecraft.server.level.ServerLevel level,
                                          java.util.function.BooleanSupplier hasTimeLeft) {
        level.tick(hasTimeLeft);
    }

    /** Runs one level until it completes inline or saves its suffix for the owner service. */
    public static boolean tickLevelWithContinuation(net.minecraft.server.level.ServerLevel level,
            java.util.function.BooleanSupplier hasTimeLeft, java.util.function.Consumer<Throwable> completed) {
        return tickLevelWithContinuation(level, hasTimeLeft, completed, () -> {});
    }

    /** Supplies an owner wakeup called only after the worker releases its physical slot. */
    public static boolean tickLevelWithContinuation(net.minecraft.server.level.ServerLevel level,
            java.util.function.BooleanSupplier hasTimeLeft, java.util.function.Consumer<Throwable> completed,
            Runnable physicalReleaseWaker) {
        if (LEVEL.get() != null || !level.getServer().isSameThread()) {
            throw new IllegalStateException("a level continuation needs the unoccupied server owner");
        }
        if (!(level instanceof NativeServerTickFrame.LevelStages)) {
            level.tick(hasTimeLeft);
            return false;
        }
        LevelFrame frame = new LevelFrame(level, java.util.Objects.requireNonNull(completed),
            java.util.Objects.requireNonNull(physicalReleaseWaker));
        LEVEL.set(frame);
        try {
            level.tick(hasTimeLeft);
            if (frame.tailEntered && frame.suffix == null) {
                ServerThreadOwnerPhase.finishDeferred(level);
                frame.endPhase.run();
            }
        } catch (RuntimeException | Error failure) {
            if (!frame.pending) throw failure;
            frame.fail(failure);
            frame.cancel.cancel();
        } finally {
            if (!frame.pending) LEVEL.remove();
        }
        frame.returned = true;
        return frame.pending;
    }

    /** Closes the entity phase inline or saves its close for after writer settlement. */
    public static void finishLevelEntities(net.minecraft.server.level.ServerLevel level, Runnable endPhase) {
        LevelFrame frame = LEVEL.get();
        if (frame == null || frame.level != level) {
            ServerThreadOwnerPhase.finishDeferred(level);
            endPhase.run();
            return;
        }
        if (frame.tailEntered) throw new IllegalStateException("the entity tail entered twice");
        frame.tailEntered = true;
        frame.endPhase = endPhase;
    }

    /** Runs the original level suffix or attaches it to the suspended entity tail. */
    public static void afterLevelEntities(net.minecraft.server.level.ServerLevel level, Runnable originalSuffix) {
        LevelFrame frame = LEVEL.get();
        if (frame == null || frame.level != level || !frame.tailEntered) {
            originalSuffix.run();
            return;
        }
        if (frame.suffix != null) throw new IllegalStateException("the level suffix was saved twice");
        frame.suffix = java.util.Objects.requireNonNull(originalSuffix);
        ServerThreadOwnerPhase.finishDeferred(level);
        if (!frame.pending) {
            frame.endPhase.run();
            originalSuffix.run();
        }
    }

    static LevelFrame writerFrame(net.minecraft.server.level.ServerLevel level) {
        LevelFrame frame = LEVEL.get();
        return frame != null && frame.level == level && frame.suffix != null && !frame.pending ? frame : null;
    }

    static LevelFrame pendingWriterFrame(net.minecraft.server.level.ServerLevel level) {
        LevelFrame frame = LEVEL.get();
        if (frame == null || frame.level != level || !frame.pending) {
            throw new IllegalStateException("the native writer lost its level frame");
        }
        return frame;
    }

    /** Registers the native batch settlement before allowing the level suffix to run. */
    public static void onLevelWriterSettled(net.minecraft.server.level.ServerLevel level,
            java.util.function.Consumer<Throwable> settled) {
        LevelFrame frame = LEVEL.get();
        if (frame == null || frame.level != level || !frame.pending || frame.settled != null) {
            throw new IllegalStateException("no pending level writer accepts batch settlement");
        }
        frame.settled = java.util.Objects.requireNonNull(settled);
    }

    /** Cancels the pending write without releasing its physical obligation. */
    public static boolean cancelLevelWriter() {
        LevelFrame frame = LEVEL.get();
        return frame != null && frame.pending && frame.level.getServer().isSameThread() && frame.cancel.cancel();
    }

    /** Advances at most one ready writer step on the owning server thread. */
    public static boolean serviceLevelWriter() {
        LevelFrame frame = LEVEL.get();
        if (frame == null || !frame.pending || !frame.returned || !frame.level.getServer().isSameThread()) return false;
        var step = frame.writerStep.getAndSet(null);
        if (step == null) return false;
        try {
            if (!step.getAsBoolean()) return true;
        } catch (RuntimeException | Error failure) {
            frame.fail(failure);
        }
        try {
            if (frame.settled != null) {
                Throwable outcome = frame.failure;
                if (outcome == null && frame.writerFaulted) {
                    outcome = new IllegalStateException("the native writer batch had a refused or failed seat");
                }
                frame.settled.accept(outcome);
            }
        } catch (RuntimeException | Error failure) {
            frame.fail(failure);
        }
        try {
            frame.endPhase.run();
            if (frame.failure == null) frame.suffix.run();
        } catch (RuntimeException | Error failure) {
            frame.fail(failure);
        } finally {
            LEVEL.remove();
        }
        frame.completed.accept(frame.failure);
        return true;
    }

    private static final ThreadLocal<Mob> CUT = new ThreadLocal<>();
    private static final ThreadLocal<Mob> RESUMING = new ThreadLocal<>();

    /** Callable stages of the original actor-local writer. */
    public interface WriterStages {
        /** Runs the original counter increment. */
        void prts$incrementInactivity();
        /** Resumes the original AI method. */
        void prts$resumeServerAi();
    }

    static boolean capture(Mob actor, Runnable invocation) {
        CUT.set(actor);
        try {
            invocation.run();
            return CUT.get() == null;
        } finally {
            CUT.remove();
        }
    }

    /** Suspends only the actor named by the current owner program. */
    public static boolean suspend(Mob actor) {
        if (CUT.get() != actor) return false;
        CUT.remove();
        return true;
    }

    static void resume(Mob actor) {
        RESUMING.set(actor);
        try {
            ((WriterStages) actor).prts$resumeServerAi();
        } finally {
            RESUMING.remove();
        }
    }

    /** Runs the increment inline unless the resumed owner has received its physical completion. */
    public static void increment(Mob actor) {
        if (RESUMING.get() == actor) RESUMING.remove();
        else ((WriterStages) actor).prts$incrementInactivity();
    }

    private ServerAiStepPrefixProgram() {
    }

    /** The single entry the transformed host calls; a missing or mismatched context delegates. */
    public static ProfilerFiller run(Mob mob) {
        EntityUpdateProgramContext context = EntityUpdateProgramContext.current();
        boolean matches = context != null && context.matches(mob);
        return run(context, matches, (NavigationSectionStages) mob);
    }

    static ProfilerFiller run(EntityUpdateProgramContext context, boolean identityMatches,
                              NavigationSectionStages stages) {
        if (context == null || !identityMatches || !EntityUpdateSegmentPolicy.admitsWorker(SEGMENT)) {
            return stages.prts$serverAiStepPrefix();
        }
        if (!context.enterSegment(SEGMENT)) {
            throw new IllegalStateException("prefix segment entered twice for one owner row");
        }
        try {
            ProfilerFiller profiler = stages.prts$serverAiStepPrefix();
            context.noteSegmentExecuted(SEGMENT);
            return profiler;
        } finally {
            context.leaveSegment(SEGMENT);
        }
    }

    /** Whether one row can declare this prefix: a villager with empty selectors, or an explicitly
     * admitted cow whose selector block is covered by the same prefix stage. */
    static boolean segmentAdmitted() {
        return EntityUpdateSegmentPolicy.admitsWorker(SEGMENT);
    }

    static boolean admits(Mob mob) {
        if (mob == null || mob.isNoAi()) {
            return false;
        }
        if (mob instanceof Villager
            && !selectorsClear(mob.goalSelector, mob.targetSelector)) {
            return false;
        }
        if (!OwnerTypeAdmission.admits(mob)) {
            return false;
        }
        return EntityUpdateSegmentPolicy.admitsWorker(SEGMENT);
    }

    /** Generalised admission check covering both Mob and non-Mob admitted entities. */
    static boolean admitsEntity(net.minecraft.world.entity.Entity entity) {
        if (entity instanceof Mob mob) {
            return admits(mob);
        }
        return entity != null && OwnerTypeAdmission.admits(entity)
            && EntityUpdateSegmentPolicy.admitsWorker(SEGMENT);
    }

    /** The villager selector condition the declaration pass and the body pass both re-read: a goal
     * queued in either selector, even one that would never start, keeps the row on the host. */
    static boolean selectorsClear(GoalSelector goals, GoalSelector targets) {
        return goals.getAvailableGoals().isEmpty() && targets.getAvailableGoals().isEmpty();
    }
}
