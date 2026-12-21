/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.commit;

import it.unimi.dsi.fastutil.longs.Long2IntAVLTreeMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.List;

/** Ring authority, held-place queue, and per-instance ring structures backing CommitLog. */
final class CommitLogRings {

    private CommitLogRings() {
    }

    /** One permission to touch the inside of one ring. Only the log mints one, where it already
     * decided the touch is allowed, and a fill spends it in the same call. */
    static final class RingAuthority {

        enum Kind {
            FILL,
            READ,
            CLEAR
        }

        private final Kind kind;
        private final long logLifetime;
        private final long ringId;
        private final String worldId;
        private final String domainId;
        private final long slotTicket;
        private final Object key;
        private boolean spent;

        RingAuthority(Kind kind, long logLifetime, long ringId, String worldId,
                              String domainId, long slotTicket, Object key) {
            this.kind = kind;
            this.logLifetime = logLifetime;
            this.ringId = ringId;
            this.worldId = worldId;
            this.domainId = domainId;
            this.slotTicket = slotTicket;
            this.key = key;
        }

        Object key() {
            return key;
        }

        Kind kind() {
            return kind;
        }

        long logLifetime() {
            return logLifetime;
        }

        long ringId() {
            return ringId;
        }

        String worldId() {
            return worldId;
        }

        String domainId() {
            return domainId;
        }

        long slotTicket() {
            return slotTicket;
        }

        boolean spend() {
            if (spent) {
                return false;
            }
            spent = true;
            return true;
        }
    }

    /** Per-pair ordered held-place multiset with an O(1) circular ring fast path for strictly
     * ascending FIFO seat reservation/consumption, promoting to an AVL tree on any out-of-order op. */
    static final class HeldPlaceQueue {
        private long[] ring = new long[256];
        private int head;
        private int size;
        private Long2IntAVLTreeMap tree;

        boolean isEmpty() {
            return tree != null ? tree.isEmpty() : size == 0;
        }

        int size() {
            return tree != null ? tree.size() : size;
        }

        long firstLongKey() {
            return tree != null ? tree.firstLongKey() : ring[head];
        }

        long lastLongKey() {
            if (tree != null) {
                return tree.lastLongKey();
            }
            return ring[(head + size - 1) & (ring.length - 1)];
        }

        boolean containsKey(long place) {
            if (tree != null) {
                return tree.containsKey(place);
            }
            if (size == 0) {
                return false;
            }
            long first = ring[head];
            long last = ring[(head + size - 1) & (ring.length - 1)];
            if (place < first || place > last) {
                return false;
            }
            // Binary search over strictly ascending circular ring.
            int lo = 0;
            int hi = size - 1;
            int mask = ring.length - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                long v = ring[(head + mid) & mask];
                if (v == place) {
                    return true;
                }
                if (v < place) {
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            return false;
        }

        void addOne(long place) {
            if (tree != null) {
                tree.addTo(place, 1);
                return;
            }
            if (size == 0 || place > ring[(head + size - 1) & (ring.length - 1)]) {
                if (size == ring.length) {
                    grow();
                }
                ring[(head + size) & (ring.length - 1)] = place;
                size++;
                return;
            }
            promoteToTree();
            tree.addTo(place, 1);
        }

        void removeOne(long place) {
            if (tree != null) {
                if (tree.addTo(place, -1) <= 1) {
                    tree.remove(place);
                }
                return;
            }
            if (size == 0) {
                return;
            }
            if (ring[head] == place) {
                head = (head + 1) & (ring.length - 1);
                size--;
                return;
            }
            promoteToTree();
            if (tree.addTo(place, -1) <= 1) {
                tree.remove(place);
            }
        }

        boolean matchesPrefix(long planSeq, List<CommitTicket> batchTickets, int count) {
            if (tree != null) {
                if (tree.size() < count) {
                    return false;
                }
                int checked = 0;
                var it = tree.long2IntEntrySet().iterator();
                while (it.hasNext() && checked < count) {
                    var e = it.next();
                    long expected = CommitLog.packedPlace(planSeq, batchTickets.get(checked).position());
                    if (e.getLongKey() != expected || e.getIntValue() != 1) {
                        return false;
                    }
                    checked++;
                }
                return checked == count;
            }
            if (size < count) {
                return false;
            }
            int mask = ring.length - 1;
            for (int i = 0; i < count; i++) {
                if (ring[(head + i) & mask] != CommitLog.packedPlace(planSeq, batchTickets.get(i).position())) {
                    return false;
                }
            }
            return true;
        }

        void addAscendingBatch(long[] places, int len) {
            if (len <= 0) {
                return;
            }
            if (tree == null && (size == 0 || places[0] > ring[(head + size - 1) & (ring.length - 1)])) {
                while (size + len > ring.length) {
                    grow();
                }
                int mask = ring.length - 1;
                int tail = (head + size) & mask;
                for (int i = 0; i < len; i++) {
                    ring[(tail + i) & mask] = places[i];
                }
                size += len;
                return;
            }
            for (int i = 0; i < len; i++) {
                addOne(places[i]);
            }
        }

        boolean canDropPrefix() {
            return tree == null;
        }

        void dropPrefix(int count) {
            head = (head + count) & (ring.length - 1);
            size -= count;
        }

        void removeExactHead(long place) {
            if (tree != null) {
                tree.remove(place);
                return;
            }
            if (size > 0 && ring[head] == place) {
                head = (head + 1) & (ring.length - 1);
                size--;
                return;
            }
            removeOne(place);
        }

        private void grow() {
            int newCap = ring.length << 1;
            long[] next = new long[newCap];
            int mask = ring.length - 1;
            for (int i = 0; i < size; i++) {
                next[i] = ring[(head + i) & mask];
            }
            ring = next;
            head = 0;
        }

        private void promoteToTree() {
            tree = new Long2IntAVLTreeMap();
            int mask = ring.length - 1;
            for (int i = 0; i < size; i++) {
                tree.addTo(ring[(head + i) & mask], 1);
            }
            ring = null;
            size = 0;
            head = 0;
        }
    }

    record InstanceBinding(String producerOwner, long producerLifetime, long producerReset,
                                   String controllerOwner, long controllerLifetime, long controllerReset,
                                   long chunkPos, String targetStatus,
                                   String spaceDigest, String statusMapDigest) {
        boolean matchesUnranged(CommitLog.Identity identity) {
            if (spaceDigest != null || statusMapDigest != null) {
                return false;
            }
            CommitNamespaces.Namespace prod = identity.producer();
            CommitNamespaces.Namespace ctrl = identity.controller();
            return producerLifetime == prod.lifetime()
                && producerReset == prod.resetEpoch()
                && controllerLifetime == ctrl.lifetime()
                && controllerReset == ctrl.resetEpoch()
                && chunkPos == identity.chunkPos()
                && java.util.Objects.equals(producerOwner, prod.ownerId())
                && java.util.Objects.equals(controllerOwner, ctrl.ownerId())
                && java.util.Objects.equals(targetStatus, identity.targetStatus());
        }
    }
    /** Bounded two-generation instance table with modulo power-of-two ring for monotonic ids.
     * Stores raw CommitLog.Identity objects directly for unranged entries to avoid per-ticket InstanceBinding
     * allocations on the hot commit path. */
    static final class InstanceRing {
        private static final long EMPTY = Long.MIN_VALUE;
        private static final int INITIAL_CAP = 256;
        private static final int MAX_CAP = 32768;
        private Long2ObjectOpenHashMap<InstanceBinding> current;
        private Long2ObjectOpenHashMap<InstanceBinding> previous;
        private long[] fastKeys;
        private Object[] fastTable;
        private int[] fastGen;
        private int mask;
        private int generation = 1;
        private int currentCount;
        long maxRecordedInstanceId = Long.MIN_VALUE;

        private static InstanceBinding toBinding(Object slot) {
            if (slot instanceof InstanceBinding binding) {
                return binding;
            }
            return slot instanceof CommitLog.Identity id ? CommitLog.instanceOf(id, null) : null;
        }

        private static boolean slotMatchesUnranged(Object slot, CommitLog.Identity identity) {
            if (slot == identity) {
                return true;
            }
            if (slot instanceof CommitLog.Identity prior) {
                return prior.chunkPos() == identity.chunkPos()
                    && prior.producer().lifetime() == identity.producer().lifetime()
                    && prior.producer().resetEpoch() == identity.producer().resetEpoch()
                    && prior.controller().lifetime() == identity.controller().lifetime()
                    && prior.controller().resetEpoch() == identity.controller().resetEpoch()
                    && java.util.Objects.equals(prior.producer().ownerId(),
                        identity.producer().ownerId())
                    && java.util.Objects.equals(prior.controller().ownerId(),
                        identity.controller().ownerId())
                    && java.util.Objects.equals(prior.targetStatus(), identity.targetStatus());
            }
            return slot instanceof InstanceBinding binding && binding.matchesUnranged(identity);
        }

        InstanceBinding get(long instanceId) {
            if (instanceId > maxRecordedInstanceId) {
                return null;
            }
            if (instanceId != EMPTY && fastKeys != null) {
                int s = (int) instanceId & mask;
                if (fastKeys[s] == instanceId && fastGen[s] >= generation - 1) {
                    return toBinding(fastTable[s]);
                }
            }
            if (current != null) {
                InstanceBinding value = current.get(instanceId);
                if (value != null) {
                    return value;
                }
            }
            return previous == null ? null : previous.get(instanceId);
        }

        void put(long instanceId, InstanceBinding binding) {
            putRaw(instanceId, binding);
        }

        private void putRaw(long instanceId, Object value) {
            if (instanceId > maxRecordedInstanceId) {
                maxRecordedInstanceId = instanceId;
            }
            if (instanceId != EMPTY) {
                if (fastKeys == null) {
                    fastKeys = new long[INITIAL_CAP];
                    java.util.Arrays.fill(fastKeys, EMPTY);
                    fastTable = new Object[INITIAL_CAP];
                    fastGen = new int[INITIAL_CAP];
                    mask = INITIAL_CAP - 1;
                }
                int s = (int) instanceId & mask;
                long existing = fastKeys[s];
                if (existing == instanceId) {
                    if (fastGen[s] != generation) {
                        fastGen[s] = generation;
                        currentCount++;
                    }
                    fastTable[s] = value;
                    maybeRotate();
                    return;
                }
                boolean slotFree = existing == EMPTY || fastGen[s] < generation - 1;
                if (!slotFree && fastKeys.length < MAX_CAP) {
                    growRing();
                    s = (int) instanceId & mask;
                    existing = fastKeys[s];
                    slotFree = existing == EMPTY || fastGen[s] < generation - 1;
                }
                if (slotFree) {
                    fastKeys[s] = instanceId;
                    fastTable[s] = value;
                    fastGen[s] = generation;
                    currentCount++;
                    if (currentCount > (fastKeys.length >>> 2) && fastKeys.length < MAX_CAP) {
                        growRing();
                    }
                    maybeRotate();
                    return;
                }
            }
            if (current == null) {
                current = new Long2ObjectOpenHashMap<>(64);
            }
            if (current.put(instanceId, toBinding(value)) == null) {
                currentCount++;
            }
            maybeRotate();
        }

        void putUnranged(CommitLog.Identity identity) {
            long instanceId = identity.instanceId();
            if (instanceId > maxRecordedInstanceId) {
                if (instanceId != EMPTY && fastKeys != null && fastKeys.length == MAX_CAP) {
                    maxRecordedInstanceId = instanceId;
                    int s = (int) instanceId & mask;
                    long existing = fastKeys[s];
                    if (existing == EMPTY || fastGen[s] < generation - 1) {
                        fastKeys[s] = instanceId;
                        fastTable[s] = identity;
                        fastGen[s] = generation;
                        currentCount++;
                        if (currentCount >= CommitLog.INSTANCE_GEN_CAP) {
                            maybeRotate();
                        }
                        return;
                    }
                }
                putRaw(instanceId, identity);
                return;
            }
            if (instanceId != EMPTY && fastKeys != null) {
                int s = (int) instanceId & mask;
                if (fastKeys[s] == instanceId && fastGen[s] == generation
                    && slotMatchesUnranged(fastTable[s], identity)) {
                    return;
                }
            }
            putRaw(instanceId, identity);
        }

        private void growRing() {
            int newCap = Math.min(MAX_CAP, fastKeys.length << 1);
            long[] oldKeys = fastKeys;
            Object[] oldTable = fastTable;
            int[] oldGen = fastGen;
            fastKeys = new long[newCap];
            java.util.Arrays.fill(fastKeys, EMPTY);
            fastTable = new Object[newCap];
            fastGen = new int[newCap];
            mask = newCap - 1;
            int minKeep = generation - 1;
            for (int i = 0; i < oldKeys.length; i++) {
                long k = oldKeys[i];
                int g = oldGen[i];
                if (k != EMPTY && g >= minKeep) {
                    int s = (int) k & mask;
                    if (fastKeys[s] == EMPTY) {
                        fastKeys[s] = k;
                        fastTable[s] = oldTable[i];
                        fastGen[s] = g;
                    } else if (g == generation) {
                        if (current == null) {
                            current = new Long2ObjectOpenHashMap<>(64);
                        }
                        current.put(k, toBinding(oldTable[i]));
                    } else {
                        if (previous == null) {
                            previous = new Long2ObjectOpenHashMap<>(64);
                        }
                        previous.put(k, toBinding(oldTable[i]));
                    }
                }
            }
        }

        private void maybeRotate() {
            if (currentCount >= CommitLog.INSTANCE_GEN_CAP) {
                previous = current;
                current = null;
                generation++;
                currentCount = 0;
            }
        }
    }
}
