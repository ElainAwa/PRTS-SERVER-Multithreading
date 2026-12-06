/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Deterministic conflict partitioner for a parallel entity write wave. Actors with disjoint write
 * targets run concurrently across seats; actors sharing an interaction target, combat target, or
 * POI target are unioned into a small connected component ordered by frozen seat position. */
final class NativeWritePartitioner {

    private static final int PARALLEL_THRESHOLD = 256;
    private static final int DENSE_ENTITY_ID_LIMIT = 262144;
    private static int[] reusableEntityOwners = new int[16384];
    private static final GenericCancel NO_CANCEL = new GenericCancel() {
        @Override
        public boolean cancelled() {
            return false;
        }

        @Override
        public boolean cancel() {
            return false;
        }

        @Override
        public void markEffectPossible() {
        }

        @Override
        public boolean effectPossible() {
            return false;
        }
    };

    private static final int[] EMPTY_INT = new int[0];

    record Target(int seat, UUID actorUuid, List<Object> conflictKeys) {
    }

    record Partition(int[] componentIds, int[] predecessorIndex, int[] waveLevels,
                     int maxWaveLevel, int[] inDegree, int[] succHead, int[] succNext,
                     int[] succTarget, int independentCount, int conflictComponentCount) {
    }

    private static final class DagBuilder {
        final int[] inDegree;
        final int[] succHead;
        int[] succNext;
        int[] succTarget;
        int edgeCount;
        private int[] rowPreds = new int[8];
        private int rowPredCount;

        DagBuilder(int count, int initialEdgeCap) {
            this.inDegree = new int[count];
            this.succHead = new int[count];
            java.util.Arrays.fill(this.succHead, -1);
            int cap = Math.max(16, initialEdgeCap);
            this.succNext = new int[cap];
            this.succTarget = new int[cap];
        }

        void beginActor() {
            rowPredCount = 0;
        }

        void addEdge(int prev, int curr) {
            for (int k = 0; k < rowPredCount; k++) {
                if (rowPreds[k] == prev) {
                    return;
                }
            }
            if (rowPredCount == rowPreds.length) {
                rowPreds = java.util.Arrays.copyOf(rowPreds, rowPreds.length << 1);
            }
            rowPreds[rowPredCount++] = prev;
            inDegree[curr]++;
            if (edgeCount == succTarget.length) {
                int nextCap = succTarget.length << 1;
                succNext = java.util.Arrays.copyOf(succNext, nextCap);
                succTarget = java.util.Arrays.copyOf(succTarget, nextCap);
            }
            int e = edgeCount++;
            succTarget[e] = curr;
            succNext[e] = succHead[prev];
            succHead[prev] = e;
        }
    }

    private NativeWritePartitioner() {
    }

    static Partition partition(List<NativePumpRow> orderedSeats) {
        return partition(orderedSeats, null);
    }

    static Partition partition(List<NativePumpRow> orderedSeats, WorkerPool pool) {
        int count = orderedSeats.size();
        if (count == 0) {
            return new Partition(EMPTY_INT, EMPTY_INT, EMPTY_INT, 0, EMPTY_INT, EMPTY_INT,
                EMPTY_INT, EMPTY_INT, 0, 0);
        }
        int[] parent = new int[count];
        for (int i = 0; i < count; i++) {
            parent[i] = i;
        }
        if (count >= PARALLEL_THRESHOLD && pool != null && pool.accepting() && pool.count() > 1) {
            return partitionParallel(orderedSeats, parent, pool);
        }
        int[] waveLevels = new int[count];
        int maxWaveLevel = 0;
        DagBuilder dag = new DagBuilder(count, count);
        Map<Object, Integer> lastOwnerByKey = new HashMap<>(Math.max(16, count * 2));
        for (int i = 0; i < count; i++) {
            dag.beginActor();
            int level = 0;
            Mob mob = orderedSeats.get(i).deferredRow().mob();
            UUID uuid = mob.getUUID();
            if (uuid != null) {
                Integer prev = lastOwnerByKey.put(uuid, i);
                if (prev != null && prev != i) {
                    union(parent, prev, i);
                    dag.addEdge(prev, i);
                    if (waveLevels[prev] >= level) {
                        level = waveLevels[prev] + 1;
                    }
                }
            }
            Brain<?> brain = mob.getBrain();
            if (brain != null) {
                level = bindEntityMemory(lastOwnerByKey, parent, waveLevels, dag, i, level, brain,
                    MemoryModuleType.INTERACTION_TARGET);
                level = bindEntityMemory(lastOwnerByKey, parent, waveLevels, dag, i, level, brain,
                    MemoryModuleType.ATTACK_TARGET);
                level = bindEntityMemory(lastOwnerByKey, parent, waveLevels, dag, i, level, brain,
                    MemoryModuleType.HURT_BY_ENTITY);
                level = bindPoiMemory(lastOwnerByKey, parent, waveLevels, dag, i, level, brain,
                    MemoryModuleType.JOB_SITE);
                level = bindPoiMemory(lastOwnerByKey, parent, waveLevels, dag, i, level, brain,
                    MemoryModuleType.POTENTIAL_JOB_SITE);
                level = bindPoiMemory(lastOwnerByKey, parent, waveLevels, dag, i, level, brain,
                    MemoryModuleType.HOME);
                level = bindPoiMemory(lastOwnerByKey, parent, waveLevels, dag, i, level, brain,
                    MemoryModuleType.MEETING_POINT);
            }
            waveLevels[i] = level;
            if (level > maxWaveLevel) {
                maxWaveLevel = level;
            }
        }
        return finishPartition(parent, waveLevels, maxWaveLevel, dag, count);
    }

    private static Partition partitionParallel(List<NativePumpRow> orderedSeats, int[] parent,
                                               WorkerPool pool) {
        int count = orderedSeats.size();
        Object[][] extractedPois = new Object[count][];
        int[] actorIds = new int[count];
        int[] targetEntityIds = new int[count * 3];
        byte[] targetEntityCounts = new byte[count];
        int maxSlots = Math.min(13, pool.count());
        boolean[] sliceHasEntityTargets = new boolean[maxSlots];
        int[] slicePoiCounts = new int[maxSlots];
        int[] sliceEntityTargetCounts = new int[maxSlots];
        int[] sliceMaxEntityIds = new int[maxSlots];
        java.util.Arrays.fill(sliceMaxEntityIds, -1);
        @SuppressWarnings("unchecked")
        List<ServerThreadOwnerPhase.DeferredRow>[] sliceUnprepared = new List[maxSlots];
        int slices = pool.parallelForIndexed(count, 256, maxSlots, (slot, from, to) ->
            extractSlice(orderedSeats, extractedPois, actorIds, targetEntityIds,
                targetEntityCounts, sliceHasEntityTargets, slicePoiCounts,
                sliceEntityTargetCounts, sliceMaxEntityIds, sliceUnprepared, slot, from, to));
        for (int s = 0; s < slices; s++) {
            List<ServerThreadOwnerPhase.DeferredRow> unprepared = sliceUnprepared[s];
            if (unprepared != null) {
                for (int u = 0; u < unprepared.size(); u++) {
                    ServerThreadOwnerPhase.DeferredRow deferred = unprepared.get(u);
                    if (deferred.level().getRandom() instanceof OwnerSharedRandomSource shared) {
                        shared.prepareOwnerRow(deferred.level(), deferred.mob(), "entity");
                    }
                }
            }
        }
        int totalPoiKeys = 0;
        int totalEntityKeys = 0;
        int maxEntityId = -1;
        boolean anyEntityTargets = false;
        for (int s = 0; s < slices; s++) {
            totalPoiKeys += slicePoiCounts[s];
            totalEntityKeys += sliceEntityTargetCounts[s];
            anyEntityTargets |= sliceHasEntityTargets[s];
            if (sliceMaxEntityIds[s] > maxEntityId) {
                maxEntityId = sliceMaxEntityIds[s];
            }
        }
        int totalKeys = totalPoiKeys + totalEntityKeys;
        int[] waveLevels = new int[count];
        if (totalKeys == 0) {
            int[] componentIds = new int[count];
            int[] predecessorIndex = new int[count];
            int[] succHead = new int[count];
            for (int i = 0; i < count; i++) {
                componentIds[i] = i;
                predecessorIndex[i] = -1;
                succHead[i] = -1;
            }
            return new Partition(componentIds, predecessorIndex, waveLevels, 0, new int[count],
                succHead, EMPTY_INT, EMPTY_INT, count, 0);
        }
        int[] entityOwners = null;
        it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap entityOwnerOverflow = null;
        if (anyEntityTargets) {
            int denseLen = Math.min(DENSE_ENTITY_ID_LIMIT, Math.max(64, maxEntityId + 1));
            if (reusableEntityOwners.length < denseLen) {
                int next = Math.min(DENSE_ENTITY_ID_LIMIT,
                    Math.max(denseLen, reusableEntityOwners.length << 1));
                reusableEntityOwners = new int[next];
            }
            entityOwners = reusableEntityOwners;
            java.util.Arrays.fill(entityOwners, 0, denseLen, -1);
        }
        it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<Object> lastOwnerByPoi = null;
        if (totalPoiKeys > 0) {
            lastOwnerByPoi = new it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<>(
                Math.max(64, totalPoiKeys));
            lastOwnerByPoi.defaultReturnValue(-1);
        }
        DagBuilder dag = new DagBuilder(count, Math.max(count, totalKeys));
        int maxWaveLevel = 0;
        int denseLimit = entityOwners == null ? 0 : entityOwners.length;
        for (int i = 0; i < count; i++) {
            dag.beginActor();
            int level = 0;
            if (anyEntityTargets) {
                int selfId = actorIds[i];
                int prev;
                if (selfId >= 0 && selfId < denseLimit) {
                    prev = entityOwners[selfId];
                    entityOwners[selfId] = i;
                } else {
                    if (entityOwnerOverflow == null) {
                        entityOwnerOverflow = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap(16);
                        entityOwnerOverflow.defaultReturnValue(-1);
                    }
                    prev = entityOwnerOverflow.put(selfId, i);
                }
                if (prev >= 0 && prev != i) {
                    union(parent, prev, i);
                    dag.addEdge(prev, i);
                    if (waveLevels[prev] >= level) {
                        level = waveLevels[prev] + 1;
                    }
                }
                int tCount = targetEntityCounts[i];
                if (tCount > 0) {
                    int base = i * 3;
                    for (int t = 0; t < tCount; t++) {
                        int tid = targetEntityIds[base + t];
                        int tPrev;
                        if (tid >= 0 && tid < denseLimit) {
                            tPrev = entityOwners[tid];
                            entityOwners[tid] = i;
                        } else {
                            if (entityOwnerOverflow == null) {
                                entityOwnerOverflow =
                                    new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap(16);
                                entityOwnerOverflow.defaultReturnValue(-1);
                            }
                            tPrev = entityOwnerOverflow.put(tid, i);
                        }
                        if (tPrev >= 0 && tPrev != i) {
                            union(parent, tPrev, i);
                            dag.addEdge(tPrev, i);
                            if (waveLevels[tPrev] >= level) {
                                level = waveLevels[tPrev] + 1;
                            }
                        }
                    }
                }
            }
            Object[] pois = extractedPois[i];
            if (pois != null) {
                for (Object key : pois) {
                    if (key == null) {
                        break;
                    }
                    int prev = lastOwnerByPoi.put(key, i);
                    if (prev >= 0 && prev != i) {
                        union(parent, prev, i);
                        dag.addEdge(prev, i);
                        if (waveLevels[prev] >= level) {
                            level = waveLevels[prev] + 1;
                        }
                    }
                }
            }
            waveLevels[i] = level;
            if (level > maxWaveLevel) {
                maxWaveLevel = level;
            }
        }
        return finishPartition(parent, waveLevels, maxWaveLevel, dag, count);
    }

    private static void extractSlice(List<NativePumpRow> orderedSeats, Object[][] extractedPois,
                                     int[] actorIds, int[] targetEntityIds,
                                     byte[] targetEntityCounts, boolean[] sliceHasEntityTargets,
                                     int[] slicePoiCounts, int[] sliceEntityTargetCounts,
                                     int[] sliceMaxEntityIds,
                                     List<ServerThreadOwnerPhase.DeferredRow>[] sliceUnprepared,
                                     int sliceIndex, int from, int to) {
        int poiCount = 0;
        int entityTargetCount = 0;
        int maxId = sliceMaxEntityIds[sliceIndex];
        boolean anyEntity = sliceHasEntityTargets[sliceIndex];
        List<ServerThreadOwnerPhase.DeferredRow> unprepared = sliceUnprepared[sliceIndex];
        for (int i = from; i < to; i++) {
            ServerThreadOwnerPhase.DeferredRow deferred = orderedSeats.get(i).deferredRow();
            Mob mob = deferred.mob();
            if (deferred.level().getRandom() instanceof OwnerSharedRandomSource shared
                && !shared.isEntityPrepared(mob)) {
                if (unprepared == null) {
                    unprepared = new ArrayList<>(64);
                }
                unprepared.add(deferred);
            }
            int selfId = mob.getId();
            actorIds[i] = selfId;
            if (selfId >= 0 && selfId < DENSE_ENTITY_ID_LIMIT && selfId > maxId) {
                maxId = selfId;
            }
            Brain<?> brain = mob.getBrain();
            if (brain == null) {
                continue;
            }
            int mask;
            if (brain instanceof PrtsBrainConflictAccess access) {
                mask = access.prts$conflictMemoryMask();
                if (mask == 0) {
                    continue;
                }
            } else {
                mask = 0x7F;
            }
            java.util.Optional<? extends net.minecraft.world.entity.ai.memory.ExpirableValue<?>>[] memArr =
                brain instanceof PrtsBrainConflictAccess fastBrain ? fastBrain.prts$memoryArray() : null;
            var memories = memArr == null ? brain.getMemories() : null;
            if (memArr == null && (memories == null || memories.isEmpty())) {
                continue;
            }
            int tPos = 0;
            int base = i * 3;
            int tid;
            if ((mask & PrtsBrainConflictAccess.BIT_INTERACTION_TARGET) != 0
                && (tid = readEntityIdMemory(memArr, memories,
                    MemoryModuleType.INTERACTION_TARGET)) != Integer.MIN_VALUE) {
                targetEntityIds[base + tPos++] = tid;
                if (tid >= 0 && tid < DENSE_ENTITY_ID_LIMIT && tid > maxId) {
                    maxId = tid;
                }
                anyEntity = true;
            }
            if ((mask & PrtsBrainConflictAccess.BIT_ATTACK_TARGET) != 0
                && (tid = readEntityIdMemory(memArr, memories,
                    MemoryModuleType.ATTACK_TARGET)) != Integer.MIN_VALUE) {
                targetEntityIds[base + tPos++] = tid;
                if (tid >= 0 && tid < DENSE_ENTITY_ID_LIMIT && tid > maxId) {
                    maxId = tid;
                }
                anyEntity = true;
            }
            if ((mask & PrtsBrainConflictAccess.BIT_HURT_BY_ENTITY) != 0
                && (tid = readEntityIdMemory(memArr, memories,
                    MemoryModuleType.HURT_BY_ENTITY)) != Integer.MIN_VALUE) {
                targetEntityIds[base + tPos++] = tid;
                if (tid >= 0 && tid < DENSE_ENTITY_ID_LIMIT && tid > maxId) {
                    maxId = tid;
                }
                anyEntity = true;
            }
            if (tPos > 0) {
                targetEntityCounts[i] = (byte) tPos;
                entityTargetCount += tPos;
            }
            if ((mask & (PrtsBrainConflictAccess.BIT_JOB_SITE
                | PrtsBrainConflictAccess.BIT_POTENTIAL_JOB_SITE
                | PrtsBrainConflictAccess.BIT_HOME
                | PrtsBrainConflictAccess.BIT_MEETING_POINT)) != 0) {
                Object[] pois = null;
                int pPos = 0;
                Object k;
                if ((mask & PrtsBrainConflictAccess.BIT_JOB_SITE) != 0
                    && (k = readPoiMemory(memArr, memories, MemoryModuleType.JOB_SITE)) != null) {
                    pois = new Object[4];
                    pois[pPos++] = k;
                }
                if ((mask & PrtsBrainConflictAccess.BIT_POTENTIAL_JOB_SITE) != 0
                    && (k = readPoiMemory(memArr, memories,
                        MemoryModuleType.POTENTIAL_JOB_SITE)) != null) {
                    if (pois == null) pois = new Object[4];
                    pois[pPos++] = k;
                }
                if ((mask & PrtsBrainConflictAccess.BIT_HOME) != 0
                    && (k = readPoiMemory(memArr, memories, MemoryModuleType.HOME)) != null) {
                    if (pois == null) pois = new Object[4];
                    pois[pPos++] = k;
                }
                if ((mask & PrtsBrainConflictAccess.BIT_MEETING_POINT) != 0
                    && (k = readPoiMemory(memArr, memories,
                        MemoryModuleType.MEETING_POINT)) != null) {
                    if (pois == null) pois = new Object[4];
                    pois[pPos++] = k;
                }
                if (pois != null) {
                    extractedPois[i] = pois;
                    poiCount += pPos;
                }
            }
        }
        slicePoiCounts[sliceIndex] += poiCount;
        sliceEntityTargetCounts[sliceIndex] += entityTargetCount;
        sliceHasEntityTargets[sliceIndex] = anyEntity;
        sliceMaxEntityIds[sliceIndex] = maxId;
        sliceUnprepared[sliceIndex] = unprepared;
    }

    private static int readEntityIdMemory(
            java.util.Optional<? extends net.minecraft.world.entity.ai.memory.ExpirableValue<?>>[] memArr,
            Map<MemoryModuleType<?>, ?> memories,
            MemoryModuleType<? extends LivingEntity> type) {
        var opt = lookupMemory(memArr, memories, type);
        if (opt == null || opt.isEmpty()) {
            return Integer.MIN_VALUE;
        }
        var expirable = (net.minecraft.world.entity.ai.memory.ExpirableValue<?>) opt.get();
        LivingEntity target = (LivingEntity) expirable.getValue();
        return target == null ? Integer.MIN_VALUE : target.getId();
    }

    private static java.util.Optional<?> lookupMemory(
            java.util.Optional<? extends net.minecraft.world.entity.ai.memory.ExpirableValue<?>>[] memArr,
            Map<MemoryModuleType<?>, ?> memories, MemoryModuleType<?> type) {
        if (memArr != null && type instanceof PrtsMemoryModuleIndex indexed) {
            int idx = indexed.prts$memoryIndex();
            return idx < memArr.length ? memArr[idx] : null;
        }
        return memories == null ? null : (java.util.Optional<?>) memories.get(type);
    }

    private static UUID readEntityMemory(
            java.util.Optional<? extends net.minecraft.world.entity.ai.memory.ExpirableValue<?>>[] memArr,
            Map<MemoryModuleType<?>, ?> memories,
            MemoryModuleType<? extends LivingEntity> type) {
        var opt = lookupMemory(memArr, memories, type);
        if (opt == null || opt.isEmpty()) {
            return null;
        }
        var expirable = (net.minecraft.world.entity.ai.memory.ExpirableValue<?>) opt.get();
        LivingEntity target = (LivingEntity) expirable.getValue();
        return target == null ? null : target.getUUID();
    }

    private static GlobalPos readPoiMemory(
            java.util.Optional<? extends net.minecraft.world.entity.ai.memory.ExpirableValue<?>>[] memArr,
            Map<MemoryModuleType<?>, ?> memories,
            MemoryModuleType<GlobalPos> type) {
        var opt = lookupMemory(memArr, memories, type);
        if (opt == null || opt.isEmpty()) {
            return null;
        }
        var expirable = (net.minecraft.world.entity.ai.memory.ExpirableValue<?>) opt.get();
        return (GlobalPos) expirable.getValue();
    }

    static Partition partitionTargets(List<Target> orderedTargets) {
        int count = orderedTargets.size();
        if (count == 0) {
            return new Partition(EMPTY_INT, EMPTY_INT, EMPTY_INT, 0, EMPTY_INT, EMPTY_INT,
                EMPTY_INT, EMPTY_INT, 0, 0);
        }
        int[] parent = new int[count];
        for (int i = 0; i < count; i++) {
            parent[i] = i;
        }
        int[] waveLevels = new int[count];
        int maxWaveLevel = 0;
        DagBuilder dag = new DagBuilder(count, count);
        Map<Object, Integer> lastOwnerByKey = new HashMap<>(Math.max(16, count * 2));
        for (int i = 0; i < count; i++) {
            dag.beginActor();
            int level = 0;
            Target target = orderedTargets.get(i);
            if (target.actorUuid() != null) {
                Integer prev = lastOwnerByKey.put(target.actorUuid(), i);
                if (prev != null && prev != i) {
                    union(parent, prev, i);
                    dag.addEdge(prev, i);
                    if (waveLevels[prev] >= level) {
                        level = waveLevels[prev] + 1;
                    }
                }
            }
            for (Object key : target.conflictKeys()) {
                if (key == null) {
                    continue;
                }
                Integer prev = lastOwnerByKey.put(key, i);
                if (prev != null && prev != i) {
                    union(parent, prev, i);
                    dag.addEdge(prev, i);
                    if (waveLevels[prev] >= level) {
                        level = waveLevels[prev] + 1;
                    }
                }
            }
            waveLevels[i] = level;
            if (level > maxWaveLevel) {
                maxWaveLevel = level;
            }
        }
        return finishPartition(parent, waveLevels, maxWaveLevel, dag, count);
    }

    private static Partition finishPartition(int[] parent, int[] waveLevels, int maxWaveLevel,
                                             DagBuilder dag, int count) {
        int[] componentIds = new int[count];
        int[] predecessorIndex = new int[count];
        int[] lastInRoot = new int[count];
        int[] rootSize = new int[count];
        for (int i = 0; i < count; i++) {
            lastInRoot[i] = -1;
        }
        for (int i = 0; i < count; i++) {
            int root = find(parent, i);
            componentIds[i] = root;
            predecessorIndex[i] = lastInRoot[root];
            lastInRoot[root] = i;
            rootSize[root]++;
        }
        int independent = 0;
        int conflictComponents = 0;
        for (int i = 0; i < count; i++) {
            if (rootSize[i] == 1) {
                independent++;
            } else if (rootSize[i] > 1) {
                conflictComponents++;
            }
        }
        return new Partition(componentIds, predecessorIndex, waveLevels, maxWaveLevel, dag.inDegree,
            dag.succHead, dag.succNext, dag.succTarget, independent, conflictComponents);
    }

    private static int bindEntityMemory(Map<Object, Integer> lastOwnerByKey, int[] parent,
                                        int[] waveLevels, DagBuilder dag, int index, int level,
                                        Brain<?> brain,
                                        MemoryModuleType<? extends LivingEntity> type) {
        var opt = brain.getMemories().get(type);
        if (opt == null || opt.isEmpty()) {
            return level;
        }
        LivingEntity target = (LivingEntity) opt.get().getValue();
        if (target == null) {
            return level;
        }
        UUID uuid = target.getUUID();
        if (uuid != null) {
            Integer prev = lastOwnerByKey.put(uuid, index);
            if (prev != null && prev != index) {
                union(parent, prev, index);
                dag.addEdge(prev, index);
                if (waveLevels[prev] >= level) {
                    return waveLevels[prev] + 1;
                }
            }
        }
        return level;
    }

    private static int bindPoiMemory(Map<Object, Integer> lastOwnerByKey, int[] parent,
                                     int[] waveLevels, DagBuilder dag, int index, int level,
                                     Brain<?> brain, MemoryModuleType<GlobalPos> type) {
        var opt = brain.getMemories().get(type);
        if (opt == null || opt.isEmpty()) {
            return level;
        }
        GlobalPos pos = (GlobalPos) opt.get().getValue();
        if (pos != null) {
            Integer prev = lastOwnerByKey.put(pos, index);
            if (prev != null && prev != index) {
                union(parent, prev, index);
                dag.addEdge(prev, index);
                if (waveLevels[prev] >= level) {
                    return waveLevels[prev] + 1;
                }
            }
        }
        return level;
    }

    private static int find(int[] parent, int node) {
        int root = node;
        while (parent[root] != root) {
            root = parent[root];
        }
        int cursor = node;
        while (parent[cursor] != root) {
            int next = parent[cursor];
            parent[cursor] = root;
            cursor = next;
        }
        return root;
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
}
