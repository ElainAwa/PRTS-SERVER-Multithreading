/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec;

import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** The staged neighbour answer of one owner row: the host freezes the set before the wave, a worker
 * read node sorts it, and the seat pump binds it so the vanilla sensor skips its own scan. */
public final class NativeNeighborStage {

    private static final Map<String, List<LivingEntity>> READY = new ConcurrentHashMap<>();
    private static final ThreadLocal<List<LivingEntity>> CURRENT = new ThreadLocal<>();
    private static final AtomicLong STAGED = new AtomicLong();
    private static final AtomicLong CONSUMED = new AtomicLong();

    /**
     * One neighbour sampled on the owner thread before the read wave: the entity reference, its
     * distance squared to the actor at freeze time and whether it is a player. The worker sorts and
     * prefilters these immutable values and never calls a live entity accessor, so a host tick of
     * that neighbour during the wave cannot tear the ordering. The real line-of-sight test still runs
     * on the owner at consume time against the (by then) frozen entity.
     */
    public record Sample(LivingEntity entity, double distanceSq, boolean player) {
    }

    private NativeNeighborStage() {
    }

    public static List<LivingEntity> order(List<LivingEntity> neighbours, LivingEntity self) {
        if (neighbours == null || neighbours.isEmpty()) return List.of();
        List<Sample> samples = new ArrayList<>(neighbours.size());
        for (LivingEntity e : neighbours) {
            samples.add(new Sample(e, self.distanceToSqr(e), false));
        }
        samples.sort(Comparator.comparingDouble(Sample::distanceSq));
        List<LivingEntity> out = new ArrayList<>(samples.size());
        for (Sample s : samples) {
            out.add(s.entity());
        }
        return List.copyOf(out);
    }

    /** The async form: a stable sort of frozen samples by their precomputed distance; ties keep the
     * owner capture order, matching the live comparator on the frozen snapshot. */
    public static List<Sample> orderFrozen(List<Sample> samples) {
        if (samples == null || samples.isEmpty()) return List.of();
        List<Sample> ordered = new ArrayList<>(samples);
        ordered.sort(Comparator.comparingDouble(Sample::distanceSq));
        return List.copyOf(ordered);
    }

    /** The entity references of an ordered frozen list, for the sensor reuse path. */
    public static List<LivingEntity> entities(List<Sample> ordered) {
        if (ordered == null || ordered.isEmpty()) return List.of();
        List<LivingEntity> out = new ArrayList<>(ordered.size());
        for (Sample sample : ordered) {
            out.add(sample.entity());
        }
        return List.copyOf(out);
    }

    /** The players within one squared distance of an ordered frozen list; the workflow's four-block
     * target predicate, evaluated against frozen distances instead of the live actor. */
    public static List<LivingEntity> playersWithin(List<Sample> ordered, double maxDistanceSq) {
        if (ordered == null || ordered.isEmpty()) return List.of();
        List<LivingEntity> out = new ArrayList<>();
        for (Sample sample : ordered) {
            if (sample.player() && sample.distanceSq() <= maxDistanceSq) {
                out.add(sample.entity());
            }
        }
        return List.copyOf(out);
    }

    public static void stage(String rowKey, List<LivingEntity> sorted) {
        READY.put(rowKey, sorted == null ? List.of() : List.copyOf(sorted));
        STAGED.incrementAndGet();
    }

    /** Drops the staged answer of one row key; a bound answer is already taken. */
    public static void discard(String rowKey) {
        READY.remove(rowKey);
    }

    /** Drops every staged answer of one wave, matched by the wave token in the key. */
    public static void clearWave(long waveId) {
        String suffix = "|wave=" + waveId;
        READY.keySet().removeIf(key -> key.endsWith(suffix));
    }

    public static boolean has(String rowKey) {
        return READY.containsKey(rowKey);
    }

    public static void bind(String rowKey) {
        List<LivingEntity> staged = READY.remove(rowKey);
        if (staged != null) {
            CURRENT.set(staged);
        } else {
            CURRENT.remove();
        }
    }

    /** The staged list the reuse mixin consumed, or null when no stage was bound. */
    public static List<LivingEntity> take() {
        List<LivingEntity> staged = CURRENT.get();
        CURRENT.remove();
        if (staged != null) CONSUMED.incrementAndGet();
        return staged;
    }

    public static boolean bound() {
        return CURRENT.get() != null;
    }

    public static long staged() {
        return STAGED.get();
    }

    public static long consumed() {
        return CONSUMED.get();
    }

    public static void resetCounts() {
        STAGED.set(0);
        CONSUMED.set(0);
    }
}