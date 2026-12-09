/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.jobs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The work account of one execution window: every offered business unit is one identity, a unit has
 * at most one seat, at most one pending sub-bucket and at most one terminal closure. The account is
 * the O_input side of the cohort equation, so a reader can always answer how many units were offered,
 * how many were seated, how many are still pending in which sub-bucket and how many closed with which
 * outcome. Mutations are serialized and every read returns a copy.
 *
 * <p>A unit is offered once per window. A repeated offer of the same identity is a no-op, and a
 * closure is final: a closed unit cannot be re-seated, moved to another bucket or closed again. The
 * account is safe across a restart when its {@link #snapshot()} is handed back to {@link #restore}.
 */
public final class WorkAccount {

    /** The terminal answer of one unit. The five members are mutually exclusive. */
    public enum Outcome {
        DONE,
        CANCELLED_NO_EFFECT,
        FAULT,
        PARTIAL_FAULT,
        REJECTED_BEFORE_EFFECT
    }

    /** The pending sub-buckets of one unit. Exactly one bucket applies while a unit is open. */
    public enum Bucket {
        NOT_READY,
        READY,
        RUNNING,
        WAIT_RESULT,
        PUBLISH_PENDING
    }

    /**
     * The identity of one offered unit: the node key, and the logical update ordinal when the job
     * names one. Two ticks of the same node are two units, while a job that names no ordinal keeps
     * exactly the identity it always had.
     */
    public static String unitId(String key, long logicalUpdateOrdinal) {
        if (key == null) {
            return "";
        }
        return logicalUpdateOrdinal > 0L ? key + "#" + logicalUpdateOrdinal : key;
    }

    /** One offered business unit: its stable identity and the world/domain it belongs to. */
    public record Unit(String unitId, String key, String worldId, String domainId) {

        public Unit {
            unitId = unitId == null ? "" : unitId;
            key = key == null ? "" : key;
            worldId = worldId == null ? "" : worldId;
            domainId = domainId == null ? "" : domainId;
        }
    }

    /** The plan position one unit was seated at. */
    public record Seat(long planSequence, long tickIndex, int position) {
    }

    /** The terminal outcome of one unit and the code that explains it. */
    public record Closure(Outcome outcome, String code) {

        public Closure {
            code = code == null ? "" : code;
        }
    }

    /** A read-only view of one unit, including its current sub-bucket or terminal closure. */
    public record UnitView(String unitId, String key, String worldId, String domainId, Seat seat,
                           Bucket bucket, Outcome outcome, String code, double wallMs, double cpuMs) {

        public UnitView {
            code = code == null ? "" : code;
        }
    }

    /** A read-only snapshot of the whole account, in offer order. */
    public record Snapshot(long offered, long seated, long pending, long closed,
                           Map<Bucket, Long> pendingByBucket, long done, long cancelledNoEffect,
                           long fault, long partialFault, long rejectedBeforeEffect,
                           double wallMs, double cpuMs, boolean settled, List<UnitView> units) {

        public Snapshot {
            pendingByBucket = immutableBuckets(pendingByBucket);
            units = List.copyOf(units == null ? List.of() : units);
        }
    }

    /** The answer of the conservation check: the cohort equation and its sub-bucket decomposition. */
    public record Conservation(boolean balanced, long offered, long seated, long pending, long closed,
                               Map<Bucket, Long> pendingByBucket, long done, long cancelledNoEffect,
                               long fault, long partialFault, long rejectedBeforeEffect,
                               boolean bucketsExclusive, boolean seatsConsistent, String note) {

        public Conservation {
            pendingByBucket = immutableBuckets(pendingByBucket);
            note = note == null ? "" : note;
        }

        /** Whether every counted unit is either pending in exactly one bucket or closed once. */
        public boolean ok() {
            return balanced;
        }
    }

    /** Composite lookup key avoiding per-tick String formatting and hashing for ordinal intake units. */
    private static final class OrdinalKey {
        private final String key;
        private final long ordinal;
        private final int hash;

        private OrdinalKey(String key, long ordinal) {
            this.key = key;
            this.ordinal = ordinal;
            this.hash = key.hashCode() * 31 + (int) (ordinal ^ (ordinal >>> 32));
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            return other instanceof OrdinalKey that && this.hash == that.hash
                && this.ordinal == that.ordinal && this.key.equals(that.key);
        }
    }

    private static final class Entry {

        private Unit unit;
        private final String lazyKey;
        private final long lazyOrdinal;
        private final String lazyWorldId;
        private final String lazyDomainId;
        private final long sequence;
        private Seat seat;
        private Bucket bucket = Bucket.NOT_READY;
        private Closure closure;
        private double wallMs;
        private double cpuMs;

        private Entry(Unit unit, long sequence) {
            this.unit = unit;
            this.lazyKey = null;
            this.lazyOrdinal = 0L;
            this.lazyWorldId = null;
            this.lazyDomainId = null;
            this.sequence = sequence;
        }

        private Entry(String key, long ordinal, String worldId, String domainId, long sequence) {
            this.lazyKey = key;
            this.lazyOrdinal = ordinal;
            this.lazyWorldId = worldId;
            this.lazyDomainId = domainId;
            this.sequence = sequence;
        }

        private Unit unit() {
            Unit resolved = unit;
            if (resolved == null) {
                resolved = new Unit(unitId(lazyKey, lazyOrdinal), lazyKey, lazyWorldId, lazyDomainId);
                unit = resolved;
            }
            return resolved;
        }
    }

    /** Compact array-backed slab for strictly-sorted ordinal intake batches, avoiding per-entry
     * map hashing and lazy Entry allocation unless individually queried or snapshotted. */
    private static final class SortedBatch {
        private final String[] keys;
        private final long commonOrdinal;
        private final long[] ordinals;
        private final long minOrdinal;
        private final long maxOrdinal;
        private final String commonWorldId;
        private final String[] worldIds;
        private final String commonDomainId;
        private final String[] domainIds;
        private final long baseSequence;
        private final int admittedCount;
        private final String rejectCode;
        private final boolean monotoneOverPrior;
        private Entry[] materialized;

        private SortedBatch(String[] keys, long commonOrdinal, long[] ordinals, long minOrdinal,
                            long maxOrdinal, String commonWorldId, String[] worldIds,
                            String commonDomainId, String[] domainIds, long baseSequence,
                            int admittedCount, String rejectCode, boolean monotoneOverPrior) {
            this.keys = keys;
            this.commonOrdinal = commonOrdinal;
            this.ordinals = ordinals;
            this.minOrdinal = minOrdinal;
            this.maxOrdinal = maxOrdinal;
            this.commonWorldId = commonWorldId;
            this.worldIds = worldIds;
            this.commonDomainId = commonDomainId;
            this.domainIds = domainIds;
            this.baseSequence = baseSequence;
            this.admittedCount = admittedCount;
            this.rejectCode = rejectCode;
            this.monotoneOverPrior = monotoneOverPrior;
        }

        private long ordinalAt(int idx) {
            return ordinals == null ? commonOrdinal : ordinals[idx];
        }

        private boolean overlapsSorted(String[] otherKeys, long otherCommonOrd, long[] otherOrds,
                                       long otherMinOrd, long otherMaxOrd) {
            if (otherMaxOrd < minOrdinal || otherMinOrd > maxOrdinal) {
                return false;
            }
            int n = keys.length;
            int m = otherKeys.length;
            if (n == 0 || m == 0
                || keys[n - 1].compareTo(otherKeys[0]) < 0
                || otherKeys[m - 1].compareTo(keys[0]) < 0) {
                return false;
            }
            int i = 0;
            int j = 0;
            while (i < n && j < m) {
                String k1 = keys[i];
                String k2 = otherKeys[j];
                int cmp = k1 == k2 ? 0 : k1.compareTo(k2);
                if (cmp < 0) {
                    i++;
                } else if (cmp > 0) {
                    j++;
                } else {
                    long o1 = ordinals == null ? commonOrdinal : ordinals[i];
                    long o2 = otherOrds == null ? otherCommonOrd : otherOrds[j];
                    if (o1 == o2) {
                        return true;
                    }
                    i++;
                    j++;
                }
            }
            return false;
        }

        private int size() {
            return keys.length;
        }

        private int findIndex(String key, long ordinal) {
            if (ordinal < minOrdinal || ordinal > maxOrdinal || keys.length == 0) {
                return -1;
            }
            if (key.compareTo(keys[0]) < 0 || key.compareTo(keys[keys.length - 1]) > 0) {
                return -1;
            }
            int lo = 0;
            int hi = keys.length - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                int cmp = keys[mid].compareTo(key);
                if (cmp < 0) {
                    lo = mid + 1;
                } else if (cmp > 0) {
                    hi = mid - 1;
                } else {
                    long ord = ordinals == null ? commonOrdinal : ordinals[mid];
                    return ord == ordinal ? mid : -1;
                }
            }
            return -1;
        }

        private Entry entryAt(int idx) {
            Entry[] arr = materialized;
            if (arr == null) {
                arr = new Entry[keys.length];
                materialized = arr;
            }
            Entry e = arr[idx];
            if (e == null) {
                long ord = ordinals == null ? commonOrdinal : ordinals[idx];
                String wid = worldIds == null ? commonWorldId : worldIds[idx];
                String did = domainIds == null ? commonDomainId : domainIds[idx];
                e = new Entry(keys[idx], ord, wid, did, baseSequence + idx);
                if (idx >= admittedCount) {
                    e.closure = new Closure(Outcome.REJECTED_BEFORE_EFFECT, rejectCode);
                    e.bucket = null;
                }
                arr[idx] = e;
            }
            return e;
        }

        private void appendAll(List<Entry> out) {
            for (int i = 0, n = keys.length; i < n; i++) {
                out.add(entryAt(i));
            }
        }

        private long countSeated() {
            Entry[] arr = materialized;
            if (arr == null) {
                return 0L;
            }
            long count = 0L;
            for (Entry e : arr) {
                if (e != null && e.seat != null) {
                    count++;
                }
            }
            return count;
        }

        private long countClosed() {
            Entry[] arr = materialized;
            if (arr == null) {
                return keys.length - admittedCount;
            }
            long count = 0L;
            for (int i = 0, n = keys.length; i < n; i++) {
                Entry e = arr[i];
                if (e == null) {
                    if (i >= admittedCount) {
                        count++;
                    }
                } else if (e.closure != null) {
                    count++;
                }
            }
            return count;
        }

        private long countPending(Bucket bucket) {
            Entry[] arr = materialized;
            if (arr == null) {
                return bucket == Bucket.NOT_READY ? admittedCount : 0L;
            }
            long count = 0L;
            for (int i = 0, n = keys.length; i < n; i++) {
                Entry e = arr[i];
                if (e == null) {
                    if (i < admittedCount && bucket == Bucket.NOT_READY) {
                        count++;
                    }
                } else if (e.closure == null && e.bucket == bucket) {
                    count++;
                }
            }
            return count;
        }

        private long countClosedOutcome(Outcome outcome) {
            Entry[] arr = materialized;
            if (arr == null) {
                return outcome == Outcome.REJECTED_BEFORE_EFFECT ? (keys.length - admittedCount) : 0L;
            }
            long count = 0L;
            for (int i = 0, n = keys.length; i < n; i++) {
                Entry e = arr[i];
                if (e == null) {
                    if (i >= admittedCount && outcome == Outcome.REJECTED_BEFORE_EFFECT) {
                        count++;
                    }
                } else if (e.closure != null && e.closure.outcome() == outcome) {
                    count++;
                }
            }
            return count;
        }
    }

    /** The running ledger is bounded by a two-generation table: once the active generation reaches
     * {@link #GEN_CAP}, it rolls to {@link #previousGen} in O(1) without per-entry eviction shifts. */
    private static final int GEN_CAP = 16384;
    private static final int BLOOM_WORDS = 2048;
    private static final int BLOOM_MASK = BLOOM_WORDS - 1;
    private it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap<Object, Entry> currentGen =
        new it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap<>(64, 0.5f);
    private it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap<Object, Entry> previousGen;
    private ArrayList<SortedBatch> currentSlabs;
    private ArrayList<SortedBatch> prevSlabs;
    private int currentSlabCount;
    private int prevSlabCount;
    private int currentOrdinalMapCount;
    private int prevOrdinalMapCount;
    private long currentMapMaxOrdinal = Long.MIN_VALUE;
    private long prevMapMaxOrdinal = Long.MIN_VALUE;
    private long[] currentBloom = new long[BLOOM_WORDS];
    private long[] prevBloom;
    private long currentMaxOrdinal = Long.MIN_VALUE;
    private boolean currentHasNonOrdinal;
    private long prevMaxOrdinal = Long.MIN_VALUE;
    private boolean prevHasNonOrdinal;
    private long sequence;
    private long unitsOffered;
    /** Open units of this window; the settled answer is this counter, not a scan of the map. */
    private int openUnits;
    private boolean settled;

    private static void bloomMark(long[] bloom, int hash) {
        int h1 = hash ^ (hash >>> 16);
        int h2 = hash * 0x9E3779B9;
        bloom[(h1 >>> 6) & BLOOM_MASK] |= (1L << h1);
        bloom[(h2 >>> 6) & BLOOM_MASK] |= (1L << h2);
    }

    private static boolean bloomMightContain(long[] bloom, int hash) {
        int h1 = hash ^ (hash >>> 16);
        if ((bloom[(h1 >>> 6) & BLOOM_MASK] & (1L << h1)) == 0L) {
            return false;
        }
        int h2 = hash * 0x9E3779B9;
        return (bloom[(h2 >>> 6) & BLOOM_MASK] & (1L << h2)) != 0L;
    }

    private int currentTotalSize() {
        return currentGen.size() + currentSlabCount;
    }

    private int unitCount() {
        return currentGen.size() + currentSlabCount
            + (previousGen == null ? 0 : previousGen.size()) + prevSlabCount;
    }

    private void rotateGeneration() {
        previousGen = currentGen;
        prevSlabs = currentSlabs;
        prevSlabCount = currentSlabCount;
        prevOrdinalMapCount = currentOrdinalMapCount;
        prevMapMaxOrdinal = currentMapMaxOrdinal;
        prevBloom = currentBloom;
        prevMaxOrdinal = currentMaxOrdinal;
        prevHasNonOrdinal = currentHasNonOrdinal;
        currentGen = new it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap<>(64, 0.5f);
        currentSlabs = null;
        currentSlabCount = 0;
        currentOrdinalMapCount = 0;
        currentMapMaxOrdinal = Long.MIN_VALUE;
        currentBloom = new long[BLOOM_WORDS];
        currentMaxOrdinal = Long.MIN_VALUE;
        currentHasNonOrdinal = false;
    }

    private void rotateIfFull() {
        if (currentTotalSize() >= GEN_CAP) {
            rotateGeneration();
        }
    }

    private SortedBatch latestBatchSlabForWorld(String worldId) {
        if (currentSlabs != null) {
            for (int i = currentSlabs.size() - 1; i >= 0; i--) {
                SortedBatch b = currentSlabs.get(i);
                if (worldId == null || worldId.equals(b.commonWorldId)) {
                    return b;
                }
            }
        }
        if (prevSlabs != null) {
            for (int i = prevSlabs.size() - 1; i >= 0; i--) {
                SortedBatch b = prevSlabs.get(i);
                if (worldId == null || worldId.equals(b.commonWorldId)) {
                    return b;
                }
            }
        }
        return latestBatchSlab();
    }

    private SortedBatch latestBatchSlab() {
        if (currentSlabs != null && !currentSlabs.isEmpty()) {
            return currentSlabs.get(currentSlabs.size() - 1);
        }
        if (prevSlabs != null && !prevSlabs.isEmpty()) {
            return prevSlabs.get(prevSlabs.size() - 1);
        }
        return null;
    }

    private static boolean overlapsAnySlab(ArrayList<SortedBatch> slabs, String[] keys,
                                           long commonOrd, long[] ords, long minOrd, long maxOrd) {
        if (slabs == null) {
            return false;
        }
        for (int i = 0, n = slabs.size(); i < n; i++) {
            if (slabs.get(i).overlapsSorted(keys, commonOrd, ords, minOrd, maxOrd)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsInSlabs(ArrayList<SortedBatch> slabs, String key, long ordinal) {
        if (slabs == null) {
            return false;
        }
        for (int i = 0, n = slabs.size(); i < n; i++) {
            if (slabs.get(i).findIndex(key, ordinal) >= 0) {
                return true;
            }
        }
        return false;
    }

    private static Entry findInSlabs(ArrayList<SortedBatch> slabs, String key, long ordinal) {
        if (slabs == null) {
            return null;
        }
        for (int i = 0, n = slabs.size(); i < n; i++) {
            SortedBatch batch = slabs.get(i);
            int idx = batch.findIndex(key, ordinal);
            if (idx >= 0) {
                return batch.entryAt(idx);
            }
        }
        return null;
    }

    private List<Entry> orderedEntries() {
        List<Entry> all = new ArrayList<>(unitCount());
        if (previousGen != null) {
            all.addAll(previousGen.values());
        }
        if (prevSlabs != null) {
            for (int i = 0, n = prevSlabs.size(); i < n; i++) {
                prevSlabs.get(i).appendAll(all);
            }
        }
        all.addAll(currentGen.values());
        if (currentSlabs != null) {
            for (int i = 0, n = currentSlabs.size(); i < n; i++) {
                currentSlabs.get(i).appendAll(all);
            }
        }
        all.sort(java.util.Comparator.comparingLong(e -> e.sequence));
        return all;
    }

    /** Offers one unit. Returns true only when this call registered a new identity. */
    public synchronized boolean offer(Unit unit) {
        if (unit == null || unit.unitId().isEmpty()) {
            return false;
        }
        if (entry(unit.unitId()) != null) {
            return false;
        }
        Entry fresh = new Entry(unit, sequence);
        currentGen.put(unit.unitId(), fresh);
        bloomMark(currentBloom, unit.unitId().hashCode());
        currentHasNonOrdinal = true;
        rotateIfFull();
        sequence++;
        unitsOffered++;
        openUnits++;
        settled = false;
        return true;
    }

    /** Offers one unit by its identity fields; null fields are normalized to empty strings. */
    public synchronized boolean offer(String unitId, String key, String worldId, String domainId) {
        return offer(new Unit(unitId, key, worldId, domainId));
    }

    /** Offers a batch of declarations under one lock acquisition, closing any excess units that
     * exceed the caller's remaining capacity as REJECTED_BEFORE_EFFECT. Returns how many were admitted. */
    public synchronized int offerIntakeBatch(List<JobDeclaration> declarations, int remainingCapacity,
                                             String rejectCode) {
        int declCount = declarations.size();
        if (declCount == 0) {
            return 0;
        }
        if (currentTotalSize() + declCount > GEN_CAP && currentTotalSize() > 0) {
            // Rotate proactively so the incoming batch fits cleanly in one generation without mid-batch allocation.
            rotateGeneration();
        }
        if (declCount >= 8) {
            boolean mapsClean = currentOrdinalMapCount == 0 && prevOrdinalMapCount == 0;
            JobDeclaration firstDecl = declarations.get(0);
            String firstWorld = firstDecl == null ? null : firstDecl.worldId();
            SortedBatch latestSlab = mapsClean ? latestBatchSlabForWorld(firstWorld) : null;
            boolean tryMonotone = latestSlab != null && latestSlab.monotoneOverPrior
                && latestSlab.keys.length == declCount;
            String[] keys = new String[declCount];
            long commonOrdinal = 0L;
            long[] ordinals = null;
            long minOrd = Long.MAX_VALUE;
            long maxOrd = Long.MIN_VALUE;
            String commonWorld = null;
            String[] worlds = null;
            String commonDomain = null;
            String[] domains = null;
            String prevKey = null;
            boolean slabOk = true;
            for (int i = 0; i < declCount; i++) {
                JobDeclaration d = declarations.get(i);
                if (d == null) {
                    throw new IllegalArgumentException("an intake takes declarations");
                }
                long ord = d.logicalUpdateOrdinal();
                String key = d.key();
                if (ord <= 0L || key == null || key.isEmpty()) {
                    slabOk = false;
                    break;
                }
                if (tryMonotone) {
                    String priorKey = latestSlab.keys[i];
                    if ((key == priorKey || key.equals(priorKey)) && ord > latestSlab.ordinalAt(i)) {
                        keys[i] = priorKey;
                    } else {
                        tryMonotone = false;
                        if (prevKey != null && prevKey.compareTo(key) >= 0) {
                            slabOk = false;
                            break;
                        }
                        keys[i] = key;
                    }
                } else {
                    if (prevKey != null && prevKey.compareTo(key) >= 0) {
                        slabOk = false;
                        break;
                    }
                    keys[i] = key;
                }
                prevKey = keys[i];
                if (ord < minOrd) minOrd = ord;
                if (ord > maxOrd) maxOrd = ord;
                String wid = d.worldId();
                String did = d.domainId();
                if (i == 0) {
                    commonOrdinal = ord;
                    commonWorld = wid;
                    commonDomain = did;
                } else {
                    if (ordinals != null) {
                        ordinals[i] = ord;
                    } else if (ord != commonOrdinal) {
                        ordinals = new long[declCount];
                        java.util.Arrays.fill(ordinals, 0, i, commonOrdinal);
                        ordinals[i] = ord;
                    }
                    if (worlds != null) {
                        worlds[i] = wid;
                    } else if (wid != commonWorld && !java.util.Objects.equals(commonWorld, wid)) {
                        worlds = new String[declCount];
                        java.util.Arrays.fill(worlds, 0, i, commonWorld);
                        worlds[i] = wid;
                    }
                    if (domains != null) {
                        domains[i] = did;
                    } else if (did != commonDomain && !java.util.Objects.equals(commonDomain, did)) {
                        domains = new String[declCount];
                        java.util.Arrays.fill(domains, 0, i, commonDomain);
                        domains[i] = did;
                    }
                }
            }
            if (slabOk && !tryMonotone) {
                if (overlapsAnySlab(currentSlabs, keys, commonOrdinal, ordinals, minOrd, maxOrd)
                    || overlapsAnySlab(prevSlabs, keys, commonOrdinal, ordinals, minOrd, maxOrd)) {
                    slabOk = false;
                } else if (!mapsClean) {
                    boolean checkCur = currentOrdinalMapCount > 0 && minOrd <= currentMapMaxOrdinal;
                    boolean checkPrev = prevOrdinalMapCount > 0 && previousGen != null
                        && minOrd <= prevMapMaxOrdinal;
                    if (checkCur || checkPrev) {
                        for (int i = 0; i < declCount; i++) {
                            long ord = ordinals == null ? commonOrdinal : ordinals[i];
                            OrdinalKey ok = new OrdinalKey(keys[i], ord);
                            int h = ok.hashCode();
                            if ((checkCur && ord <= currentMapMaxOrdinal
                                    && bloomMightContain(currentBloom, h)
                                    && currentGen.containsKey(ok))
                                || (checkPrev && ord <= prevMapMaxOrdinal
                                    && (prevBloom == null || bloomMightContain(prevBloom, h))
                                    && previousGen.containsKey(ok))) {
                                slabOk = false;
                                break;
                            }
                        }
                    }
                }
            }
            if (slabOk) {
                boolean isMonotone = mapsClean
                    && (tryMonotone || (currentSlabs == null && prevSlabs == null));
                int admitted = Math.min(declCount, Math.max(0, remainingCapacity));
                SortedBatch batch = new SortedBatch(keys, commonOrdinal, ordinals, minOrd, maxOrd,
                    commonWorld, worlds, commonDomain, domains, sequence, admitted, rejectCode,
                    isMonotone);
                if (currentSlabs == null) {
                    currentSlabs = new ArrayList<>(4);
                }
                currentSlabs.add(batch);
                currentSlabCount += declCount;
                if (maxOrd > currentMaxOrdinal) {
                    currentMaxOrdinal = maxOrd;
                }
                sequence += declCount;
                unitsOffered += declCount;
                openUnits += admitted;
                if (admitted > 0) {
                    settled = false;
                } else if (openUnits == 0) {
                    settled = true;
                }
                rotateIfFull();
                return admitted;
            }
        }
        int admitted = 0;
        if (declCount > 32) {
            currentGen.ensureCapacity(currentGen.size() + declCount);
        }
        long startPrevMax = prevMaxOrdinal;
        boolean hasPrev = previousGen != null || prevSlabs != null;
        for (int i = 0; i < declCount; i++) {
            JobDeclaration declaration = declarations.get(i);
            if (declaration == null) {
                throw new IllegalArgumentException("an intake takes declarations");
            }
            long ordinal = declaration.logicalUpdateOrdinal();
            String key = declaration.key();
            if (key != null && !key.isEmpty()) {
                Object mapKey = ordinal > 0L ? new OrdinalKey(key, ordinal) : key;
                int keyHash = mapKey.hashCode();
                boolean existsInPrev = hasPrev
                    && (ordinal <= 0L ? prevHasNonOrdinal : ordinal <= startPrevMax)
                    && ((previousGen != null
                            && (prevBloom == null || bloomMightContain(prevBloom, keyHash))
                            && previousGen.containsKey(mapKey))
                        || (ordinal > 0L && containsInSlabs(prevSlabs, key, ordinal)));
                boolean existsInCurrentSlab = !existsInPrev && ordinal > 0L
                    && containsInSlabs(currentSlabs, key, ordinal);
                if (!existsInPrev && !existsInCurrentSlab) {
                    Entry fresh = ordinal > 0L
                        ? new Entry(key, ordinal, declaration.worldId(), declaration.domainId(), sequence)
                        : new Entry(new Unit(key, key, declaration.worldId(), declaration.domainId()), sequence);
                    if (currentGen.putIfAbsent(mapKey, fresh) == null) {
                        bloomMark(currentBloom, keyHash);
                        if (ordinal > 0L) {
                            currentOrdinalMapCount++;
                            if (ordinal > currentMapMaxOrdinal) {
                                currentMapMaxOrdinal = ordinal;
                            }
                            if (ordinal > currentMaxOrdinal) {
                                currentMaxOrdinal = ordinal;
                            }
                        } else {
                            currentHasNonOrdinal = true;
                        }
                        rotateIfFull();
                        sequence++;
                        unitsOffered++;
                        openUnits++;
                        settled = false;
                        if (admitted >= remainingCapacity) {
                            fresh.closure = new Closure(Outcome.REJECTED_BEFORE_EFFECT, rejectCode);
                            fresh.bucket = null;
                            openUnits--;
                            if (openUnits == 0) {
                                settled = true;
                            }
                            continue;
                        }
                    } else if (admitted >= remainingCapacity) {
                        continue;
                    }
                } else if (admitted >= remainingCapacity) {
                    continue;
                }
            } else if (admitted >= remainingCapacity) {
                continue;
            }
            admitted++;
        }
        return admitted;
    }

    /** Opaque direct reference to a registered ledger entry, avoiding repeated map lookups. */
    public static final class Handle {
        private final Entry entry;

        private Handle(Entry entry) {
            this.entry = entry;
        }
    }

    /** Offers one unit, seats it, and marks it READY in a single lock acquisition. */
    public synchronized Handle offerSeatedReady(Unit unit, long planSequence, long tickIndex,
                                                int position) {
        if (unit == null || unit.unitId().isEmpty()) {
            return null;
        }
        Entry entry = entry(unit.unitId());
        if (entry == null) {
            rotateIfFull();
            entry = new Entry(unit, sequence++);
            currentGen.put(unit.unitId(), entry);
            bloomMark(currentBloom, unit.unitId().hashCode());
            currentHasNonOrdinal = true;
            unitsOffered++;
            openUnits++;
            settled = false;
        }
        if (entry.closure != null) {
            return null;
        }
        Seat seat = new Seat(planSequence, tickIndex, position);
        if (entry.seat == null) {
            entry.seat = seat;
        } else if (!entry.seat.equals(seat)) {
            return null;
        }
        entry.bucket = Bucket.READY;
        return new Handle(entry);
    }

    /** Moves the unit referenced by a direct handle to RUNNING without a map lookup. */
    public synchronized boolean markRunning(Handle handle) {
        if (handle == null || handle.entry.closure != null) {
            return false;
        }
        handle.entry.bucket = Bucket.RUNNING;
        return true;
    }

    /** Meters, closes (unless parked in WAIT_RESULT), and settles a unit in one lock pass. */
    public synchronized boolean finishSingle(Handle handle, double wallMs, double cpuMs,
                                             boolean hasFailure, Outcome outcome, String code) {
        if (handle == null) {
            return false;
        }
        Entry entry = handle.entry;
        entry.wallMs += nonNegative(wallMs);
        entry.cpuMs += nonNegative(cpuMs);
        if (!hasFailure && entry.bucket == Bucket.WAIT_RESULT) {
            return false;
        }
        if (entry.closure != null || outcome == null) {
            return false;
        }
        entry.closure = new Closure(outcome, code);
        entry.bucket = null;
        openUnits--;
        settled = allClosed();
        return true;
    }

    /** Offers one unit and seats it in one ledger pass. A new identity is registered; an existing
     * open one keeps its unit and takes the seat only when it is the same one. */
    public synchronized boolean offerSeated(Unit unit, long planSequence, long tickIndex,
                                            int position) {
        if (unit == null || unit.unitId().isEmpty()) {
            return false;
        }
        Entry entry = entry(unit.unitId());
        if (entry == null) {
            rotateIfFull();
            entry = new Entry(unit, sequence++);
            currentGen.put(unit.unitId(), entry);
            bloomMark(currentBloom, unit.unitId().hashCode());
            currentHasNonOrdinal = true;
            unitsOffered++;
            openUnits++;
            settled = false;
        }
        if (entry.closure != null) {
            return false;
        }
        Seat seat = new Seat(planSequence, tickIndex, position);
        if (entry.seat != null) {
            return entry.seat.equals(seat);
        }
        entry.seat = seat;
        return true;
    }

    /** The offered unit of one identity, or null when none was offered. */
    public synchronized Unit unit(String unitId) {
        Entry entry = entry(unitId);
        return entry == null ? null : entry.unit();
    }

    /** Number of units offered in this window. */
    public synchronized long offered() {
        return unitsOffered;
    }

    /** Number of units that received a seat. */
    public synchronized long seated() {
        long count = 0L;
        if (previousGen != null) {
            for (Entry entry : previousGen.values()) {
                if (entry.seat != null) {
                    count++;
                }
            }
        }
        if (prevSlabs != null) {
            for (int i = 0, n = prevSlabs.size(); i < n; i++) {
                count += prevSlabs.get(i).countSeated();
            }
        }
        for (Entry entry : currentGen.values()) {
            if (entry.seat != null) {
                count++;
            }
        }
        if (currentSlabs != null) {
            for (int i = 0, n = currentSlabs.size(); i < n; i++) {
                count += currentSlabs.get(i).countSeated();
            }
        }
        return count;
    }

    /** Number of units that reached a terminal closure. */
    public synchronized long closed() {
        long count = 0L;
        if (previousGen != null) {
            for (Entry entry : previousGen.values()) {
                if (entry.closure != null) {
                    count++;
                }
            }
        }
        if (prevSlabs != null) {
            for (int i = 0, n = prevSlabs.size(); i < n; i++) {
                count += prevSlabs.get(i).countClosed();
            }
        }
        for (Entry entry : currentGen.values()) {
            if (entry.closure != null) {
                count++;
            }
        }
        if (currentSlabs != null) {
            for (int i = 0, n = currentSlabs.size(); i < n; i++) {
                count += currentSlabs.get(i).countClosed();
            }
        }
        return count;
    }

    /** Number of open units: every offered unit that has not closed. */
    public synchronized long pending() {
        return unitCount() - closed();
    }

    /** Every offered unit, in offer order. */
    public synchronized Map<String, Unit> offeredUnits() {
        Map<String, Unit> copy = new LinkedHashMap<>();
        for (Entry entry : orderedEntries()) {
            Unit u = entry.unit();
            copy.put(u.unitId(), u);
        }
        return Collections.unmodifiableMap(copy);
    }

    /** Every seat, in offer order. */
    public synchronized Map<String, Seat> seats() {
        Map<String, Seat> copy = new LinkedHashMap<>();
        for (Entry entry : orderedEntries()) {
            if (entry.seat != null) {
                copy.put(entry.unit().unitId(), entry.seat);
            }
        }
        return Collections.unmodifiableMap(copy);
    }

    /** Every terminal closure, in offer order. */
    public synchronized Map<String, Closure> closures() {
        Map<String, Closure> copy = new LinkedHashMap<>();
        for (Entry entry : orderedEntries()) {
            if (entry.closure != null) {
                copy.put(entry.unit().unitId(), entry.closure);
            }
        }
        return Collections.unmodifiableMap(copy);
    }

    /** The seat of one unit, or null when it was not seated or is unknown. */
    public synchronized Seat seat(String unitId) {
        Entry entry = entry(unitId);
        return entry == null ? null : entry.seat;
    }

    /** The terminal closure of one unit, or null while it is open or unknown. */
    public synchronized Closure closure(String unitId) {
        Entry entry = entry(unitId);
        return entry == null ? null : entry.closure;
    }

    /** The current pending sub-bucket of one unit, or null when it is closed or unknown. */
    public synchronized Bucket bucket(String unitId) {
        Entry entry = entry(unitId);
        return entry == null ? null : entry.bucket;
    }

    /** Seats one open unit. A repeated identical seat is accepted; a different seat is refused. */
    public synchronized boolean seat(String unitId, long planSequence, long tickIndex, int position) {
        return seat(unitId, new Seat(planSequence, tickIndex, position));
    }

    /** Seats one open unit at an existing seat value. */
    public synchronized boolean seat(String unitId, Seat seat) {
        if (unitId == null || seat == null) {
            return false;
        }
        Entry entry = entry(unitId);
        if (entry == null || entry.closure != null) {
            return false;
        }
        if (entry.seat != null) {
            return entry.seat.equals(seat);
        }
        entry.seat = seat;
        return true;
    }

    /** Moves one open unit to a pending sub-bucket; a different bucket replaces the old one. */
    public synchronized boolean bucket(String unitId, Bucket bucket) {
        if (unitId == null || bucket == null) {
            return false;
        }
        Entry entry = entry(unitId);
        if (entry == null || entry.closure != null) {
            return false;
        }
        entry.bucket = bucket;
        return true;
    }

    /** Moves one open unit to the not-ready sub-bucket. */
    public synchronized boolean markNotReady(String unitId) {
        return bucket(unitId, Bucket.NOT_READY);
    }

    /** Moves one open unit to the ready sub-bucket. */
    public synchronized boolean markReady(String unitId) {
        return bucket(unitId, Bucket.READY);
    }

    /** Moves one open unit to the running sub-bucket. */
    public synchronized boolean markRunning(String unitId) {
        return bucket(unitId, Bucket.RUNNING);
    }

    /** Moves one open unit to the wait-result sub-bucket. */
    public synchronized boolean markWaitResult(String unitId) {
        return bucket(unitId, Bucket.WAIT_RESULT);
    }

    /** Moves one open unit to the publish-pending sub-bucket. */
    public synchronized boolean markPublishPending(String unitId) {
        return bucket(unitId, Bucket.PUBLISH_PENDING);
    }

    /** Closes one open unit with its outcome and code. The first closure is final. */
    public synchronized boolean close(String unitId, Outcome outcome, String code) {
        if (unitId == null || outcome == null) {
            return false;
        }
        Entry entry = entry(unitId);
        if (entry == null || entry.closure != null) {
            return false;
        }
        entry.closure = new Closure(outcome, code);
        entry.bucket = null;
        openUnits--;
        settled = allClosed();
        return true;
    }

    /** Closes one open unit with an empty code. */
    public synchronized boolean close(String unitId, Outcome outcome) {
        return close(unitId, outcome, "");
    }

    /** Adds measured wall and cpu milliseconds to one unit; negative or non-finite values add zero. */
    public synchronized boolean meter(String unitId, double wallMs, double cpuMs) {
        Entry entry = entry(unitId);
        if (entry == null) {
            return false;
        }
        entry.wallMs += nonNegative(wallMs);
        entry.cpuMs += nonNegative(cpuMs);
        return true;
    }

    /** The accumulated wall milliseconds of one unit, or zero when unknown. */
    public synchronized double wallMs(String unitId) {
        Entry entry = entry(unitId);
        return entry == null ? 0.0 : entry.wallMs;
    }

    /** The accumulated cpu milliseconds of one unit, or zero when unknown. */
    public synchronized double cpuMs(String unitId) {
        Entry entry = entry(unitId);
        return entry == null ? 0.0 : entry.cpuMs;
    }

    /** Number of open units in one pending sub-bucket. */
    public synchronized long pendingCount(Bucket bucket) {
        if (bucket == null) {
            return 0L;
        }
        long count = 0L;
        if (previousGen != null) {
            for (Entry entry : previousGen.values()) {
                if (entry.closure == null && entry.bucket == bucket) {
                    count++;
                }
            }
        }
        if (prevSlabs != null) {
            for (int i = 0, n = prevSlabs.size(); i < n; i++) {
                count += prevSlabs.get(i).countPending(bucket);
            }
        }
        for (Entry entry : currentGen.values()) {
            if (entry.closure == null && entry.bucket == bucket) {
                count++;
            }
        }
        if (currentSlabs != null) {
            for (int i = 0, n = currentSlabs.size(); i < n; i++) {
                count += currentSlabs.get(i).countPending(bucket);
            }
        }
        return count;
    }

    /** Number of units closed with one outcome. */
    public synchronized long closedCount(Outcome outcome) {
        if (outcome == null) {
            return 0L;
        }
        long count = 0L;
        if (previousGen != null) {
            for (Entry entry : previousGen.values()) {
                if (entry.closure != null && entry.closure.outcome() == outcome) {
                    count++;
                }
            }
        }
        if (prevSlabs != null) {
            for (int i = 0, n = prevSlabs.size(); i < n; i++) {
                count += prevSlabs.get(i).countClosedOutcome(outcome);
            }
        }
        for (Entry entry : currentGen.values()) {
            if (entry.closure != null && entry.closure.outcome() == outcome) {
                count++;
            }
        }
        if (currentSlabs != null) {
            for (int i = 0, n = currentSlabs.size(); i < n; i++) {
                count += currentSlabs.get(i).countClosedOutcome(outcome);
            }
        }
        return count;
    }

    /** Marks the account settled when every offered unit is closed; returns whether it is settled. */
    public synchronized boolean settle() {
        settled = allClosed();
        return settled;
    }

    /** Whether every offered unit has reached a terminal closure. An empty account is settled. */
    public synchronized boolean settled() {
        return settled;
    }

    /** The conservation equation of the current account state. */
    public synchronized Conservation conservation() {
        long seated = 0L;
        long pending = 0L;
        long closed = 0L;
        long done = 0L;
        long cancelled = 0L;
        long fault = 0L;
        long partial = 0L;
        long rejected = 0L;
        boolean exclusive = true;
        boolean seatsConsistent = true;
        EnumMap<Bucket, Long> buckets = emptyBuckets();
        List<Entry> all = orderedEntries();
        for (Entry entry : all) {
            if (entry.seat != null) {
                seated++;
                if (entry.seat.planSequence() < 0L || entry.seat.tickIndex() < 0L
                    || entry.seat.position() < 0) {
                    seatsConsistent = false;
                }
            }
            if (entry.closure == null) {
                pending++;
                if (entry.bucket == null) {
                    exclusive = false;
                } else {
                    buckets.merge(entry.bucket, 1L, Long::sum);
                }
                continue;
            }
            closed++;
            if (entry.bucket != null) {
                exclusive = false;
            }
            switch (entry.closure.outcome()) {
                case DONE -> done++;
                case CANCELLED_NO_EFFECT -> cancelled++;
                case FAULT -> fault++;
                case PARTIAL_FAULT -> partial++;
                case REJECTED_BEFORE_EFFECT -> rejected++;
                default -> exclusive = false;
            }
        }
        long bucketed = 0L;
        for (long value : buckets.values()) {
            bucketed += value;
        }
        int total = all.size();
        boolean balanced = pending + closed == total
            && bucketed == pending
            && done + cancelled + fault + partial + rejected == closed
            && exclusive
            && seatsConsistent;
        return new Conservation(balanced, total, seated, pending, closed, buckets, done,
            cancelled, fault, partial, rejected, exclusive, seatsConsistent,
            balanced ? "" : "the pending sub-buckets do not add up to the open units");
    }

    /** Copies the current account into a read-only snapshot. */
    public synchronized Snapshot snapshot() {
        long seated = 0L;
        long closed = 0L;
        long done = 0L;
        long cancelled = 0L;
        long fault = 0L;
        long partial = 0L;
        long rejected = 0L;
        double wall = 0.0;
        double cpu = 0.0;
        EnumMap<Bucket, Long> buckets = emptyBuckets();
        List<Entry> all = orderedEntries();
        List<UnitView> views = new ArrayList<>(all.size());
        for (Entry entry : all) {
            if (entry.seat != null) {
                seated++;
            }
            if (entry.closure == null) {
                buckets.merge(entry.bucket, 1L, Long::sum);
            } else {
                closed++;
                switch (entry.closure.outcome()) {
                    case DONE -> done++;
                    case CANCELLED_NO_EFFECT -> cancelled++;
                    case FAULT -> fault++;
                    case PARTIAL_FAULT -> partial++;
                    case REJECTED_BEFORE_EFFECT -> rejected++;
                }
            }
            wall += entry.wallMs;
            cpu += entry.cpuMs;
            Unit u = entry.unit();
            views.add(new UnitView(u.unitId(), u.key(), u.worldId(),
                u.domainId(), entry.seat, entry.bucket,
                entry.closure == null ? null : entry.closure.outcome(),
                entry.closure == null ? "" : entry.closure.code(), entry.wallMs, entry.cpuMs));
        }
        int total = all.size();
        return new Snapshot(total, seated, total - closed, closed, buckets, done,
            cancelled, fault, partial, rejected, wall, cpu, settled, views);
    }

    /** Rebuilds an account from a snapshot; a null snapshot answers an empty account. */
    public static WorkAccount restore(Snapshot snapshot) {
        WorkAccount account = new WorkAccount();
        if (snapshot == null) {
            return account;
        }
        for (UnitView view : snapshot.units()) {
            account.offer(view.unitId(), view.key(), view.worldId(), view.domainId());
            if (view.seat() != null) {
                account.seat(view.unitId(), view.seat());
            }
            if (view.outcome() == null && view.bucket() != null) {
                account.bucket(view.unitId(), view.bucket());
            }
            account.meter(view.unitId(), view.wallMs(), view.cpuMs());
            if (view.outcome() != null) {
                account.close(view.unitId(), view.outcome(), view.code());
            }
        }
        if (snapshot.settled()) {
            account.settle();
        }
        return account;
    }

    private Entry entry(String unitId) {
        if (unitId == null) {
            return null;
        }
        Entry found = currentGen.get(unitId);
        if (found != null) {
            return found;
        }
        if (previousGen != null) {
            found = previousGen.get(unitId);
            if (found != null) {
                return found;
            }
        }
        int sep = unitId.lastIndexOf('#');
        if (sep > 0 && sep + 1 < unitId.length()) {
            try {
                long ordinal = Long.parseLong(unitId, sep + 1, unitId.length(), 10);
                if (ordinal > 0L) {
                    String baseKey = unitId.substring(0, sep);
                    OrdinalKey ok = new OrdinalKey(baseKey, ordinal);
                    found = currentGen.get(ok);
                    if (found != null) {
                        return found;
                    }
                    found = findInSlabs(currentSlabs, baseKey, ordinal);
                    if (found != null) {
                        return found;
                    }
                    if (previousGen != null) {
                        found = previousGen.get(ok);
                        if (found != null) {
                            return found;
                        }
                    }
                    return findInSlabs(prevSlabs, baseKey, ordinal);
                }
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private boolean allClosed() {
        return openUnits == 0;
    }

    private static double nonNegative(double value) {
        return Double.isFinite(value) && value > 0.0 ? value : 0.0;
    }

    private static EnumMap<Bucket, Long> emptyBuckets() {
        EnumMap<Bucket, Long> buckets = new EnumMap<>(Bucket.class);
        for (Bucket bucket : Bucket.values()) {
            buckets.put(bucket, 0L);
        }
        return buckets;
    }

    private static Map<Bucket, Long> immutableBuckets(Map<Bucket, Long> source) {
        EnumMap<Bucket, Long> copy = new EnumMap<>(Bucket.class);
        for (Bucket bucket : Bucket.values()) {
            Long value = source == null ? null : source.get(bucket);
            copy.put(bucket, value == null ? 0L : value);
        }
        return Collections.unmodifiableMap(copy);
    }
}
