/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.item.ItemEntity;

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
    private static final int TARGET_STRIDE = 8;
    private static final int SPATIAL_STRIDE = 4;
    private static final long TAG_ITEM_CELL = 1L << 61;
    private static final long TAG_ORB_CELL = 2L << 61;
    private static final class Scratch {
        int[] entityOwners = new int[16384];
        int[] actorIds = new int[0];
        int[] targetEntityIds = new int[0];
        byte[] targetEntityCounts = new byte[0];
        long[] spatialCellKeys = new long[0];
        byte[] spatialCellCounts = new byte[0];
    }

    private static final ThreadLocal<Scratch> THREAD_SCRATCH = ThreadLocal.withInitial(Scratch::new);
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
                     int[] succTarget, int independentCount, int conflictComponentCount,
                     int[] componentSizes, int[][] componentMemberIds) {
        Partition(int[] componentIds, int[] predecessorIndex, int[] waveLevels,
                  int maxWaveLevel, int[] inDegree, int[] succHead, int[] succNext,
                  int[] succTarget, int independentCount, int conflictComponentCount) {
            this(componentIds, predecessorIndex, waveLevels, maxWaveLevel, inDegree,
                succHead, succNext, succTarget, independentCount, conflictComponentCount, null, null);
        }

        int componentSize(int seatIndex) {
            if (componentSizes == null || seatIndex < 0 || seatIndex >= componentIds.length) {
                return 1;
            }
            return componentSizes[componentIds[seatIndex]];
        }

        int[] memberIdsFor(int seatIndex) {
            if (componentMemberIds == null || seatIndex < 0 || seatIndex >= componentIds.length) {
                return null;
            }
            return componentMemberIds[componentIds[seatIndex]];
        }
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
            return partitionParallel(orderedSeats, null, null, count, parent, pool);
        }
        int[] waveLevels = new int[count];
        int[] actorIds = new int[count];
        int maxWaveLevel = 0;
        DagBuilder dag = new DagBuilder(count, count);
        Map<Object, Integer> lastOwnerByKey = new HashMap<>(Math.max(16, count * 2));
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap lastOwnerByCell = null;
        long[] cellScratch = new long[SPATIAL_STRIDE];
        for (int i = 0; i < count; i++) {
            dag.beginActor();
            int level = 0;
            Entity entity = orderedSeats.get(i).deferredRow().entity();
            Mob mob = orderedSeats.get(i).deferredRow().mob();
            actorIds[i] = entity.getId();
            UUID uuid = entity.getUUID();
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
            // K1: GoalSelector / Living combat targets (plus K5 player proxy via target UUID).
            if (mob != null) {
                level = bindEntityRef(lastOwnerByKey, parent, waveLevels, dag, i, level,
                    mob.getTarget());
            }
            if (entity instanceof LivingEntity living) {
                level = bindEntityRef(lastOwnerByKey, parent, waveLevels, dag, i, level,
                    living.getLastHurtByMob());
                level = bindEntityRef(lastOwnerByKey, parent, waveLevels, dag, i, level,
                    living.getLastHurtMob());
            }
            // K2: Riding and leash topology unioned into one ordered component.
            if (entity.isPassenger() || entity.isVehicle()) {
                level = bindEntityRef(lastOwnerByKey, parent, waveLevels, dag, i, level,
                    entity.getRootVehicle());
            }
            if (entity instanceof Leashable leash && leash.isLeashed()) {
                level = bindEntityRef(lastOwnerByKey, parent, waveLevels, dag, i, level,
                    leash.getLeashHolder());
            }
            // K4: 8x8x8 spatial merge cell keys (with boundary overlap) for ItemEntity / ExperienceOrb.
            int cellCount = extractSpatialCells(entity, cellScratch, 0);
            if (cellCount > 0) {
                if (lastOwnerByCell == null) {
                    lastOwnerByCell = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap(32);
                    lastOwnerByCell.defaultReturnValue(-1);
                }
                for (int c = 0; c < cellCount; c++) {
                    int prev = lastOwnerByCell.put(cellScratch[c], i);
                    if (prev >= 0 && prev != i) {
                        union(parent, prev, i);
                        dag.addEdge(prev, i);
                        if (waveLevels[prev] >= level) {
                            level = waveLevels[prev] + 1;
                        }
                    }
                }
            }
            Brain<?> brain = mob == null ? null : mob.getBrain();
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
        return finishPartition(parent, waveLevels, maxWaveLevel, dag, count, actorIds);
    }

    /** Partitions a dense array of live entities into K1/K2/K4/POI conflict components. */
    static Partition partitionEntities(net.minecraft.server.level.ServerLevel level,
                                       Entity[] entities, int count, WorkerPool pool) {
        if (count == 0) {
            return new Partition(EMPTY_INT, EMPTY_INT, EMPTY_INT, 0, EMPTY_INT, EMPTY_INT,
                EMPTY_INT, EMPTY_INT, 0, 0);
        }
        int[] parent = new int[count];
        for (int i = 0; i < count; i++) {
            parent[i] = i;
        }
        return partitionParallel(null, level, entities, count, parent, pool);
    }

    private static Partition partitionParallel(List<NativePumpRow> orderedSeats,
                                               net.minecraft.server.level.ServerLevel directLevel,
                                               Entity[] directEntities, int count,
                                               int[] parent, WorkerPool pool) {
        Object[][] extractedPois = new Object[count][];
        Scratch scratch = THREAD_SCRATCH.get();
        if (scratch.actorIds.length < count) {
            scratch.actorIds = new int[count];
            scratch.targetEntityIds = new int[count * TARGET_STRIDE];
            scratch.targetEntityCounts = new byte[count];
            scratch.spatialCellKeys = new long[count * SPATIAL_STRIDE];
            scratch.spatialCellCounts = new byte[count];
        }
        int[] actorIds = scratch.actorIds;
        int[] targetEntityIds = scratch.targetEntityIds;
        byte[] targetEntityCounts = scratch.targetEntityCounts;
        long[] spatialCellKeys = scratch.spatialCellKeys;
        byte[] spatialCellCounts = scratch.spatialCellCounts;
        java.util.Arrays.fill(targetEntityCounts, 0, count, (byte) 0);
        java.util.Arrays.fill(spatialCellCounts, 0, count, (byte) 0);
        int maxSlots = pool.scanSlots(count, 256);
        boolean[] sliceHasEntityTargets = new boolean[maxSlots];
        int[] slicePoiCounts = new int[maxSlots];
        int[] sliceEntityTargetCounts = new int[maxSlots];
        int[] sliceSpatialKeyCounts = new int[maxSlots];
        int[] sliceMaxEntityIds = new int[maxSlots];
        java.util.Arrays.fill(sliceMaxEntityIds, -1);
        @SuppressWarnings("unchecked")
        List<Entity>[] sliceUnprepared = new List[maxSlots];
        int slices;
        if (count < 512 || pool == null || !pool.accepting() || pool.count() < 2) {
            extractSlice(orderedSeats, directLevel, directEntities, extractedPois, actorIds,
                targetEntityIds, targetEntityCounts, spatialCellKeys, spatialCellCounts,
                sliceHasEntityTargets, slicePoiCounts, sliceEntityTargetCounts,
                sliceSpatialKeyCounts, sliceMaxEntityIds, sliceUnprepared, 0, 0, count);
            slices = 1;
        } else {
            slices = pool.parallelForIndexed(count, 256, maxSlots, (slot, from, to) ->
                extractSlice(orderedSeats, directLevel, directEntities, extractedPois, actorIds,
                    targetEntityIds, targetEntityCounts, spatialCellKeys, spatialCellCounts,
                    sliceHasEntityTargets, slicePoiCounts, sliceEntityTargetCounts,
                    sliceSpatialKeyCounts, sliceMaxEntityIds, sliceUnprepared, slot, from, to));
        }
        net.minecraft.server.level.ServerLevel prepLevel = directLevel != null ? directLevel
            : (orderedSeats != null && !orderedSeats.isEmpty()
                ? orderedSeats.get(0).deferredRow().level() : null);
        OwnerSharedRandomSource sharedRng = prepLevel != null
            && prepLevel.getRandom() instanceof OwnerSharedRandomSource s ? s : null;
        if (sharedRng != null) {
            for (int s = 0; s < slices; s++) {
                List<Entity> unprepared = sliceUnprepared[s];
                if (unprepared != null) {
                    for (int u = 0, un = unprepared.size(); u < un; u++) {
                        sharedRng.prepareOwnerRow(prepLevel, unprepared.get(u), "entity");
                    }
                }
            }
        }
        int totalPoiKeys = 0;
        int totalEntityKeys = 0;
        int totalSpatialKeys = 0;
        int maxEntityId = -1;
        boolean anyEntityTargets = false;
        for (int s = 0; s < slices; s++) {
            totalPoiKeys += slicePoiCounts[s];
            totalEntityKeys += sliceEntityTargetCounts[s];
            totalSpatialKeys += sliceSpatialKeyCounts[s];
            anyEntityTargets |= sliceHasEntityTargets[s];
            if (sliceMaxEntityIds[s] > maxEntityId) {
                maxEntityId = sliceMaxEntityIds[s];
            }
        }
        int totalKeys = totalPoiKeys + totalEntityKeys + totalSpatialKeys;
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
            if (scratch.entityOwners.length < denseLen) {
                int next = Math.min(DENSE_ENTITY_ID_LIMIT,
                    Math.max(denseLen, scratch.entityOwners.length << 1));
                scratch.entityOwners = new int[next];
            }
            entityOwners = scratch.entityOwners;
            java.util.Arrays.fill(entityOwners, 0, denseLen, -1);
        }
        it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<Object> lastOwnerByPoi = null;
        if (totalPoiKeys > 0) {
            lastOwnerByPoi = new it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<>(
                Math.max(64, totalPoiKeys));
            lastOwnerByPoi.defaultReturnValue(-1);
        }
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap lastOwnerByCell = null;
        if (totalSpatialKeys > 0) {
            lastOwnerByCell = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap(
                Math.max(64, totalSpatialKeys));
            lastOwnerByCell.defaultReturnValue(-1);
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
                    int base = i * TARGET_STRIDE;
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
            int sCount = spatialCellCounts[i];
            if (sCount > 0) {
                int sBase = i * SPATIAL_STRIDE;
                for (int c = 0; c < sCount; c++) {
                    int prev = lastOwnerByCell.put(spatialCellKeys[sBase + c], i);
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
        return finishPartition(parent, waveLevels, maxWaveLevel, dag, count, actorIds);
    }

    private static void extractSlice(List<NativePumpRow> orderedSeats,
                                     net.minecraft.server.level.ServerLevel directLevel,
                                     Entity[] directEntities, Object[][] extractedPois,
                                     int[] actorIds, int[] targetEntityIds,
                                     byte[] targetEntityCounts, long[] spatialCellKeys,
                                     byte[] spatialCellCounts, boolean[] sliceHasEntityTargets,
                                     int[] slicePoiCounts, int[] sliceEntityTargetCounts,
                                     int[] sliceSpatialKeyCounts, int[] sliceMaxEntityIds,
                                     List<Entity>[] sliceUnprepared,
                                     int sliceIndex, int from, int to) {
        int poiCount = 0;
        int entityTargetCount = 0;
        int spatialKeyCount = 0;
        int maxId = sliceMaxEntityIds[sliceIndex];
        boolean anyEntity = sliceHasEntityTargets[sliceIndex];
        List<Entity> unprepared = sliceUnprepared[sliceIndex];
        net.minecraft.server.level.ServerLevel lvl = directLevel;
        if (lvl == null && orderedSeats != null && from < to) {
            lvl = orderedSeats.get(from).deferredRow().level();
        }
        OwnerSharedRandomSource shared = lvl != null
            && lvl.getRandom() instanceof OwnerSharedRandomSource s ? s : null;
        for (int i = from; i < to; i++) {
            Entity entity;
            Mob mob;
            if (directEntities != null) {
                entity = directEntities[i];
                mob = entity instanceof Mob m ? m : null;
            } else {
                ServerThreadOwnerPhase.DeferredRow deferred = orderedSeats.get(i).deferredRow();
                entity = deferred.entity();
                mob = deferred.mob();
            }
            if (shared != null && !shared.isEntityPrepared(entity)) {
                if (unprepared == null) {
                    unprepared = new ArrayList<>(64);
                }
                unprepared.add(entity);
            }
            int selfId = entity.getId();
            actorIds[i] = selfId;
            if (selfId >= 0 && selfId < DENSE_ENTITY_ID_LIMIT && selfId > maxId) {
                maxId = selfId;
            }
            int tPos = 0;
            int base = i * TARGET_STRIDE;
            // K1: GoalSelector & Living combat targets (also captures Player targets for K5).
            if (mob != null) {
                LivingEntity target = mob.getTarget();
                if (target != null) {
                    int tid = target.getId();
                    targetEntityIds[base + tPos++] = tid;
                    if (tid >= 0 && tid < DENSE_ENTITY_ID_LIMIT && tid > maxId) {
                        maxId = tid;
                    }
                    anyEntity = true;
                }
            }
            if (entity instanceof LivingEntity living) {
                LivingEntity hurtBy = living.getLastHurtByMob();
                if (hurtBy != null) {
                    int tid = hurtBy.getId();
                    targetEntityIds[base + tPos++] = tid;
                    if (tid >= 0 && tid < DENSE_ENTITY_ID_LIMIT && tid > maxId) {
                        maxId = tid;
                    }
                    anyEntity = true;
                }
                LivingEntity hurtMob = living.getLastHurtMob();
                if (hurtMob != null) {
                    int tid = hurtMob.getId();
                    targetEntityIds[base + tPos++] = tid;
                    if (tid >= 0 && tid < DENSE_ENTITY_ID_LIMIT && tid > maxId) {
                        maxId = tid;
                    }
                    anyEntity = true;
                }
            }
            // K2: Riding and leash topology.
            if (entity.isPassenger() || entity.isVehicle()) {
                Entity rootVehicle = entity.getRootVehicle();
                if (rootVehicle != null && rootVehicle != entity) {
                    int tid = rootVehicle.getId();
                    targetEntityIds[base + tPos++] = tid;
                    if (tid >= 0 && tid < DENSE_ENTITY_ID_LIMIT && tid > maxId) {
                        maxId = tid;
                    }
                    anyEntity = true;
                }
            }
            if (entity instanceof Leashable leash && leash.isLeashed()) {
                Entity holder = leash.getLeashHolder();
                if (holder != null && holder != entity) {
                    int tid = holder.getId();
                    targetEntityIds[base + tPos++] = tid;
                    if (tid >= 0 && tid < DENSE_ENTITY_ID_LIMIT && tid > maxId) {
                        maxId = tid;
                    }
                    anyEntity = true;
                }
            }
            Brain<?> brain = mob == null ? null : mob.getBrain();
            if (brain != null) {
                int mask;
                if (brain instanceof PrtsBrainConflictAccess access) {
                    mask = access.prts$conflictMemoryMask();
                } else {
                    mask = 0x7F;
                }
                if (mask != 0) {
                    java.util.Optional<? extends net.minecraft.world.entity.ai.memory.ExpirableValue<?>>[] memArr =
                        brain instanceof PrtsBrainConflictAccess fastBrain ? fastBrain.prts$memoryArray() : null;
                    var memories = memArr == null ? brain.getMemories() : null;
                    if (memArr != null || (memories != null && !memories.isEmpty())) {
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
                }
            }
            if (tPos > 0) {
                targetEntityCounts[i] = (byte) tPos;
                entityTargetCount += tPos;
            }
            int sCount = extractSpatialCells(entity, spatialCellKeys, i * SPATIAL_STRIDE);
            if (sCount > 0) {
                spatialCellCounts[i] = (byte) sCount;
                spatialKeyCount += sCount;
            }
        }
        slicePoiCounts[sliceIndex] += poiCount;
        sliceEntityTargetCounts[sliceIndex] += entityTargetCount;
        sliceSpatialKeyCounts[sliceIndex] += spatialKeyCount;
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
        return finishPartition(parent, waveLevels, maxWaveLevel, dag, count, null);
    }

    private static Partition finishPartition(int[] parent, int[] waveLevels, int maxWaveLevel,
                                             DagBuilder dag, int count, int[] actorIds) {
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
        int[][] componentMemberIds = null;
        if (conflictComponents > 0 && actorIds != null) {
            componentMemberIds = new int[count][];
            int[] fillPos = new int[count];
            for (int i = 0; i < count; i++) {
                int root = componentIds[i];
                if (rootSize[root] > 1) {
                    int[] members = componentMemberIds[root];
                    if (members == null) {
                        members = new int[rootSize[root]];
                        componentMemberIds[root] = members;
                    }
                    members[fillPos[root]++] = actorIds[i];
                }
            }
        }
        return new Partition(componentIds, predecessorIndex, waveLevels, maxWaveLevel, dag.inDegree,
            dag.succHead, dag.succNext, dag.succTarget, independent, conflictComponents,
            rootSize, componentMemberIds);
    }

    /** Extracts spatial merge cell keys (with 1-block boundary neighbors) for entities whose tick
     * merges with adjacent same-family entities: 4x4x4 cells for ItemEntity (0.5-block vanilla
     * merge inflate) and 8x8x8 cells for ExperienceOrb (8-block scan radius). Zero cost for mobs. */
    static int extractSpatialCells(Entity entity, long[] out, int offset) {
        if (entity instanceof ItemEntity) {
            return packItemSpatialCells(entity.getX(), entity.getY(), entity.getZ(), out, offset);
        }
        if (entity instanceof ExperienceOrb) {
            return packSpatialCells(TAG_ORB_CELL, entity.getX(), entity.getY(), entity.getZ(), out, offset);
        }
        return 0;
    }

    /** Packs primary 4x4x4 item cell plus 1-block boundary neighbor cells along X/Z so any two
     * mergeable items (0.5-block inflate) or items inside the same block share a conflict key while
     * distinct belts/funnels 4+ blocks apart run concurrently across workers. */
    static int packItemSpatialCells(double x, double y, double z, long[] out, int offset) {
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        int cx = bx >> 2;
        int cy = by >> 2;
        int cz = bz >> 2;
        int dx = (bx & 3) == 0 ? -1 : ((bx & 3) == 3 ? 1 : 0);
        int dz = (bz & 3) == 0 ? -1 : ((bz & 3) == 3 ? 1 : 0);
        int n = 0;
        out[offset + n++] = packCellKey(TAG_ITEM_CELL, cx, cy, cz);
        if (dx != 0) {
            out[offset + n++] = packCellKey(TAG_ITEM_CELL, cx + dx, cy, cz);
        }
        if (dz != 0) {
            out[offset + n++] = packCellKey(TAG_ITEM_CELL, cx, cy, cz + dz);
        }
        if (dx != 0 && dz != 0) {
            out[offset + n++] = packCellKey(TAG_ITEM_CELL, cx + dx, cy, cz + dz);
        }
        return n;
    }

    /** Packs primary 8x8x8 cell plus any 1-block boundary neighbor cells along X/Z so two mergeable
     * entities straddling an 8-block boundary always share at least one key. */
    static int packSpatialCells(long tag, double x, double y, double z, long[] out, int offset) {
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        int cx = bx >> 3;
        int cy = by >> 3;
        int cz = bz >> 3;
        int dx = (bx & 7) == 0 ? -1 : ((bx & 7) == 7 ? 1 : 0);
        int dz = (bz & 7) == 0 ? -1 : ((bz & 7) == 7 ? 1 : 0);
        int n = 0;
        out[offset + n++] = packCellKey(tag, cx, cy, cz);
        if (dx != 0) {
            out[offset + n++] = packCellKey(tag, cx + dx, cy, cz);
        }
        if (dz != 0) {
            out[offset + n++] = packCellKey(tag, cx, cy, cz + dz);
        }
        if (dx != 0 && dz != 0) {
            out[offset + n++] = packCellKey(tag, cx + dx, cy, cz + dz);
        }
        return n;
    }

    private static long packCellKey(long tag, int cx, int cy, int cz) {
        return tag
            | (((long) cx & 0x3FFFFFL) << 39)
            | (((long) cz & 0x3FFFFFL) << 17)
            | ((long) cy & 0x1FFFFL);
    }

    private static int bindEntityRef(Map<Object, Integer> lastOwnerByKey, int[] parent,
                                     int[] waveLevels, DagBuilder dag, int index, int level,
                                     Entity target) {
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
