/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel;

import io.izzel.arclight.common.prts.kernel.auth.HolderKind;
import io.izzel.arclight.common.prts.kernel.auth.WriteLevel;
import io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.EntityDueCapture;
import io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations;
import io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration;
import io.izzel.arclight.common.prts.kernel.shares.ShareClass;
import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.ints.IntComparator;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Hands the real due rows of one level into the same freeze that builds the tick plan: the row's
 * own entity-state object becomes the declared node, its chunk is only the spatial context the
 * declaration carries, and both the declaration and its candidate come from the one captured
 * window. Nothing is taken from a previous tick and nothing is declared after the window froze. */
public final class EntityDeclarationIntake {

    private static final int PARALLEL_MIN = 256;
    private static final java.util.concurrent.ConcurrentHashMap<String, int[]> CACHED_PERMS =
        new java.util.concurrent.ConcurrentHashMap<>(4);

    private record Armed(String levelId, List<Entity> selected) {
    }

    private static Armed armed;

    private EntityDeclarationIntake() {
    }

    /** Evicts cached permutation state when a dynamic world unloads. */
    public static void evictWorld(String worldId) {
        if (worldId != null) {
            CACHED_PERMS.remove(worldId);
        }
    }

    /** Arms the next freeze with this level's selected rows; called after the due window froze and
     * before any owner body of the tick ran. */
    public static synchronized void arm(ServerLevel level, EntityDueCapture.Window window,
                                        List<? extends Entity> selected) {
        if (level == null || window == null || selected == null) {
            armed = null;
            return;
        }
        armed = new Armed(level.dimension().location().toString(), List.copyOf(selected));
    }

    /** Builds the declarations and candidates of the armed window for the freeze that is running. */
    public static synchronized AiPlanFreezeHook.Capture capture(List<String> worlds,
                                                                long planSequence) {
        Armed current = armed;
        armed = null;
        if (current == null || current.selected().isEmpty()) {
            return AiPlanFreezeHook.Capture.empty();
        }
        List<Entity> selected = current.selected();
        int count = selected.size();
        String worldId = current.levelId();
        KernelModule module = KernelModule.instance();
        String siteId = module.ownerContext().primarySite().siteId();
        long worldEpoch = module.guard().worldEpochs().epochOf(worldId);
        String worldScope = "world:" + worldId;
        List<JobDeclaration.DomainRef> entityRef =
            List.of(new JobDeclaration.DomainRef(worldId, "entity", 0));
        EntityObjectGenerations generations = EntityObjectGenerations.shared();
        JobDeclaration[] declarations = new JobDeclaration[count];
        FrozenDeclarations.Candidate[] candidates = new FrozenDeclarations.Candidate[count];
        WorkerPool pool = SharedRuntime.shared().pool();
        if (count >= PARALLEL_MIN && pool != null && pool.accepting() && pool.count() > 1) {
            int[] cached = CACHED_PERMS.get(worldId);
            int[] previous = cached != null && cached.length == count ? cached : null;
            AtomicBoolean ordered = new AtomicBoolean(previous != null);
            int grain = Math.max(256, Math.ceilDiv(count, 48));
            pool.parallelFor(count, grain, (start, end) ->
                buildRange(selected, previous, worldId, siteId, worldEpoch, worldScope,
                    entityRef, generations, declarations, candidates, ordered, start, end));
            if (ordered.get() && orderedBoundaries(declarations, grain)) {
                return new AiPlanFreezeHook.Capture(Arrays.asList(declarations), Arrays.asList(candidates));
            }
            // Reorder the rows already captured, even when the previous permutation went stale.
            int[] fresh = sortIndicesParallel(declarations, previous, pool);
            JobDeclaration[] sortedDecls = new JobDeclaration[count];
            FrozenDeclarations.Candidate[] sortedCands = new FrozenDeclarations.Candidate[count];
            for (int i = 0; i < count; i++) {
                int idx = fresh[i];
                sortedDecls[i] = declarations[idx];
                sortedCands[i] = candidates[idx];
                if (previous != null) {
                    fresh[i] = previous[idx];
                }
            }
            CACHED_PERMS.put(worldId, fresh);
            return new AiPlanFreezeHook.Capture(Arrays.asList(sortedDecls), Arrays.asList(sortedCands));
        }
        buildRange(selected, null, worldId, siteId, worldEpoch, worldScope, entityRef,
            generations, declarations, candidates, null, 0, count);
        return new AiPlanFreezeHook.Capture(Arrays.asList(declarations), Arrays.asList(candidates));
    }

    static int[] sortIndicesParallel(JobDeclaration[] declarations, int[] previous, WorkerPool pool) {
        int count = declarations.length;
        int[] indices = new int[count];
        if (count < 2) {
            return indices;
        }
        // Equal keys must retain selection order, even when the capture used a prior permutation.
        IntComparator compare = (a, b) -> {
            int result = declarations[a].key().compareTo(declarations[b].key());
            return result != 0 || previous == null ? result : Integer.compare(previous[a], previous[b]);
        };
        int[] scratch = new int[count];
        int runs = Math.max(1, Math.min(pool.count(), count / 512));
        int width = Math.ceilDiv(count, runs);
        WorkerPool.RangeTask sort = (from, to) -> {
            // The stable primitive sort swaps its source and scratch arrays at each recursion level.
            for (int i = from; i < to; i++) {
                indices[i] = i;
                scratch[i] = i;
            }
            IntArrays.mergeSort(indices, from, to, compare, scratch);
        };
        if (runs == 1) {
            sort.run(0, count);
            return indices;
        }
        forEachRun(pool, count, width, sort);
        int[] source = indices;
        while (width < count) {
            int[] input = source;
            int[] output = input == indices ? scratch : indices;
            int half = width;
            width = half + Math.min(count - half, half);
            if (width == count) {
                merge(input, output, 0, half, count, compare);
            } else {
                forEachRun(pool, count, width, (from, to) ->
                    merge(input, output, from, from + Math.min(half, to - from), to, compare));
            }
            source = output;
        }
        return source;
    }

    private static void forEachRun(WorkerPool pool, int count, int width, WorkerPool.RangeTask body) {
        // Inline fallback can coalesce slices. Merge boundaries belong to the runs, not the scheduler.
        pool.parallelFor(Math.ceilDiv(count, width), 1, (first, limit) -> {
            for (int run = first; run < limit; run++) {
                int start = run * width;
                body.run(start, start + Math.min(width, count - start));
            }
        });
    }

    private static void merge(int[] input, int[] output, int from, int middle, int to, IntComparator compare) {
        if (middle == to || compare.compare(input[middle - 1], input[middle]) <= 0) {
            System.arraycopy(input, from, output, from, to - from);
            return;
        }
        int left = from;
        int right = middle;
        for (int i = from; i < to; i++) {
            if (right == to || (left < middle && compare.compare(input[left], input[right]) <= 0)) {
                output[i] = input[left++];
            } else {
                output[i] = input[right++];
            }
        }
    }

    private static boolean orderedBoundaries(JobDeclaration[] rows, int grain) {
        for (int i = grain; i < rows.length; i += grain) {
            if (rows[i - 1].key().compareTo(rows[i].key()) >= 0) {
                return false;
            }
        }
        return true;
    }

    private static void buildRange(List<Entity> selected, int[] previous, String worldId,
                                   String siteId, long worldEpoch, String worldScope,
                                   List<JobDeclaration.DomainRef> entityRef, EntityObjectGenerations generations,
                                   JobDeclaration[] declarations, FrozenDeclarations.Candidate[] candidates,
                                   AtomicBoolean ordered, int start, int end) {
        String prevKey = null;
        for (int i = start; i < end; i++) {
            int idx = previous == null ? i : previous[i];
            Entity entity = selected.get(idx);
            java.util.UUID uuid = entity.getUUID();
            EntityObjectGenerations.Entry entry = generations.entryForEntity(worldId,
                entity.getId(), uuid);
            String domain = entry != null ? entry.entityStateKey()
                : FrozenDeclarations.ENTITY_STATE_PREFIX + uuid.getMostSignificantBits() + ":"
                    + uuid.getLeastSignificantBits() + ":0";
            if (previous != null && prevKey != null && prevKey.compareTo(domain) >= 0) {
                ordered.set(false);
            }
            prevKey = domain;
            // Warm the hash before planner and accounting lookups on the host.
            domain.hashCode();
            int chunkX = ((int) Math.floor(entity.getX())) >> 4;
            int chunkZ = ((int) Math.floor(entity.getZ())) >> 4;
            long packedChunk = net.minecraft.world.level.ChunkPos.asLong(chunkX, chunkZ);
            declarations[i] = new JobDeclaration(domain, 0L, worldId, "entity", 0, List.of(), 0,
                worldScope, worldScope, entityRef, entityRef,
                ShareClass.ENTITY, JobDeclaration.SiteClass.PARALLEL, 0, 1,
                List.of(new JobDeclaration.OwnerDemand(worldId, WriteLevel.OBJECT, domain,
                    HolderKind.REGISTERED, siteId, 2)),
                entity.tickCount);
            candidates[i] = new FrozenDeclarations.Candidate(worldId, "entity", domain,
                new FrozenDeclarations.DeclaredChunk(packedChunk), domain, 0L, worldEpoch,
                FrozenDeclarations.TargetKind.ENTITY);
        }
    }
}
