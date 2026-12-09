/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.interaction;

import io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.OwnershipDomain;
import io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.WriteWaveRetention;
import io.izzel.arclight.common.prts.kernel.auth.OwnerToken;
import io.izzel.arclight.common.prts.kernel.auth.WriteLevel;
import io.izzel.arclight.common.prts.kernel.auth.WriteWaveBorrow;
import io.izzel.arclight.common.prts.kernel.commit.CommitTicket;
import io.izzel.arclight.common.prts.kernel.commit.EffectStore;
import io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations;
import java.util.ArrayDeque;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;

/** Carries the native gossip position through the original actor's retained write wave. */
public final class VillagerGossipProgram {
    private static final ThreadLocal<Frame> ACTIVE = new ThreadLocal<>();
    private static final int GATE_PRECHECK_LAYER = 4;
    private static final int TRADE = 6;

    private VillagerGossipProgram() {}

    /** The relocated vanilla clock store on its original receiver. */
    public interface Clock {
        /** Writes the time operand supplied by the original gossip invocation. */
        void prts$storeGossipTime(long time);
    }

    /** Makes a position for one active owner ticket. */
    public static Frame open(Villager actor, ServerLevel level, WriteWaveRetention retention,
                             CommitTicket ticket, EffectStore store) {
        return new Frame(actor, level, retention, ticket, store);
    }

    private static Frame currentFrame() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            return (Frame) wt.gossipFrame;
        }
        return ACTIVE.get();
    }

    private static void setCurrentFrame(Frame frame) {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            wt.gossipFrame = frame;
            return;
        }
        if (frame == null) {
            ACTIVE.remove();
        } else {
            ACTIVE.set(frame);
        }
    }

    /** Binds a position to its owner thread while original code is running. */
    public static void bind(Frame frame) {
        if (frame.owner != Thread.currentThread() || currentFrame() != null) {
            throw new IllegalStateException("gossip position cannot bind on this thread");
        }
        setCurrentFrame(frame);
    }

    /** Removes only the calling update's binding. */
    public static void unbind(Frame frame) {
        if (currentFrame() != frame) throw new IllegalStateException("gossip position is not bound");
        setCurrentFrame(null);
    }

    /** Whether a native gossip position is bound to the calling thread. */
    public static boolean active() {
        return currentFrame() != null;
    }

    /** Records entry through an extracted native caller. */
    public static void enter(int layer) {
        Frame frame = currentFrame();
        if (frame != null) {
            frame.callers.addLast(frame.layer);
            frame.layer = frame.layer == layer - 1 ? layer : -1;
        }
    }

    /** Records exit through the corresponding extracted native caller. */
    public static void leave(int layer) {
        Frame frame = currentFrame();
        if (frame != null) {
            if (frame.callers.isEmpty() || (frame.layer != -1 && frame.layer != layer)) {
                throw new IllegalStateException("gossip caller stack is out of order");
            }
            frame.layer = frame.callers.removeLast();
        }
    }

    /** Runs the singleton native trade gate and preserves normal stream dispatch outside the admitted chain. */
    public static <T> void gateEach(Stream<T> stream, Consumer<? super T> child) {
        Frame frame = currentFrame();
        if (frame == null || frame.layer != 4
            || !frame.actor.getBrain().hasMemoryValue(
                net.minecraft.world.entity.ai.memory.MemoryModuleType.INTERACTION_TARGET)) {
            stream.forEach(child);
            return;
        }
        var cursor = stream.iterator();
        while (cursor.hasNext()) {
            gateChild(cursor.next(), child);
            if (suspended()) {
                frame.suffixes.addLast(() -> resumeLayer(4, () -> cursor.forEachRemaining(value -> gateChild(value, child))));
                return;
            }
        }
    }

    private static <T> void gateChild(T value, Consumer<? super T> child) {
        if (value.getClass() != net.minecraft.world.entity.ai.behavior.TradeWithVillager.class) {
            child.accept(value);
            return;
        }
        Frame frame = currentFrame();
        if (frame != null) {
            // start writes both brains before tick; a target this wave does not retain must not be
            // traded under native grants, so refuse before the behavior touches either brain.
            var target = frame.actor.getBrain()
                .getMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.INTERACTION_TARGET)
                .orElse(null);
            if (target instanceof Villager villager && !retainedPair(frame, villager)) {
                throw new IllegalStateException(
                    "trade target is not a retained native pair");
            }
        }
        int depth = frame.callers.size();
        int parent = frame.layer;
        enter(5);
        try {
            child.accept(value);
        } catch (RuntimeException | Error failure) {
            // Exceptional native returns bypass the normal leave instructions of inner callers.
            while (frame.callers.size() > depth) frame.callers.removeLast();
            frame.layer = parent;
            throw failure;
        }
        leave(5);
    }

    static boolean gatePrecheckLayerValid(Frame frame) {
        return frame != null && frame.layer == GATE_PRECHECK_LAYER;
    }

    private static boolean retainedPair(Frame frame, Villager target) {
        try {
            validateRetainedPair(frame, frame.actor, frame.level, target, GATE_PRECHECK_LAYER);
            return true;
        } catch (IllegalStateException notRetained) {
            return false;
        }
    }

    /** Validates the cross-actor trade before its first write to either brain. */
    public static void beforeTrade(Villager actor, ServerLevel level, Villager target) {
        Frame frame = currentFrame();
        if (frame == null) return;
        validateRetainedPair(frame, actor, level, target, TRADE);
    }

    private static void validateRetainedPair(Frame frame, Villager actor, ServerLevel level,
                                             Villager target, int expectedLayer) {
        if (frame.actor != actor || frame.layer != expectedLayer || frame.level != level || actor == target
            || actor.getClass() != Villager.class || target.getClass() != Villager.class || target.level() != level
            || !(actor instanceof Clock) || !(target instanceof Clock)
            || WriteWaveBorrow.retention() != frame.retention || frame.token(actor) == null
            || frame.token(target) == null) {
            throw new IllegalStateException("trade lost its native caller position or actor grants");
        }
    }

    /** Reserves both store outcomes before the gossip transfer can run. */
    public static void prepare(Villager actor, ServerLevel level, Villager target, long time) {
        Frame frame = currentFrame();
        if (frame == null) return;
        beforeTrade(actor, level, target);
        if (frame.prepared != null || frame.pair != null || frame.applied != null) {
            throw new IllegalStateException("gossip has no unused position for the original pair");
        }
        OwnerToken first = frame.token(actor);
        OwnerToken second = frame.token(target);
        if (first == null || second == null) {
            throw new IllegalStateException("gossip lost a write credential before the transfer");
        }
        var pair = new Pair(frame, actor, first, target, second, time);
        if (!frame.store.reserveAdditionalCapacity(frame.ticket.effectSlot(), 0, pair.charge())) {
            throw new IllegalStateException("gossip effect capacity refused before transfer");
        }
        frame.prepared = pair;
    }

    /** Saves the original golem suffix and holds both stores for the ordered owner driver. */
    public static boolean capture(Villager actor, ServerLevel level, Villager target, long time, Runnable golem) {
        Frame frame = currentFrame();
        if (frame == null || frame.prepared == null) return false;
        Pair pair = frame.prepared;
        if (pair.actor != actor || pair.target != target || frame.level != level || pair.time != time
            || frame.layer != TRADE || frame.pair != null) {
            throw new IllegalStateException("gossip stores lost their original position");
        }
        frame.prepared = null;
        frame.pair = pair;
        frame.suffixes.addLast(golem);
        return true;
    }

    /** Reports whether the current native caller must yield to the owner driver. */
    public static boolean suspended() {
        Frame frame = currentFrame();
        return frame != null && frame.pair != null;
    }

    /** Queues an already reached original successor when the pair has suspended its caller. */
    public static boolean defer(Runnable suffix) {
        Frame frame = currentFrame();
        if (frame == null || frame.pair == null) return false;
        frame.suffixes.addLast(suffix);
        return true;
    }

    /** Saves the caller's layer for its suspended successor. */
    public static void deferSuffix(Runnable suffix, int layer) {
        if (!defer(() -> resumeLayer(layer, suffix))) {
            throw new IllegalStateException("gossip suffix has no suspended caller position");
        }
    }

    /** Continues the same Brain iterator under its original parent position. */
    public static void deferBrain(Runnable loop) {
        currentFrame().suffixes.addLast(() -> resumeLayer(2, loop));
    }

    private static void resumeLayer(int layer, Runnable suffix) {
        Frame frame = currentFrame();
        int previous = frame.layer;
        frame.layer = layer;
        try {
            suffix.run();
        } finally {
            frame.layer = previous;
        }
    }

    /** The exact ticket, retention, and nested successors for one owner update. */
    public static final class Frame {
        private final Thread owner = Thread.currentThread();
        private final Villager actor;
        private final ServerLevel level;
        private final WriteWaveRetention retention;
        private final CommitTicket ticket;
        private final EffectStore store;
        private final ArrayDeque<Runnable> suffixes = new ArrayDeque<>();
        private final ArrayDeque<Integer> callers = new ArrayDeque<>();
        private int layer;
        private Pair prepared;
        private Pair pair;
        private Pair applied;

        private Frame(Villager actor, ServerLevel level, WriteWaveRetention retention,
                      CommitTicket ticket, EffectStore store) {
            this.actor = actor;
            this.level = level;
            this.retention = retention;
            this.ticket = ticket;
            this.store = store;
        }

        private OwnerToken token(Villager villager) {
            var uuid = villager.getUUID();
            String world = ticket.worldId();
            long generation = EntityObjectGenerations.shared().generationOf(world,
                uuid.getMostSignificantBits(), uuid.getLeastSignificantBits());
            if (generation <= 0 || !villager.isAlive() || villager.isRemoved()
                || level.getEntity(villager.getId()) != villager
                || !level.dimension().location().toString().equals(world)) return null;
            var domain = new OwnershipDomain(world, WriteLevel.OBJECT, FrozenDeclarations.ENTITY_STATE_PREFIX
                + uuid.getMostSignificantBits() + ":" + uuid.getLeastSignificantBits() + ":" + generation);
            OwnerToken token = retention.tokenFor(domain);
            return token != null && token.planSequence() == ticket.planSequence()
                && token.worldEpoch() == ticket.identity().worldEpoch()
                && (villager != actor || domain.domainId().equals(ticket.nodeKey())) ? token : null;
        }

        /** The pair ready for dual worker admission, or null during normal inline execution. */
        public Pair pending() { return pair; }

        /** Whether native callers have no pending pair. */
        public boolean completed() { return pair == null; }

        /** Runs saved successors after the owner has observed both physical worker exits. */
        public void resume() {
            if (currentFrame() != this || pair == null || layer != 0 || !pair.bothApplied()
                || WriteWaveBorrow.retention() != retention || !store.holdsCapacitySlot(ticket.effectSlot())
                || !pair.first.equals(token(pair.actor)) || !pair.second.equals(token(pair.target))) {
                throw new IllegalStateException("gossip successors require both original stores");
            }
            applied = pair;
            pair = null;
            while (!suffixes.isEmpty()) suffixes.removeFirst().run();
        }

        /** Appends confirmed stores to the original terminal row without changing the ticket's cardinality. */
        public String appendEffect(String row) {
            Pair observed = pair != null ? pair : applied;
            return observed == null ? row : row + observed.effectSuffix();
        }
    }

    /** Two disjoint writes from the one native gossip invocation. */
    public static final class Pair {
        private final Frame frame;
        private final Villager actor;
        private final Villager target;
        private final OwnerToken first;
        private final OwnerToken second;
        private final long time;
        private final String firstRow;
        private final String secondRow;
        private final AtomicInteger entered = new AtomicInteger();
        private final AtomicInteger applied = new AtomicInteger();
        private final AtomicInteger exited = new AtomicInteger();

        private Pair(Frame frame, Villager actor, OwnerToken first, Villager target, OwnerToken second, long time) {
            this.frame = frame;
            this.actor = actor;
            this.first = first;
            this.target = target;
            this.second = second;
            this.time = time;
            firstRow = actor.getUUID() + ":" + time + ":receiver";
            secondRow = target.getUUID() + ":" + time + ":target";
        }

        /** The original caller's retained write credential. */
        public OwnerToken firstToken() { return first; }

        /** The original target's retained write credential. */
        public OwnerToken secondToken() { return second; }

        /** The caller's exact vanilla field store. */
        public Runnable first() { return () -> write(actor, first, 1); }

        /** The target's exact vanilla field store. */
        public Runnable second() { return () -> write(target, second, 2); }

        private int charge() {
            return effectSuffix(3).getBytes(StandardCharsets.UTF_8).length;
        }

        /** Records physical exit for an admitted store, including a removed job. */
        public void physicalExit(OwnerToken token) {
            int bit = token == first ? 1 : token == second ? 2 : 0;
            if (bit == 0 || (exited.getAndUpdate(value -> value | bit) & bit) != 0) {
                frame.retention.markFault();
                throw new IllegalStateException("gossip store physical exit did not match its credential");
            }
        }

        private boolean bothApplied() { return exited.get() == 3 && applied.get() == 3; }

        private void write(Villager receiver, OwnerToken token, int bit) {
            if ((entered.getAndUpdate(value -> value | bit) & bit) != 0
                || !frame.store.holdsCapacitySlot(frame.ticket.effectSlot())
                || !token.equals(frame.retention.tokenFor(token.domain()))) {
                throw new IllegalStateException("gossip store lost its exact write credential");
            }
            ((Clock) receiver).prts$storeGossipTime(time);
            applied.getAndUpdate(value -> value | bit);
        }

        private String effectSuffix() {
            return effectSuffix(applied.get());
        }

        private String effectSuffix(int mask) {
            return switch (mask) {
                case 1 -> ";gossip=" + firstRow;
                case 2 -> ";gossip=" + secondRow;
                case 3 -> ";gossip=" + firstRow + ',' + secondRow;
                default -> "";
            };
        }
    }
}
