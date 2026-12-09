/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel;

import io.izzel.arclight.common.prts.kernel.auth.HolderKind;
import io.izzel.arclight.common.prts.kernel.auth.WriteLevel;
import io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.EntityDueCapture;
import io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration;
import io.izzel.arclight.common.prts.kernel.shares.ShareClass;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Hands the real due rows of one level into the same freeze that builds the tick plan: the row's
 * own entity-state object becomes the declared node, its chunk is only the spatial context the
 * declaration carries, and both the declaration and its candidate come from the one captured
 * window. Nothing is taken from a previous tick and nothing is declared after the window froze. */
public final class EntityDeclarationIntake {

    private static final int PARALLEL_MIN = 256;
    private static final java.util.concurrent.ConcurrentHashMap<String, int[]> CACHED_PERMS =
        new java.util.concurrent.ConcurrentHashMap<>(4);
    private static final GenericCancel NO_CANCEL = new GenericCancel() {
        @Override public boolean cancelled() { return false; }
        @Override public boolean cancel() { return false; }
        @Override public void markEffectPossible() { }
        @Override public boolean effectPossible() { return false; }
    };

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
            int dynChunk = Math.max(256, (count + 47) / 48);
            int[] perm = CACHED_PERMS.get(worldId);
            if (perm != null && perm.length == count) {
                JobDeclaration[] sortedDecls = new JobDeclaration[count];
                FrozenDeclarations.Candidate[] sortedCands = new FrozenDeclarations.Candidate[count];
                java.util.concurrent.atomic.AtomicBoolean ordered =
                    new java.util.concurrent.atomic.AtomicBoolean(true);
                pool.parallelFor(count, 256, (start, end) ->
                    buildPermutedRange(selected, perm, worldId, siteId, worldEpoch, worldScope,
                        entityRef, generations, sortedDecls, sortedCands, ordered, start, end));
                if (ordered.get()) {
                    boolean boundariesOk = true;
                    for (int b = dynChunk; b < count; b += dynChunk) {
                        if (sortedDecls[b - 1].key().compareTo(sortedDecls[b].key()) >= 0) {
                            boundariesOk = false;
                            break;
                        }
                    }
                    if (boundariesOk) {
                        return new AiPlanFreezeHook.Capture(Arrays.asList(sortedDecls),
                            Arrays.asList(sortedCands));
                    }
                }
            }
            pool.parallelFor(count, 256, (start, end) ->
                buildRange(selected, worldId, siteId, worldEpoch, worldScope, entityRef,
                    generations, declarations, candidates, start, end));
            int[] freshPerm = sortIndicesParallel(declarations, count, pool);
            CACHED_PERMS.put(worldId, freshPerm);
            JobDeclaration[] sortedDecls = new JobDeclaration[count];
            FrozenDeclarations.Candidate[] sortedCands = new FrozenDeclarations.Candidate[count];
            for (int i = 0; i < count; i++) {
                int idx = freshPerm[i];
                sortedDecls[i] = declarations[idx];
                sortedCands[i] = candidates[idx];
            }
            return new AiPlanFreezeHook.Capture(Arrays.asList(sortedDecls), Arrays.asList(sortedCands));
        } else {
            buildRange(selected, worldId, siteId, worldEpoch, worldScope, entityRef,
                generations, declarations, candidates, 0, count);
        }
        return new AiPlanFreezeHook.Capture(Arrays.asList(declarations), Arrays.asList(candidates));
    }

    private static int[] sortIndicesParallel(JobDeclaration[] declarations, int count,
                                             WorkerPool pool) {
        int slices = Math.min(pool.count(), Math.max(2, count / 512));
        int chunk = (count + slices - 1) / slices;
        Integer[][] runs = new Integer[(count + chunk - 1) / chunk][];
        List<WorkerPool.GenericHandle> sortHandles = new ArrayList<>(runs.length);
        for (int r = 0, from = 0; from < count; r++, from += chunk) {
            int runIndex = r;
            int start = from;
            int end = Math.min(count, from + chunk);
            WorkerPool.GenericHandle h = pool.submitGeneric(ignored -> {
                Integer[] slice = new Integer[end - start];
                for (int i = 0; i < slice.length; i++) {
                    slice[i] = start + i;
                }
                Arrays.sort(slice, (a, b) -> declarations[a].key().compareTo(declarations[b].key()));
                runs[runIndex] = slice;
            }, NO_CANCEL);
            if (h != null) {
                sortHandles.add(h);
            } else {
                Integer[] slice = new Integer[end - start];
                for (int i = 0; i < slice.length; i++) {
                    slice[i] = start + i;
                }
                Arrays.sort(slice, (a, b) -> declarations[a].key().compareTo(declarations[b].key()));
                runs[runIndex] = slice;
            }
        }
        for (WorkerPool.GenericHandle h : sortHandles) {
            try {
                h.await(5L, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception failure) {
                throw new IllegalStateException("entity declaration sort slice failed", failure);
            }
        }
        List<Integer[]> current = Arrays.asList(runs);
        while (current.size() > 1) {
            int pairs = (current.size() + 1) / 2;
            Integer[][] merged = new Integer[pairs][];
            List<WorkerPool.GenericHandle> mergeHandles = new ArrayList<>(pairs);
            for (int p = 0; p < pairs; p++) {
                int idx = p;
                Integer[] left = current.get(p * 2);
                if (p * 2 + 1 >= current.size()) {
                    merged[idx] = left;
                    continue;
                }
                Integer[] right = current.get(p * 2 + 1);
                WorkerPool.GenericHandle h = pool.submitGeneric(
                    ignored -> merged[idx] = mergeRuns(declarations, left, right), NO_CANCEL);
                if (h != null) {
                    mergeHandles.add(h);
                } else {
                    merged[idx] = mergeRuns(declarations, left, right);
                }
            }
            for (WorkerPool.GenericHandle h : mergeHandles) {
                try {
                    h.await(5L, java.util.concurrent.TimeUnit.SECONDS);
                } catch (Exception failure) {
                    throw new IllegalStateException("entity declaration merge slice failed", failure);
                }
            }
            current = Arrays.asList(merged);
        }
        Integer[] finalOrder = current.get(0);
        int[] perm = new int[count];
        for (int i = 0; i < count; i++) {
            perm[i] = finalOrder[i];
        }
        return perm;
    }

    private static Integer[] mergeRuns(JobDeclaration[] declarations, Integer[] left,
                                       Integer[] right) {
        Integer[] out = new Integer[left.length + right.length];
        int i = 0;
        int j = 0;
        int k = 0;
        while (i < left.length && j < right.length) {
            if (declarations[left[i]].key().compareTo(declarations[right[j]].key()) <= 0) {
                out[k++] = left[i++];
            } else {
                out[k++] = right[j++];
            }
        }
        while (i < left.length) {
            out[k++] = left[i++];
        }
        while (j < right.length) {
            out[k++] = right[j++];
        }
        return out;
    }

    private static void buildPermutedRange(List<Entity> selected, int[] perm, String worldId,
                                           String siteId, long worldEpoch, String worldScope,
                                           List<JobDeclaration.DomainRef> entityRef,
                                           EntityObjectGenerations generations,
                                           JobDeclaration[] declarations,
                                           FrozenDeclarations.Candidate[] candidates,
                                           java.util.concurrent.atomic.AtomicBoolean ordered,
                                           int start, int end) {
        int count = selected.size();
        String prevKey = null;
        for (int i = start; i < end; i++) {
            int idx = perm[i];
            if (idx < 0 || idx >= count) {
                ordered.set(false);
                return;
            }
            Entity entity = selected.get(idx);
            java.util.UUID uuid = entity.getUUID();
            EntityObjectGenerations.Entry entry = generations.entryForEntity(worldId,
                entity.getId(), uuid);
            String domain = entry != null ? entry.entityStateKey()
                : FrozenDeclarations.ENTITY_STATE_PREFIX + uuid.getMostSignificantBits() + ":"
                    + uuid.getLeastSignificantBits() + ":0";
            if (prevKey != null && prevKey.compareTo(domain) >= 0) {
                ordered.set(false);
            }
            prevKey = domain;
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

    private static void buildRange(List<Entity> selected, String worldId, String siteId,
                                   long worldEpoch, String worldScope,
                                   List<JobDeclaration.DomainRef> entityRef,
                                   EntityObjectGenerations generations,
                                   JobDeclaration[] declarations,
                                   FrozenDeclarations.Candidate[] candidates, int start, int end) {
        for (int i = start; i < end; i++) {
            Entity entity = selected.get(i);
            java.util.UUID uuid = entity.getUUID();
            EntityObjectGenerations.Entry entry = generations.entryForEntity(worldId,
                entity.getId(), uuid);
            String domain = entry != null ? entry.entityStateKey()
                : FrozenDeclarations.ENTITY_STATE_PREFIX + uuid.getMostSignificantBits() + ":"
                    + uuid.getLeastSignificantBits() + ":0";
            // Warm String.hash across workers so single-threaded planner/account maps avoid hashing.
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
