/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.commit;

import io.izzel.arclight.common.prts.kernel.codes.RejectCode;
import it.unimi.dsi.fastutil.longs.Long2IntAVLTreeMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.BitSet;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;

/** The single write entry of one tick: every producer reports here, the log resolves which plan step
 * ordered the report and accepts it only while each (world, domain) pair keeps rising. Nothing here
 * sorts; a report that contradicts the order is counted and dropped. A versioned report may also
 * declare its columns and point at an effect record, which is copied into the replay before the
 * reference is released; the plain path keeps writing exactly the columns it always did. */
public final class CommitLog {

    /** One commit a producer reached. The batch is the only shape that reaches the log, so no
     * producer can hand it a pre-ordered sequence of its own. */
    public record Batch(String worldId, String domainId, String nodeKey, Kind kind,
                        long expectedVersion, long writeSetDigest, int rows) {

        /** What the producer did with the write. The log records the kind; it never rewrites it. */
        public enum Kind {
            APPLY,
            MERGE,
            INTENT,
            RETRY,
            DROP
        }

        public Batch {
            if (worldId == null) {
                throw new IllegalArgumentException("a commit needs a world");
            }
            if (domainId == null || domainId.isEmpty()) {
                throw new IllegalArgumentException("a commit needs a domain");
            }
            if (kind == null) {
                throw new IllegalArgumentException("a commit needs a kind");
            }
        }
    }

    /** The schema a line declares. Version 0 is the plain protocol: the plan order, the position
     * and the write set of a step. Version 1 adds the typed columns. A line that declares nothing
     * carries {@link #SCHEMA_UNDECLARED} and is never read as version 0. */
    public static final int SCHEMA_UNDECLARED = -1;
    public static final int SCHEMA_LEGACY = 0;
    public static final int SCHEMA_TYPED = 1;

    /** The declared default of the instance column: no product instance is numbered zero. */
    public static final long NO_INSTANCE = 0L;

    /** The declared default of the effect column: a line that points at no record. */
    public static final long NO_EFFECT = 0L;

    /** The declared default of the world generation column. */
    public static final long NO_WORLD_EPOCH = 0L;

    /** The declared default of the chunk column, read only under a declared schema. */
    public static final long NO_CHUNK_POSITION = 0L;

    /** The declared default of the authorization column: a write right that was not carried. */
    public static final long NO_AUTHORIZATION_GENERATION = 0L;

    /** Whether this build knows a schema version. */
    public static boolean supportedSchema(int version) {
        return version == SCHEMA_LEGACY || version == SCHEMA_TYPED;
    }

    /** Whether a world generation column names a world that is live. The tracked world set gives an
     * absent world a negative generation and an untracked one zero, so a generation that names a
     * world is positive, and the column is read for more than "not the default". */
    public static boolean liveWorldEpoch(long worldEpoch) {
        return worldEpoch > NO_WORLD_EPOCH;
    }

    /** The refusal of a world generation the check above does not read as live, and the empty text for
     * one it does: untracked and lost are named apart, so a caller can say which one it holds. */
    public static String worldEpochRefusal(long worldEpoch) {
        if (liveWorldEpoch(worldEpoch)) {
            return "";
        }
        return worldEpoch == NO_WORLD_EPOCH ? "world-untracked" : "world-not-live";
    }

    /** Whether an instance column names one of the numbers a producer mints: the domain is positive,
     * so zero and every negative value declare no instance. It is the one reading of that domain and
     * a domain check only: what identifies a line is the mapping its own declaration sealed. A chunk
     * position is not read here, because a packed chunk is signed and a negative one is legal. */
    public static boolean liveInstance(long instanceId) {
        return instanceId > NO_INSTANCE;
    }

    /** The typed columns of one line. A line of the plain path carries {@link Identity#NONE}, which
     * declares nothing: no schema, no instance, no effect. */
    public static final class Identity {

        public static final Identity NONE = new Identity(SCHEMA_UNDECLARED, NO_INSTANCE, NO_WORLD_EPOCH,
            NO_CHUNK_POSITION, "", NO_AUTHORIZATION_GENERATION, NO_EFFECT,
            CommitNamespaces.Namespace.NONE, CommitNamespaces.Namespace.NONE);

        private final int schemaVersion;
        private final long instanceId;
        private final long worldEpoch;
        private final long chunkPos;
        private final String targetStatus;
        private final long authorizationGeneration;
        private final long effectRef;
        private final CommitNamespaces.Namespace producer;
        private final CommitNamespaces.Namespace controller;
        private final boolean declaredTypedCached;

        public Identity(int schemaVersion, long instanceId, long worldEpoch, long chunkPos,
                        String targetStatus, long authorizationGeneration, long effectRef,
                        CommitNamespaces.Namespace producer,
                        CommitNamespaces.Namespace controller) {
            this.schemaVersion = schemaVersion;
            this.instanceId = instanceId;
            this.worldEpoch = worldEpoch;
            this.chunkPos = chunkPos;
            this.targetStatus = targetStatus == null ? "" : targetStatus;
            this.authorizationGeneration = authorizationGeneration;
            this.effectRef = effectRef;
            this.producer = producer == null ? CommitNamespaces.Namespace.NONE : producer;
            this.controller = controller == null ? CommitNamespaces.Namespace.NONE : controller;
            this.declaredTypedCached = schemaVersion == SCHEMA_TYPED && liveInstance(instanceId)
                && liveWorldEpoch(worldEpoch) && !this.targetStatus.isEmpty()
                && authorizationGeneration != NO_AUTHORIZATION_GENERATION && effectRef != NO_EFFECT
                && this.producer.declared() && this.controller.declared();
        }

        public int schemaVersion() {
            return schemaVersion;
        }

        public long instanceId() {
            return instanceId;
        }

        public long worldEpoch() {
            return worldEpoch;
        }

        public long chunkPos() {
            return chunkPos;
        }

        public String targetStatus() {
            return targetStatus;
        }

        public long authorizationGeneration() {
            return authorizationGeneration;
        }

        public long effectRef() {
            return effectRef;
        }

        public CommitNamespaces.Namespace producer() {
            return producer;
        }

        public CommitNamespaces.Namespace controller() {
            return controller;
        }

        /** Whether every column a versioned line has to declare is there. A missing column is a
         * refusal, not a default that reads as a value: both namespaces are read. */
        public boolean declaredTyped() {
            return declaredTypedCached;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Identity that)) {
                return false;
            }
            return schemaVersion == that.schemaVersion
                && instanceId == that.instanceId
                && worldEpoch == that.worldEpoch
                && chunkPos == that.chunkPos
                && authorizationGeneration == that.authorizationGeneration
                && effectRef == that.effectRef
                && targetStatus.equals(that.targetStatus)
                && producer.equals(that.producer)
                && controller.equals(that.controller);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(schemaVersion, instanceId, worldEpoch, chunkPos,
                targetStatus, authorizationGeneration, effectRef, producer, controller);
        }

        @Override
        public String toString() {
            return "Identity[schemaVersion=" + schemaVersion + ", instanceId=" + instanceId
                + ", worldEpoch=" + worldEpoch + ", chunkPos=" + chunkPos + ", targetStatus="
                + targetStatus + ", authorizationGeneration=" + authorizationGeneration
                + ", effectRef=" + effectRef + ", producer=" + producer + ", controller="
                + controller + "]";
        }
    }

    /** One versioned report: the plain report, the columns it declares and the effect it points at. */
    public record TypedBatch(Batch batch, Identity identity, EffectStore.Effect effect,
                             long planSequence, long lifecycle) {

        /** A batch that names no plan takes the legacy newest-first path. */
        public TypedBatch(Batch batch, Identity identity, EffectStore.Effect effect) {
            this(batch, identity, effect, 0L, 0L);
        }
    }

    /** One step of the versioned projection: the plain step, the typed columns of the line, the
     * columns of the batch it came from and the effect record copied while the ring was read. The
     * batch columns are carried so a comparison can read the relation between the two halves of the
     * line: the authorization generation is the expected version, the rows are the units of the
     * record, and the node is the logical instance of the frozen plan. A null effect could not be
     * resolved. */
    public record TypedStep(long planSequence, int position, long writeSetDigest, String worldId,
                            String domainId, String nodeKey, long expectedVersion, int rows,
                            Identity identity, Entry.Disposition disposition,
                            EffectStore.Recorded effect) {

        public boolean effectResolved() {
            return effect != null;
        }
    }

    /** What closing one tick read in the versioned projection: the steps of the lines of the same
     * traversal that declared no version, and the typed steps with the record each line pointed at.
     * A versioned side that carries plain steps as well read two protocols in one tick and is
     * refused by a comparison instead of being read as one of them. */
    public record SchemaReplay(int schemaVersion, List<Entry.Step> plainSteps,
                               List<TypedStep> typedSteps, int effectMissing) {

        public SchemaReplay {
            plainSteps = List.copyOf(plainSteps == null ? List.of() : plainSteps);
            typedSteps = List.copyOf(typedSteps == null ? List.of() : typedSteps);
        }
    }

    /** One ring slot handed out before anything is stored in it, carrying the lifetime and reset
     * generation it was handed out under, so an earlier handle releases no later slot. */
    public record RingSlot(String worldId, String domainId, long ticket, long lifetime,
                           long resetEpoch) {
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

        private RingAuthority(Kind kind, long logLifetime, long ringId, String worldId,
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

    /** The one entry a producer reaches. A producer with no sink bound keeps its own path unchanged;
     * a producer with one reports what it did and is answered whether that was the planned order. The
     * answer is a verdict, not an interception. */
    @FunctionalInterface
    public interface Sink {

        void reach(Batch batch);
    }

    /** Where the order of a step comes from. The log asks; it never keeps a plan of its own. */
    public interface OrderSource {

        Resolved resolve(String worldId, String domainId, String nodeKey);

        /** Resolves one step in the exact plan and lifecycle a reporter names; no newest-key fallback. */
        default Resolved resolveAt(long planSequence, long lifecycle, String worldId, String domainId,
                                   String nodeKey) {
            return null;
        }

        /** Optional per-(world, domain) batch lookup avoiding repeated outer map traversals. */
        interface DomainLookup {
            boolean matches(String nodeKey, long planSequence, int position);

            /** Optional fast check for a contiguous slice of requests starting at {@code firstPos}. */
            default boolean matchesContiguous(List<CommitTicket.ReserveRequest> requests,
                                              long planSequence, int firstPos, int count) {
                for (int i = 0; i < count; i++) {
                    String nodeKey = requests.get(i).nodeKey();
                    if (nodeKey == null || nodeKey.isEmpty()
                        || !matches(nodeKey, planSequence, firstPos + i)) {
                        return false;
                    }
                }
                return true;
            }
        }

        default DomainLookup latestDomainLookup(String worldId, String domainId) {
            return null;
        }
    }

    /** The order one commit was given by the planning period. A {@code null} answer means no plan
     * ordered this key. */
    public record Resolved(long planSequence, int position, boolean intent) {
    }

    /** One line of the log: the order the step had, what the producer did and what the log decided. */
    public record Entry(long sequence, long tickIndex, long planSequence, int position,
                        String worldId, String domainId, String nodeKey, long handle, Batch.Kind kind,
                        long expectedVersion, long writeSetDigest, int rows, Disposition disposition,
                        RejectCode code, boolean intent, Identity identity) {

        /** The line of a report of the plain path: the same columns as before, with the versioned
         * ones at their declared defaults. */
        public Entry(long sequence, long tickIndex, long planSequence, int position, String worldId,
                     String domainId, String nodeKey, long handle, Batch.Kind kind, long expectedVersion,
                     long writeSetDigest, int rows, Disposition disposition, RejectCode code,
                     boolean intent) {
            this(sequence, tickIndex, planSequence, position, worldId, domainId, nodeKey, handle, kind,
                expectedVersion, writeSetDigest, rows, disposition, code, intent, Identity.NONE);
        }

        /** What the log did with one reached commit. */
        public enum Disposition {
            ACCEPTED,
            MERGED,
            INTENT,
            PARTIAL,
            /** The effect may have run and its record is not written: the line keeps the identity and
             * the ticket keeps its room until the fault is settled. */
            FAULT,
            DROPPED,
            RETRIED
        }

        /** The pair a replayed log is compared on: the order the plan assigned and the fold of the
         * values written under it. */
        public record Step(long planSequence, int position, long writeSetDigest) {
        }

        public Step step() {
            return new Step(planSequence, position, writeSetDigest);
        }
    }

    /** What the log did with one report. */
    public record Verdict(boolean logged, Entry.Disposition disposition, RejectCode code,
                          long sequence, int position) {
    }

    /** What closing one tick read. The steps are the pairs a replayed run is compared on. */
    public record Replay(long tickIndex, int loggedSteps, int orderViolations, boolean orderMatches,
                         long logDigest, List<Entry.Step> steps, int watermarks) {

        public Replay {
            steps = List.copyOf(steps);
        }

        /** Asked of the run that happened and of the run that was replayed: zero means the two wrote
         * the same values in the same order. */
        public static int compare(Replay left, Replay right) {
            if (left == null || right == null) {
                return -1;
            }
            int differences = Math.abs(left.loggedSteps() - right.loggedSteps());
            int shared = Math.min(left.steps().size(), right.steps().size());
            for (int index = 0; index < shared; index++) {
                Entry.Step a = left.steps().get(index);
                Entry.Step b = right.steps().get(index);
                if (a.planSequence() != b.planSequence() || a.position() != b.position()
                    || a.writeSetDigest() != b.writeSetDigest()) {
                    differences++;
                }
            }
            return differences;
        }
    }

    private static final long OFFSET_BASIS = 0xcbf29ce484222325L;
    private static final long PRIME = 0x100000001b3L;

    private final IntSupplier ringCapacity;
    private final OrderSource source;
    private final Map<String, CommitRing> rings = new LinkedHashMap<>();
    private final Map<String, Long> worldEpochs = new LinkedHashMap<>();
    /** The exact seats that already carry a stored line, by world and domain: the prefix witness
     * reads this instead of the monotonic watermark, which a line at a later place also raises. */
    private final Map<String, Map<String, Map<Long, BitSet>>> storedSeats = new LinkedHashMap<>();
    private final Map<String, Long> lastPlanOfRing = new LinkedHashMap<>();
    private final Map<String, Integer> lastPositionOfRing = new LinkedHashMap<>();
    private long sequence;
    private long tickIndex;
    private long accepted;
    private long merged;
    private long intents;
    private long dropped;
    private long retried;
    // Stored lines whose effect reached only a part of its write, counted apart from the dropped
    // ones. No read key is added: the reservation holder already counts its own partial terminals.
    private long partial;
    // Stored fault lines: the effect may have run and its record is not written. Counted apart from
    // the partial and dropped ones and read through the line, so no key is added.
    private long fault;
    private long orderViolations;
    private long refusedFull;
    private long unplanned;
    private long ticks;
    private int watermarks;
    private Replay last;
    private long firstDivergencePosition = -1L;
    private final EffectStore effects;
    private final IdentityWitness.Source identitySource;
    private CommitTrace trace;
    private final long lifetime = CommitNamespaces.Lifetimes.mint();
    private final Object ringKey = new Object();
    /** What the rings still owe: a stored typed line holds the freeze it was judged against until read. */
    private final List<IdentityWitness.Obligation> unread = new ArrayList<>();
    private final MonotonicLongMaps.ObjMap<RingSlot> heldSlots = new MonotonicLongMaps.ObjMap<>();
    private final MonotonicLongMaps.LongMap heldPlans = new MonotonicLongMaps.LongMap(Long.MIN_VALUE);
    private long[] scratchReservePlaces = new long[512];
    private long[] scratchCloseRefs = new long[256];
    private EffectStore.Recorded[] scratchCloseRecords = new EffectStore.Recorded[256];
    private final Map<String, long[]> reservedFloors = new LinkedHashMap<>();
    /** Per-pair ordered held-place multiset with an O(1) circular ring fast path for strictly
     * ascending FIFO seat reservation/consumption, promoting to an AVL tree on any out-of-order op. */
    private static final class HeldPlaceQueue {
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
                    long expected = packedPlace(planSeq, batchTickets.get(checked).position());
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
                if (ring[(head + i) & mask] != packedPlace(planSeq, batchTickets.get(i).position())) {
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

    /** The places each pair currently holds, ordered by place: the pair's floor is the first key and
     * a held place is a lookup, so neither reads by walking every slot the log holds. */
    private final Map<String, HeldPlaceQueue> heldPlaces = new LinkedHashMap<>();
    /** The last pair key this log built: one tick writes one pair thousands of times, and every one
     * of those lines names the same pair. The memo is immutable and replaced whole, so a concurrent
     * reader never sees two ids paired with the key of another pair. */
    private volatile PairKey lastPairKey;
    /** Whether a place may begin while an earlier held place is still running; see
     * {@link #placeRunnable}. Off is the historical one-place-at-a-time begin. */
    private boolean overlappingBegins;
    private final Map<String, Integer> slotsByKey = new LinkedHashMap<>();
    private static final int INSTANCE_NAMESPACE_CAP = 16384;
    private static final int INSTANCE_GEN_CAP = INSTANCE_NAMESPACE_CAP / 2;
    private record InstanceBinding(String producerOwner, long producerLifetime, long producerReset,
                                   String controllerOwner, long controllerLifetime, long controllerReset,
                                   long chunkPos, String targetStatus,
                                   String spaceDigest, String statusMapDigest) {
        boolean matchesUnranged(Identity identity) {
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
     * Stores raw Identity objects directly for unranged entries to avoid per-ticket InstanceBinding
     * allocations on the hot commit path. */
    private static final class InstanceRing {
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
        private long maxRecordedInstanceId = Long.MIN_VALUE;

        private static InstanceBinding toBinding(Object slot) {
            if (slot instanceof InstanceBinding binding) {
                return binding;
            }
            return slot instanceof Identity id ? instanceOf(id, null) : null;
        }

        private static boolean slotMatchesUnranged(Object slot, Identity identity) {
            if (slot == identity) {
                return true;
            }
            if (slot instanceof Identity prior) {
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

        void putUnranged(Identity identity) {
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
                        if (currentCount >= INSTANCE_GEN_CAP) {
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
            if (currentCount >= INSTANCE_GEN_CAP) {
                previous = current;
                current = null;
                generation++;
                currentCount = 0;
            }
        }
    }
    private final Map<String, InstanceRing> instanceNamespaces =
        new LinkedHashMap<>();
    private SchemaReplay lastSchema;
    private SchemaReplay lastReset;
    private long slotTickets;
    private long resetEpoch;
    private long reservationsTaken;
    private long reservationsReleased;
    private long reservationsConsumed;
    private long reservationRefusals;
    private long typedStored;
    private long typedRefused;
    private long identityCollisions;
    private long effectMissingSteps;
    private long hybridOrderRefusals;
    private long ticketStored;
    private long ticketRefused;
    private long crossLogRefusals;
    private long staleTicketRefusals;
    private long integrityFaults;

    public CommitLog(IntSupplier ringCapacity, OrderSource source) {
        this(ringCapacity, source, null, IdentityWitness.NONE);
    }

    /** The same log with an effect store bound. A log with no store cannot execute a versioned
     * report: it answers a refusal instead of writing a line whose effect nothing could resolve,
     * which is the state of the running server today. */
    public CommitLog(IntSupplier ringCapacity, OrderSource source, EffectStore effects) {
        this(ringCapacity, source, effects, IdentityWitness.NONE);
    }

    /** The same log with the holder that answers for the freeze a typed line claims to come from.
     * A chain bound without one admits no typed report. */
    public CommitLog(IntSupplier ringCapacity, OrderSource source, EffectStore effects,
                     IdentityWitness.Source identitySource) {
        this.ringCapacity = ringCapacity;
        this.source = source;
        this.effects = effects;
        this.identitySource = identitySource == null ? IdentityWitness.NONE : identitySource;
    }

    /** Opens one tick. The rings keep what a previous tick did not read, so a slow reader never loses
     * an entry to a new tick. */
    /** Binds the optional seat trace; null keeps the previous behaviour. */
    public void bindTrace(CommitTrace trace) {
        this.trace = trace;
    }

    public void beginTick(long tick) {
        this.tickIndex = tick;
        firstDivergencePosition = -1L;
    }

    private record Attribution(long planSequence, int position, long lifecycle) {
    }

    /** The one entry. */
    public Verdict reach(Batch batch) {
        return reach(batch, null);
    }

    /** One report that names the plan, seat and lifecycle that authorized it: the log resolves that
     * exact plan and refuses a missing, retired or differently seated one as an unplanned line, never
     * by the newest plan that reused the key. */
    public Verdict reach(Batch batch, long planSequence, int position, long lifecycle) {
        return reach(batch, new Attribution(planSequence, position, lifecycle));
    }

    private Verdict reach(Batch batch, Attribution attribution) {
        if (trace != null && batch != null && attribution != null) {
            trace.record(attribution.planSequence(), attribution.position(), batch.worldId());
        }
        if (batch == null) {
            return new Verdict(false, Entry.Disposition.DROPPED, RejectCode.COUNTER_MISSING, 0L, -1);
        }
        Resolved resolved;
        if (attribution == null) {
            resolved = source == null ? null
                : source.resolve(batch.worldId(), batch.domainId(), batch.nodeKey());
        } else {
            resolved = source == null ? null
                : source.resolveAt(attribution.planSequence(), attribution.lifecycle(),
                    batch.worldId(), batch.domainId(), batch.nodeKey());
            if (resolved != null && (resolved.planSequence() != attribution.planSequence()
                || resolved.position() != attribution.position())) {
                // The plan holds another seat, so this report did not come from it.
                resolved = null;
            }
        }
        long position = resolved == null ? -1 : resolved.position();
        long planSequence = resolved == null ? 0L : resolved.planSequence();
        boolean intent = resolved != null ? resolved.intent()
            : batch.kind() == Batch.Kind.INTENT;
        Entry.Disposition disposition;
        RejectCode code = null;
        if (resolved == null && !intent) {
            // A write no plan ordered is not put in front of the planned ones: it is counted as
            // unplanned and dropped from the ordered sequence, and the reason is readable.
            unplanned++;
            disposition = Entry.Disposition.DROPPED;
            code = RejectCode.COMMIT_ORDER_VIOLATION;
        } else if (resolved != null && placeSpent(batch.worldId(), batch.domainId(), planSequence,
            (int) position)) {
            // A stored line owns its place: the frozen seat a typed line already carries does not take
            // a second plain line, and a place the pair has passed is not written again. The attempt is
            // counted where the order was contradicted and takes no line with it.
            orderViolations++;
            dropped++;
            if (firstDivergencePosition < 0L) {
                firstDivergencePosition = position;
            }
            return new Verdict(false, Entry.Disposition.DROPPED, RejectCode.COMMIT_ORDER_VIOLATION,
                sequence, (int) position);
        } else {
            disposition = dispositionOf(batch.kind());
        }
        Entry entry = new Entry(++sequence, tickIndex, planSequence, (int) position,
            batch.worldId(), batch.domainId(), batch.nodeKey() == null ? "" : batch.nodeKey(), 0L,
            batch.kind(), batch.expectedVersion(), batch.writeSetDigest(), batch.rows(),
            disposition, code, intent);
        CommitRing ring = ring(batch.worldId(), batch.domainId());
        if (resolved != null && crossesReservedFloor(ring.key(), planSequence, position)) {
            // A reservation of this pair holds this place: the plain path does not carry the pair's
            // order past a place a versioned line reserved, nor onto it a second time. With no
            // reservation held there is no floor and nothing here reads. The refusal is counted where
            // it happened and the place the pair had taken is left where it was.
            hybridOrderRefusals++;
            orderViolations++;
            dropped++;
            if (firstDivergencePosition < 0L) {
                firstDivergencePosition = position;
            }
            return new Verdict(false, Entry.Disposition.DROPPED, RejectCode.COMMIT_ORDER_VIOLATION,
                sequence, (int) position);
        }
        if (freeSlots(ring) <= 0) {
            // The room a ring has is what its capacity leaves after the slots already handed out, so
            // a plain report never takes a slot a versioned commit is holding. With no slot held the
            // answer is the one the ring itself gives, refusal code and counters included.
            refusedFull++;
            ring.noteRefusedFull();
            dropped++;
            return new Verdict(false, Entry.Disposition.DROPPED, RejectCode.QUEUE_CAP_EXCEEDED,
                sequence, (int) position);
        }
        CommitRing.Push push = store(ring, 0L, entry);
        if (!push.stored()) {
            refusedFull++;
            dropped++;
            return new Verdict(false, Entry.Disposition.DROPPED, push.code(), sequence,
                (int) position);
        }
        // The line is stored: only now does it move the order of its pair and the count of what it
        // did. Every refusal above took none of that with it.
        if (resolved != null) {
            lastPlanOfRing.put(ring.key(), planSequence);
            lastPositionOfRing.put(ring.key(), (int) position);
            noteStoredSeat(batch.worldId(), batch.domainId(), planSequence, (int) position);
        }
        switch (disposition) {
            case ACCEPTED -> accepted++;
            case MERGED -> merged++;
            case INTENT -> intents++;
            case PARTIAL -> partial++;
            case FAULT -> fault++;
            case RETRIED -> retried++;
            case DROPPED -> dropped++;
        }
        watermarks = Math.max(watermarks, ring.depth());
        return new Verdict(true, disposition, code, sequence, (int) position);
    }

    /** Closes the tick: the rings are walked in a fixed order and what they read is folded. */
    public Replay closeTick() {
        ticks++;
        int keyCount = rings.size();
        List<String> keys = new ArrayList<>(rings.keySet());
        if (keyCount > 1) {
            keys.sort(String::compareTo);
        }
        int totalDepth = 0;
        for (int k = 0; k < keyCount; k++) {
            totalDepth += rings.get(keys.get(k)).depth();
        }
        Entry.Step[] stepArr = new Entry.Step[totalDepth];
        TypedStep[] typedArr = totalDepth > 0 ? new TypedStep[totalDepth] : null;
        int typedCount = 0;
        List<Entry.Step> plain = null;
        char[] numBuf = new char[20];
        long cachedPlanSeq = Long.MIN_VALUE;
        char[] cachedPlanChars = null;
        long hash = OFFSET_BASIS;
        int read = 0;
        int unresolved = 0;
        for (int k = 0; k < keyCount; k++) {
            CommitRing ring = rings.get(keys.get(k));
            RingAuthority permission = read(ring);
            Entry[] drained = ring.drainAll(permission);
            if (drained == null || drained.length == 0) {
                continue;
            }
            int n = drained.length;
            if (read + n > stepArr.length) {
                stepArr = java.util.Arrays.copyOf(stepArr, read + n);
            }
            if (typedArr == null || typedCount + n > typedArr.length) {
                typedArr = typedArr == null ? new TypedStep[read + n]
                    : java.util.Arrays.copyOf(typedArr, Math.max(typedCount + n, read + n));
            }
            EffectStore.Recorded[] resolvedRecords = null;
            int[] typedPositions = null;
            boolean allTyped = false;
            if (effects != null) {
                if (scratchCloseRefs.length < n) {
                    scratchCloseRefs = new long[n];
                    scratchCloseRecords = new EffectStore.Recorded[n];
                }
                long[] effectRefs = scratchCloseRefs;
                int effectCount = 0;
                allTyped = true;
                for (int i = 0; i < n; i++) {
                    long ref = drained[i].identity().effectRef();
                    if (ref != NO_EFFECT) {
                        if (!allTyped) {
                            typedPositions[effectCount] = i;
                        }
                        effectRefs[effectCount++] = ref;
                    } else if (allTyped) {
                        allTyped = false;
                        typedPositions = new int[n];
                        for (int j = 0; j < effectCount; j++) {
                            typedPositions[j] = j;
                        }
                    }
                }
                if (effectCount > 0) {
                    resolvedRecords = scratchCloseRecords;
                    effects.takeAndUnpinBatch(effectRefs, resolvedRecords, effectCount);
                }
            }
            int typedCursor = 0;
            for (int i = 0; i < n; i++) {
                Entry entry = drained[i];
                Entry.Step step = entry.step();
                stepArr[read] = step;
                long planSeq = entry.planSequence();
                if (planSeq != cachedPlanSeq) {
                    cachedPlanSeq = planSeq;
                    cachedPlanChars = (planSeq + ":").toCharArray();
                }
                hash = foldStepCached(hash, cachedPlanChars, entry.position(),
                    entry.writeSetDigest(), entry.disposition(), numBuf);
                if (allTyped || entry.identity().effectRef() != NO_EFFECT) {
                    EffectStore.Recorded record;
                    if (allTyped) {
                        record = resolvedRecords == null ? null : resolvedRecords[i];
                        if (resolvedRecords != null) {
                            resolvedRecords[i] = null;
                        }
                    } else if (resolvedRecords != null && typedPositions[typedCursor] == i) {
                        record = resolvedRecords[typedCursor];
                        resolvedRecords[typedCursor++] = null;
                    } else {
                        record = null;
                    }
                    if (record == null) {
                        effectMissingSteps++;
                    }
                    TypedStep ts = new TypedStep(entry.planSequence(), entry.position(),
                        entry.writeSetDigest(), entry.worldId(), entry.domainId(), entry.nodeKey(),
                        entry.expectedVersion(), entry.rows(), entry.identity(),
                        entry.disposition(), record);
                    if (!ts.effectResolved()) {
                        unresolved++;
                    }
                    typedArr[typedCount++] = ts;
                } else {
                    if (plain == null) {
                        plain = new ArrayList<>();
                    }
                    plain.add(step);
                }
                read++;
            }
        }
        List<Entry.Step> steps = read == 0 ? List.of()
            : List.of(read == stepArr.length ? stepArr : java.util.Arrays.copyOf(stepArr, read));
        List<TypedStep> typed = typedCount == 0 ? List.of()
            : List.of(typedCount == typedArr.length ? typedArr : java.util.Arrays.copyOf(typedArr, typedCount));
        List<Entry.Step> plainList = plain == null ? List.of() : plain;
        Replay replay = new Replay(tickIndex, read, (int) orderViolations, orderViolations == 0L,
            hash, steps, watermarks);
        last = replay;
        lastSchema = new SchemaReplay(typedCount == 0 ? SCHEMA_UNDECLARED : SCHEMA_TYPED, plainList,
            typed, unresolved);
        settleUnread();
        return replay;
    }

    private static final char[][] DISPOSITION_CHARS = dispositionChars();
    private static final char[] DIGIT_TENS = digitTens();
    private static final char[] DIGIT_ONES = digitOnes();
    private static final int SMALL_INT_LIMIT = 16384;
    private static final char[][] SMALL_INT_CHARS = buildSmallIntChars();

    private static char[][] buildSmallIntChars() {
        char[][] out = new char[SMALL_INT_LIMIT][];
        for (int i = 0; i < SMALL_INT_LIMIT; i++) {
            out[i] = Integer.toString(i).toCharArray();
        }
        return out;
    }

    private static char[][] dispositionChars() {
        Entry.Disposition[] vals = Entry.Disposition.values();
        char[][] out = new char[vals.length][];
        for (int i = 0; i < vals.length; i++) {
            out[i] = vals[i].name().toCharArray();
        }
        return out;
    }

    private static char[] digitTens() {
        char[] out = new char[100];
        for (int i = 0; i < 100; i++) {
            out[i] = (char) ('0' + (i / 10));
        }
        return out;
    }

    private static char[] digitOnes() {
        char[] out = new char[100];
        for (int i = 0; i < 100; i++) {
            out[i] = (char) ('0' + (i % 10));
        }
        return out;
    }

    private static long foldStepCached(long hash, char[] planPrefix, int position, long digest,
                                       Entry.Disposition disposition, char[] numBuf) {
        long value = hash;
        for (int i = 0; i < planPrefix.length; i++) {
            value = (value ^ planPrefix[i]) * PRIME;
        }
        value = foldInt(value, position, numBuf);
        value = (value ^ ':') * PRIME;
        value = foldLong(value, digest, numBuf);
        value = (value ^ ':') * PRIME;
        char[] dispChars = DISPOSITION_CHARS[disposition.ordinal()];
        for (int i = 0; i < dispChars.length; i++) {
            value = (value ^ dispChars[i]) * PRIME;
        }
        return value;
    }

    private static long foldInt(long hash, int number, char[] buf) {
        long value = hash;
        if (number >= 0 && number < SMALL_INT_LIMIT) {
            char[] digits = SMALL_INT_CHARS[number];
            for (int i = 0, n = digits.length; i < n; i++) {
                value = (value ^ digits[i]) * PRIME;
            }
            return value;
        }
        int n = number;
        if (n < 0) {
            if (n == Integer.MIN_VALUE) {
                return fold(hash, "-2147483648");
            }
            value = (value ^ '-') * PRIME;
            n = -n;
        }
        int pos = buf.length;
        while (n >= 100) {
            int q = n / 100;
            int r = n - q * 100;
            buf[--pos] = DIGIT_ONES[r];
            buf[--pos] = DIGIT_TENS[r];
            n = q;
        }
        if (n >= 10) {
            buf[--pos] = DIGIT_ONES[n];
            buf[--pos] = DIGIT_TENS[n];
        } else {
            buf[--pos] = (char) ('0' + n);
        }
        for (int i = pos; i < buf.length; i++) {
            value = (value ^ buf[i]) * PRIME;
        }
        return value;
    }

    private static long foldLong(long hash, long number, char[] buf) {
        if (number >= Integer.MIN_VALUE && number <= Integer.MAX_VALUE) {
            return foldInt(hash, (int) number, buf);
        }
        if (number == Long.MIN_VALUE) {
            return fold(hash, "-9223372036854775808");
        }
        long value = hash;
        long n = number;
        if (n < 0L) {
            value = (value ^ '-') * PRIME;
            n = -n;
        }
        int pos = buf.length;
        while (n >= 100L) {
            long q = n / 100L;
            int r = (int) (n - q * 100L);
            buf[--pos] = DIGIT_ONES[r];
            buf[--pos] = DIGIT_TENS[r];
            n = q;
        }
        int rem = (int) n;
        if (rem >= 10) {
            buf[--pos] = DIGIT_ONES[rem];
            buf[--pos] = DIGIT_TENS[rem];
        } else {
            buf[--pos] = (char) ('0' + rem);
        }
        for (int i = pos; i < buf.length; i++) {
            value = (value ^ buf[i]) * PRIME;
        }
        return value;
    }

    private static int unresolvedOf(List<TypedStep> typed) {
        int unresolved = 0;
        for (TypedStep step : typed) {
            if (!step.effectResolved()) {
                unresolved++;
            }
        }
        return unresolved;
    }

    /** The replay of the newest closed tick. */
    public Replay last() {
        return last;
    }

    /** The versioned projection of the newest closed tick: the version the records declare, the
     * plain steps of the same traversal, and the typed steps with the record each line pointed at. */
    public SchemaReplay lastTyped() {
        return lastSchema;
    }

    /** The effect store bound to this log, or null when nothing is bound. */
    public EffectStore effects() {
        return effects;
    }

    /** The order source this log asks: a chain of the same shape is told apart by this reference. */
    public OrderSource orderSource() {
        return source;
    }

    /** Where this log reads the declarations a typed line is judged against. Read-only. */
    public IdentityWitness.Source identitySource() {
        return identitySource;
    }

    /** The number of steps two runs of the same input differ in; -1 means one of them is missing. */
    public static int compareRuns(Replay left, Replay right) {
        return Replay.compare(left, right);
    }

    /** The versioned report: the plain report plus its declared columns and its effect. The ring slot
     * and the room are taken before anything is stored; a refusal leaves neither line nor record and
     * takes no report number. */
    public Verdict reachTyped(TypedBatch typed) {
        if (typed == null || typed.batch() == null || typed.identity() == null
            || typed.effect() == null) {
            return typedRefusal(RejectCode.COUNTER_MISSING, -1);
        }
        if (effects == null) {
            return typedRefusal(RejectCode.COUNTER_MISSING, -1);
        }
        Batch batch = typed.batch();
        Identity identity = typed.identity();
        // A versioned line declares every column and its halves agree: the authorization generation
        // is the expected version, the line names its record and a node of the frozen plan.
        if (identity.schemaVersion() != SCHEMA_TYPED || !identity.declaredTyped()
            || identity.effectRef() != typed.effect().effectRef()
            || identity.authorizationGeneration() != batch.expectedVersion()
            || batch.nodeKey() == null || batch.nodeKey().isEmpty()) {
            return typedRefusal(RejectCode.VERSION_MISMATCH, -1);
        }
        Resolved resolved = source == null ? null
            : typed.planSequence() > 0L
                ? source.resolveAt(typed.planSequence(), typed.lifecycle(), batch.worldId(),
                    batch.domainId(), batch.nodeKey())
                : source.resolve(batch.worldId(), batch.domainId(), batch.nodeKey());
        if (resolved == null) {
            return typedRefusal(RejectCode.COMMIT_ORDER_VIOLATION, -1);
        }
        int position = resolved.position();
        if (placeSpent(batch.worldId(), batch.domainId(), resolved.planSequence(), position)) {
            // A stored line owns its place: a second typed line of the same frozen seat is not taken,
            // whoever reports it. The refusal happens before the record is pinned or a slot is taken.
            return typedRefusal(RejectCode.COMMIT_ORDER_VIOLATION, position);
        }
        if (crossesReservedFloor(key(batch.worldId(), batch.domainId()), resolved.planSequence(),
            position)) {
            // A reservation of this pair holds this place or one before it: this line does not take
            // its own slot and write past a place that reservation is still holding.
            orderViolations++;
            return typedRefusal(RejectCode.COMMIT_ORDER_VIOLATION, position);
        }
        FrozenDeclarations.RangeSeal range = null;
        if (identitySource.hasAnyRange()) {
            FrozenDeclarations.Seat seat = new FrozenDeclarations.Seat(batch.worldId(),
                batch.domainId(), resolved.planSequence(), position);
            range = identitySource.range(seat, identity.chunkPos());
            if (range == null && identitySource.hasRange(seat)) {
                // The seat published a range this line names no seal of: no entry-path fallback.
                return typedRefusal(RejectCode.VERSION_MISMATCH, position);
            }
        }
        String pairKey = key(batch.worldId(), batch.domainId());
        InstanceBinding instance = instanceOf(identity, range);
        InstanceBinding held = lookupInstanceNamespace(pairKey, identity.instanceId());
        if (held != null && !held.equals(instance)) {
            // One instance number names one instance: lifecycle plus artefact or range folds.
            identityCollisions++;
            return typedRefusal(RejectCode.VERSION_MISMATCH, position);
        }
        FrozenDeclarations sealed = identitySource.declarations(batch.worldId(), batch.domainId(),
            resolved.planSequence());
        IdentityWitness.Verdict witness = range != null
            ? IdentityWitness.verifyRange(range, resolved, batch.worldId(), batch.domainId(),
                batch.nodeKey(), identity, identitySource.currentController())
            : IdentityWitness.verify(sealed, resolved, batch.worldId(), batch.domainId(),
                batch.nodeKey(), identity, identitySource.currentController());
        if (!witness.accepted()) {
            return typedRefusal(RejectCode.VERSION_MISMATCH, position);
        }
        CommitRing ring = ring(batch.worldId(), batch.domainId());
        RingSlot slot = reserveSlot(batch.worldId(), batch.domainId(), resolved.planSequence(), position);
        if (slot == null) {
            return typedRefusal(RejectCode.QUEUE_CAP_EXCEEDED, position);
        }
        EffectStore.Result charged = effects.reserve(typed.effect());
        if (!charged.admitted()) {
            releaseSlot(slot);
            return typedRefusal(charged.code(), position);
        }
        EffectStore.Result stored = effects.commit(charged.slot(), typed.effect());
        if (!stored.admitted()) {
            releaseSlot(slot);
            return typedRefusal(stored.code(), position);
        }
        if (stored.record().content().size() != batch.rows()) {
            // The batch declares its row count and the record carries exactly those.
            giveBack(identity.effectRef(), slot);
            return typedRefusal(RejectCode.VERSION_MISMATCH, position);
        }
        Entry.Disposition disposition = dispositionOf(batch.kind());
        Entry entry = new Entry(++sequence, tickIndex, resolved.planSequence(), position,
            batch.worldId(), batch.domainId(), batch.nodeKey() == null ? "" : batch.nodeKey(), 0L,
            batch.kind(), batch.expectedVersion(), batch.writeSetDigest(), batch.rows(), disposition,
            null, resolved.intent(), identity);
        CommitRing.Push push = store(ring, slot.ticket(), entry);
        if (!push.stored()) {
            // A slot was held for this line, so a ring that still refuses it is a defect and not a
            // shortage: the record and the reservation go with it and no half line stays behind.
            giveBack(identity.effectRef(), slot);
            return typedRefusal(push.code(), position);
        }
        consumeSlot(slot);
        owe(sealed, range);
        lastPlanOfRing.put(key(batch.worldId(), batch.domainId()), resolved.planSequence());
        lastPositionOfRing.put(key(batch.worldId(), batch.domainId()), position);
        noteStoredSeat(batch.worldId(), batch.domainId(), resolved.planSequence(), position);
        recordInstanceNamespace(pairKey, identity.instanceId(), instance);
        switch (disposition) {
            case ACCEPTED -> accepted++;
            case MERGED -> merged++;
            case INTENT -> intents++;
            case PARTIAL -> partial++;
            case FAULT -> fault++;
            case RETRIED -> retried++;
            case DROPPED -> dropped++;
        }
        typedStored++;
        watermarks = Math.max(watermarks, ring.depth());
        return new Verdict(true, disposition, null, sequence, position);
    }

    /** Records the terminal line of a reservation: the frozen order, the slot and the room the ticket
     * holds, and the record written inside that room. A ticket of another log, store or lifecycle is
     * refused instead of written. */
    public Verdict recordTicket(CommitTicket ticket, CommitTicket.Outcome outcome) {
        if (ticket == null || outcome == null || effects == null) {
            return ticketRefusal(RejectCode.COUNTER_MISSING, -1);
        }
        if (ticket.logLifetime() != lifetime || ticket.effectSlot().storeId() != effects.storeId()) {
            crossLogRefusals++;
            return ticketRefusal(RejectCode.COUNTER_MISSING, ticket.position());
        }
        RingSlot ringSlot = ticket.ringSlot();
        RingSlot held = heldSlots.get(ringSlot.ticket());
        if (held == null || !held.equals(ringSlot) || held.lifetime() != lifetime
            || held.resetEpoch() != resetEpoch) {
            staleTicketRefusals++;
            return ticketRefusal(RejectCode.COUNTER_MISSING, ticket.position());
        }
        if (outcome.rows().size() != ticket.batch().rows()) {
            return ticketRefusal(RejectCode.VERSION_MISMATCH, ticket.position());
        }
        String pairKey = key(ticket.batch().worldId(), ticket.batch().domainId());
        if (!ringSlot.worldId().equals(ticket.batch().worldId())
            || !ringSlot.domainId().equals(ticket.batch().domainId())) {
            // The slot a ticket holds is one of the pair the ticket publishes to: a handle of one
            // pair is never a permission to write into the ring of another.
            crossLogRefusals++;
            return ticketRefusal(RejectCode.COUNTER_MISSING, ticket.position());
        }
        long frozen = heldPlans.get(ringSlot.ticket());
        if (frozen == Long.MIN_VALUE || frozen != packedPlace(ticket.planSequence(), ticket.position())
            || !ascending(ticket.batch().worldId(), ticket.batch().domainId(), ticket.planSequence(),
                ticket.position())
            || holdsAnEarlierPlace(pairKey, ticket.planSequence(), ticket.position())) {
            // The place the plan froze into this ticket is judged here, before the room is filled and
            // before a line is stored: a terminal of a place an earlier reservation of the pair still
            // holds waits for that one, and a place the pair has already passed is refused. A refusal
            // leaves the ticket, its slot, its room and the order of the pair where they were.
            orderViolations++;
            return ticketRefusal(RejectCode.COMMIT_ORDER_VIOLATION, ticket.position());
        }
        FrozenDeclarations.RangeSeal range = null;
        if (identitySource.hasAnyRange()) {
            FrozenDeclarations.Seat seat = new FrozenDeclarations.Seat(ticket.batch().worldId(),
                ticket.batch().domainId(), ticket.planSequence(), ticket.position());
            range = identitySource.range(seat, ticket.identity().chunkPos());
            if (range == null && identitySource.hasRange(seat)) {
                // The seat published a range and this identity names no seal of its cell.
                return ticketRefusal(RejectCode.VERSION_MISMATCH, ticket.position());
            }
        }
        EffectStore.CapacityResult finished = effects.finalizeCapacity(ticket.effectSlot(),
            outcome.asEffect(ticket.identity().effectRef()));
        if (!finished.admitted()) {
            // The record outgrew the room that was promised for it: the item stays readable in the
            // store, the slot stays held and the log counts the fault instead of writing a line
            // whose record was never stored.
            integrityFaults++;
            return ticketRefusal(finished.code() == null ? RejectCode.QUEUE_CAP_EXCEEDED
                : finished.code(), ticket.position());
        }
        // The three terminals keep what the line can still claim: a published line carries the kind
        // it published, a partial one keeps its kind and says the reach of its effect is unknown, and
        // a failed one is recorded as the drop it is. A partial line is not a failed one: the effect
        // was entered, so no drop may be written for it.
        CommitTicket.Terminal terminal = outcome.terminal();
        Entry.Disposition disposition = switch (terminal) {
            case PUBLISHED -> dispositionOf(ticket.batch().kind());
            case PARTIAL -> Entry.Disposition.PARTIAL;
            case FAILED -> Entry.Disposition.DROPPED;
        };
        Batch.Kind recordedKind = terminal == CommitTicket.Terminal.FAILED
            ? Batch.Kind.DROP : ticket.batch().kind();
        Entry entry = new Entry(++sequence, tickIndex, ticket.planSequence(), ticket.position(),
            ticket.batch().worldId(), ticket.batch().domainId(), ticket.batch().nodeKey(), 0L,
            recordedKind, ticket.batch().expectedVersion(),
            ticket.batch().writeSetDigest(), ticket.batch().rows(), disposition, null, false,
            ticket.identity());
        CommitRing ring = ring(ticket.batch().worldId(), ticket.batch().domainId());
        CommitRing.Push push = store(ring, ringSlot.ticket(), entry);
        if (!push.stored()) {
            giveBack(ticket.identity().effectRef(), ringSlot);
            return ticketRefusal(push.code(), ticket.position());
        }
        consumeSlot(ringSlot);
        lastPlanOfRing.put(pairKey, ticket.planSequence());
        lastPositionOfRing.put(pairKey, ticket.position());
        noteStoredSeat(ticket.batch().worldId(), ticket.batch().domainId(), ticket.planSequence(),
            ticket.position());
        recordInstanceNamespace(pairKey, ticket.identity().instanceId(),
            instanceOf(ticket.identity(), range));
        switch (disposition) {
            case ACCEPTED -> accepted++;
            case MERGED -> merged++;
            case INTENT -> intents++;
            case PARTIAL -> partial++;
            case FAULT -> fault++;
            case RETRIED -> retried++;
            case DROPPED -> dropped++;
        }
        if (ticket.identity().schemaVersion() == SCHEMA_TYPED) {
            typedStored++;
        }
        ticketStored++;
        watermarks = Math.max(watermarks, ring.depth());
        return new Verdict(true, disposition, null, sequence, ticket.position());
    }

    /** Records an ordered run of clean tickets for the same pair under one EffectStore batch lock.
     * Falls back seamlessly to per-ticket {@link #recordTicket} if any row needs special handling. */
    public List<Verdict> recordTicketBatch(List<CommitTicket> batchTickets,
                                           List<CommitTicket.Outcome> batchOutcomes) {
        int count = batchTickets.size();
        if (count == 0) {
            return List.of();
        }
        if (count == 1 || effects == null || identitySource.hasAnyRange()) {
            List<Verdict> single = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                single.add(recordTicket(batchTickets.get(i), batchOutcomes.get(i)));
            }
            return single;
        }
        CommitTicket first = batchTickets.get(0);
        if (first == null || first.batch() == null) {
            List<Verdict> fallback = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                fallback.add(recordTicket(batchTickets.get(i), batchOutcomes.get(i)));
            }
            return fallback;
        }
        String worldId = first.batch().worldId();
        String domainId = first.batch().domainId();
        long planSeq = first.planSequence();
        String pairKey = key(worldId, domainId);
        // Fast pre-check: all tickets share pair & plan, are strictly ascending, and match held slots.
        boolean canFastBatch = true;
        int prevPos = Integer.MIN_VALUE;
        for (int i = 0; i < count; i++) {
            CommitTicket t = batchTickets.get(i);
            CommitTicket.Outcome o = batchOutcomes.get(i);
            if (t == null || o == null || t.logLifetime() != lifetime
                || t.effectSlot().storeId() != effects.storeId()
                || o.rows().size() != t.batch().rows()
                || t.planSequence() != planSeq
                || !worldId.equals(t.batch().worldId())
                || !domainId.equals(t.batch().domainId())) {
                canFastBatch = false;
                break;
            }
            RingSlot rs = t.ringSlot();
            RingSlot held = heldSlots.get(rs.ticket());
            if (held == null || !held.equals(rs) || held.lifetime() != lifetime
                || held.resetEpoch() != resetEpoch
                || !worldId.equals(rs.worldId()) || !domainId.equals(rs.domainId())) {
                canFastBatch = false;
                break;
            }
            int pos = t.position();
            long packed = packedPlace(planSeq, pos);
            if (heldPlans.get(rs.ticket()) != packed || pos <= prevPos) {
                canFastBatch = false;
                break;
            }
            prevPos = pos;
        }
        if (canFastBatch) {
            int firstPos = first.position();
            if (!ascending(worldId, domainId, planSeq, firstPos)
                || holdsAnEarlierPlace(pairKey, planSeq, firstPos)) {
                canFastBatch = false;
            } else {
                // Ensure no non-batch held place sits between firstPos and lastPos.
                HeldPlaceQueue places = heldPlaces.get(pairKey);
                if (places == null || !places.matchesPrefix(planSeq, batchTickets, count)) {
                    canFastBatch = false;
                }
            }
        }
        if (!canFastBatch) {
            List<Verdict> fallback = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                fallback.add(recordTicket(batchTickets.get(i), batchOutcomes.get(i)));
            }
            return fallback;
        }
        EffectStore.CapacitySlot[] effectSlots = new EffectStore.CapacitySlot[count];
        EffectStore.Effect[] terminalEffects = new EffectStore.Effect[count];
        for (int i = 0; i < count; i++) {
            CommitTicket t = batchTickets.get(i);
            effectSlots[i] = t.effectSlot();
            terminalEffects[i] = batchOutcomes.get(i).asEffect(t.identity().effectRef());
        }
        EffectStore.CapacityResult[] finalized = effects.finalizeCapacityBatch(effectSlots,
            terminalEffects, count);
        CommitRing ring = ring(worldId, domainId);
        HeldPlaceQueue places = heldPlaces.get(pairKey);
        Map<String, Map<Long, BitSet>> byDomain = storedSeats.computeIfAbsent(worldId,
            k -> new LinkedHashMap<>());
        Map<Long, BitSet> byPlan = byDomain.computeIfAbsent(domainId, k -> new LinkedHashMap<>());
        BitSet seats = byPlan.get(planSeq);
        if (seats == null) {
            if (!byPlan.isEmpty()) {
                byPlan.keySet().removeIf(plan -> plan < planSeq);
            }
            seats = new BitSet(Math.max(64, prevPos + 1));
            byPlan.put(planSeq, seats);
        }
        InstanceRing nsTable = instanceNamespaces.get(pairKey);
        if (nsTable == null) {
            nsTable = new InstanceRing();
            instanceNamespaces.put(pairKey, nsTable);
        }
        List<Verdict> verdicts = new ArrayList<>(count);
        int consumedCount = 0;
        int lastStoredPos = -1;
        boolean clearIfAll = places != null && places.size() == count;
        for (int i = 0; i < count; i++) {
            CommitTicket ticket = batchTickets.get(i);
            CommitTicket.Outcome outcome = batchOutcomes.get(i);
            EffectStore.CapacityResult finished = finalized[i];
            if (!finished.admitted()) {
                clearIfAll = false;
                integrityFaults++;
                verdicts.add(ticketRefusal(finished.code() == null ? RejectCode.QUEUE_CAP_EXCEEDED
                    : finished.code(), ticket.position()));
                // Stop batch fast-path if a capacity fault occurred; remaining finalized effects
                // should not happen in normal runs, fall back safely if needed.
                continue;
            }
            CommitTicket.Terminal terminal = outcome.terminal();
            Entry.Disposition disposition = switch (terminal) {
                case PUBLISHED -> dispositionOf(ticket.batch().kind());
                case PARTIAL -> Entry.Disposition.PARTIAL;
                case FAILED -> Entry.Disposition.DROPPED;
            };
            Batch.Kind recordedKind = terminal == CommitTicket.Terminal.FAILED
                ? Batch.Kind.DROP : ticket.batch().kind();
            Entry entry = new Entry(++sequence, tickIndex, planSeq, ticket.position(),
                worldId, domainId, ticket.batch().nodeKey(), 0L,
                recordedKind, ticket.batch().expectedVersion(),
                ticket.batch().writeSetDigest(), ticket.batch().rows(), disposition, null, false,
                ticket.identity());
            RingSlot ringSlot = ticket.ringSlot();
            CommitRing.Push push = store(ring, ringSlot.ticket(), entry);
            if (!push.stored()) {
                clearIfAll = false;
                giveBack(ticket.identity().effectRef(), ringSlot);
                verdicts.add(ticketRefusal(push.code(), ticket.position()));
                continue;
            }
            heldSlots.remove(ringSlot.ticket());
            long removedPlace = heldPlans.remove(ringSlot.ticket());
            if (!clearIfAll && removedPlace != Long.MIN_VALUE && places != null) {
                places.removeExactHead(removedPlace);
            }
            consumedCount++;
            lastStoredPos = ticket.position();
            seats.set(ticket.position());
            nsTable.putUnranged(ticket.identity());
            switch (disposition) {
                case ACCEPTED -> accepted++;
                case MERGED -> merged++;
                case INTENT -> intents++;
                case PARTIAL -> partial++;
                case FAULT -> fault++;
                case RETRIED -> retried++;
                case DROPPED -> dropped++;
            }
            if (ticket.identity().schemaVersion() == SCHEMA_TYPED) {
                typedStored++;
            }
            ticketStored++;
            verdicts.add(new Verdict(true, disposition, null, sequence, ticket.position()));
        }
        if (consumedCount > 0) {
            if (clearIfAll && consumedCount == count) {
                heldPlaces.remove(pairKey);
            } else if (places != null && places.isEmpty()) {
                heldPlaces.remove(pairKey);
            }
            reservationsConsumed += consumedCount;
            Integer slotCount = slotsByKey.get(pairKey);
            if (slotCount == null || slotCount <= consumedCount) {
                slotsByKey.remove(pairKey);
            } else {
                slotsByKey.put(pairKey, slotCount - consumedCount);
            }
            lowerFloor(pairKey);
            lastPlanOfRing.put(pairKey, planSeq);
            lastPositionOfRing.put(pairKey, lastStoredPos);
            watermarks = Math.max(watermarks, ring.depth());
        }
        return verdicts;
    }

    /** Zero-allocation fast batch recording for an all-PUBLISHED single-pair ascending batch.
     * Returns false without mutating state if any precondition is not met, so the caller can
     * transparently fall back to {@link #recordTicketBatch}. */
    boolean recordTicketBatchPublished(List<CommitTicket> batchTickets,
                                       List<CommitTicket.Outcome> batchOutcomes) {
        return recordTicketBatchPublished(batchTickets, batchOutcomes, false);
    }

    boolean recordTicketBatchPublished(List<CommitTicket> batchTickets,
                                       List<CommitTicket.Outcome> batchOutcomes,
                                       boolean consumeImmediately) {
        int count = batchTickets.size();
        if (count <= 1 || effects == null || identitySource.hasAnyRange()) {
            return false;
        }
        CommitTicket first = batchTickets.get(0);
        if (first == null || first.batch() == null || !first.lines().isEmpty()) {
            return false;
        }
        String worldId = first.worldId();
        String domainId = first.domainId();
        long planSeq = first.planSequence();
        long expectedStoreId = effects.storeId();
        String pairKey = key(worldId, domainId);
        int prevPos = Integer.MIN_VALUE;
        int firstPos = first.position();
        boolean contiguousPos = true;
        long firstSlotTicket = first.ringSlot() == null ? Long.MIN_VALUE : first.ringSlot().ticket();
        boolean contiguousSlotTickets = firstSlotTicket != Long.MIN_VALUE;
        Batch.Kind firstKind = first.batch().kind();
        boolean uniformKind = true;
        for (int i = 0; i < count; i++) {
            CommitTicket t = batchTickets.get(i);
            CommitTicket.Outcome o = batchOutcomes.get(i);
            if (t == null || o == null || o.terminal() != CommitTicket.Terminal.PUBLISHED
                || !t.lines().isEmpty()
                || t.logLifetime() != lifetime || t.planSequence() != planSeq
                || t.ringSlot() == null || t.effectSlot() == null
                || t.effectSlot().storeId() != expectedStoreId
                || o.rows().size() != t.batch().rows()
                || (t.worldId() != worldId && !worldId.equals(t.worldId()))
                || (t.domainId() != domainId && !domainId.equals(t.domainId()))) {
                return false;
            }
            RingSlot rs = t.ringSlot();
            if (contiguousSlotTickets && rs.ticket() != firstSlotTicket + i) {
                contiguousSlotTickets = false;
            }
            if (uniformKind && t.batch().kind() != firstKind) {
                uniformKind = false;
            }
            RingSlot held = heldSlots.get(rs.ticket());
            if (held == null || (held != rs && !held.equals(rs)) || held.lifetime() != lifetime
                || held.resetEpoch() != resetEpoch
                || (rs.worldId() != worldId && !worldId.equals(rs.worldId()))
                || (rs.domainId() != domainId && !domainId.equals(rs.domainId()))) {
                return false;
            }
            int pos = t.position();
            if (contiguousPos && pos != firstPos + i) {
                contiguousPos = false;
            }
            long packed = packedPlace(planSeq, pos);
            if (heldPlans.get(rs.ticket()) != packed || pos <= prevPos) {
                return false;
            }
            prevPos = pos;
        }
        if (!ascending(worldId, domainId, planSeq, firstPos)
            || holdsAnEarlierPlace(pairKey, planSeq, firstPos)) {
            return false;
        }
        HeldPlaceQueue places = heldPlaces.get(pairKey);
        if (places == null || !places.matchesPrefix(planSeq, batchTickets, count)) {
            return false;
        }
        CommitRing ring = ring(worldId, domainId);
        if (ring.depth() + count > ring.capacity()) {
            return false;
        }
        if (!effects.finalizeCapacityBatchFast(batchTickets, batchOutcomes, count,
            consumeImmediately)) {
            return false;
        }
        Map<String, Map<Long, BitSet>> byDomain = storedSeats.computeIfAbsent(worldId,
            k -> new LinkedHashMap<>());
        Map<Long, BitSet> byPlan = byDomain.computeIfAbsent(domainId, k -> new LinkedHashMap<>());
        BitSet seats = byPlan.get(planSeq);
        if (seats == null) {
            if (!byPlan.isEmpty()) {
                byPlan.keySet().removeIf(plan -> plan < planSeq);
            }
            seats = new BitSet(Math.max(64, prevPos + 1));
            byPlan.put(planSeq, seats);
        }
        InstanceRing nsTable = instanceNamespaces.get(pairKey);
        if (nsTable == null) {
            nsTable = new InstanceRing();
            instanceNamespaces.put(pairKey, nsTable);
        }
        boolean clearIfAll = places.size() == count;
        boolean bulkDropPlaces = !clearIfAll && places.canDropPrefix();
        if (contiguousSlotTickets) {
            heldSlots.removeContiguous(firstSlotTicket, count);
            heldPlans.removeContiguous(firstSlotTicket, count);
        }
        if (bulkDropPlaces) {
            places.dropPrefix(count);
        }
        if (contiguousPos) {
            seats.set(firstPos, firstPos + count);
        }
        Entry.Disposition uniformDisp = uniformKind ? dispositionOf(firstKind) : null;
        int lastStoredPos = -1;
        long seq = sequence;
        int typedDelta = 0;
        for (int i = 0; i < count; i++) {
            CommitTicket ticket = batchTickets.get(i);
            Batch batch = ticket.batch();
            Batch.Kind kind = uniformKind ? firstKind : batch.kind();
            Entry.Disposition disposition = uniformKind ? uniformDisp : dispositionOf(kind);
            Identity identity = ticket.identity();
            int pos = ticket.position();
            Entry entry = new Entry(++seq, tickIndex, planSeq, pos,
                worldId, domainId, batch.nodeKey(), 0L, kind, batch.expectedVersion(),
                batch.writeSetDigest(), batch.rows(), disposition, null, false, identity);
            if (!ring.pushFast(entry, lifetime, ringKey)) {
                throw new IllegalStateException("validated commit ring push failed");
            }
            if (!contiguousSlotTickets) {
                long slotTicket = ticket.ringSlot().ticket();
                heldSlots.remove(slotTicket);
                long removedPlace = heldPlans.remove(slotTicket);
                if (!clearIfAll && !bulkDropPlaces && removedPlace != Long.MIN_VALUE) {
                    places.removeExactHead(removedPlace);
                }
            } else if (!clearIfAll && !bulkDropPlaces) {
                places.removeExactHead(packedPlace(planSeq, pos));
            }
            lastStoredPos = pos;
            if (!contiguousPos) {
                seats.set(pos);
            }
            nsTable.putUnranged(identity);
            if (!uniformKind) {
                switch (disposition) {
                    case ACCEPTED -> accepted++;
                    case MERGED -> merged++;
                    case INTENT -> intents++;
                    case PARTIAL -> partial++;
                    case FAULT -> fault++;
                    case RETRIED -> retried++;
                    case DROPPED -> dropped++;
                }
            }
            if (identity.schemaVersion() == SCHEMA_TYPED) {
                typedDelta++;
            }
        }
        sequence = seq;
        typedStored += typedDelta;
        ticketStored += count;
        if (uniformKind) {
            switch (uniformDisp) {
                case ACCEPTED -> accepted += count;
                case MERGED -> merged += count;
                case INTENT -> intents += count;
                case PARTIAL -> partial += count;
                case FAULT -> fault += count;
                case RETRIED -> retried += count;
                case DROPPED -> dropped += count;
            }
        }
        if (clearIfAll) {
            heldPlaces.remove(pairKey);
        } else if (places.isEmpty()) {
            heldPlaces.remove(pairKey);
        }
        reservationsConsumed += count;
        Integer slotCount = slotsByKey.get(pairKey);
        if (slotCount == null || slotCount <= count) {
            slotsByKey.remove(pairKey);
        } else {
            slotsByKey.put(pairKey, slotCount - count);
        }
        lowerFloor(pairKey);
        lastPlanOfRing.put(pairKey, planSeq);
        lastPositionOfRing.put(pairKey, lastStoredPos);
        watermarks = Math.max(watermarks, ring.depth());
        return true;
    }

    /** Records one window ticket in seat order, one line per row, each with its own seat, identity,
     * slots and terminal; a failed row ends as its own dropped line and leaves its neighbours. */
    public List<Verdict> recordBatch(CommitTicket ticket, List<CommitTicket.Outcome> outcomes) {
        if (ticket == null || outcomes == null || outcomes.isEmpty()) {
            return List.of(ticketRefusal(RejectCode.COUNTER_MISSING,
                ticket == null ? -1 : ticket.position()));
        }
        if (outcomes.size() != (ticket.lines().isEmpty() ? 1 : ticket.lines().size())) {
            return List.of(ticketRefusal(RejectCode.VERSION_MISMATCH, ticket.position()));
        }
        if (ticket.lines().isEmpty()) {
            return List.of(recordTicket(ticket, outcomes.get(0)));
        }
        List<Verdict> verdicts = new ArrayList<>();
        for (int index = 0; index < ticket.lines().size(); index++) {
            // Batch rows use a disjoint id range: these transient handles only key the log's
            // per-ticket ledgers while a batch is recorded, and must never collide with a real
            // ticket id minted by the reservation holder.
            verdicts.add(recordTicket(ticket.lines().get(index).asTicket(
                -(ticket.ticketId() * 256L + index + 1L), ticket.logLifetime(), ticket.controller()),
                outcomes.get(index)));
        }
        return List.copyOf(verdicts);
    }

    /** Records the fault line of a ticket whose terminal record is not written: the frozen place, the
     * identity and the effect reference are kept, and the fault code is written with them. The room
     * the ticket holds is not released here; the holder gives it back after this line is stored. A
     * ticket of another log or store, or one whose slot this log no longer holds, is refused. */
    public Verdict recordFault(CommitTicket ticket, RejectCode code) {
        if (ticket == null || effects == null) {
            return ticketRefusal(RejectCode.COUNTER_MISSING, -1);
        }
        if (ticket.logLifetime() != lifetime || ticket.effectSlot().storeId() != effects.storeId()) {
            crossLogRefusals++;
            return ticketRefusal(RejectCode.COUNTER_MISSING, ticket.position());
        }
        RingSlot ringSlot = ticket.ringSlot();
        RingSlot held = heldSlots.get(ringSlot.ticket());
        if (held == null || !held.equals(ringSlot) || held.lifetime() != lifetime
            || held.resetEpoch() != resetEpoch) {
            staleTicketRefusals++;
            return ticketRefusal(RejectCode.COUNTER_MISSING, ticket.position());
        }
        String pairKey = key(ticket.batch().worldId(), ticket.batch().domainId());
        if (!ringSlot.worldId().equals(ticket.batch().worldId())
            || !ringSlot.domainId().equals(ticket.batch().domainId())) {
            crossLogRefusals++;
            return ticketRefusal(RejectCode.COUNTER_MISSING, ticket.position());
        }
        long frozen = heldPlans.get(ringSlot.ticket());
        if (frozen == Long.MIN_VALUE || frozen != packedPlace(ticket.planSequence(), ticket.position())
            || !ascending(ticket.batch().worldId(), ticket.batch().domainId(), ticket.planSequence(),
                ticket.position())
            || holdsAnEarlierPlace(pairKey, ticket.planSequence(), ticket.position())) {
            orderViolations++;
            return ticketRefusal(RejectCode.COMMIT_ORDER_VIOLATION, ticket.position());
        }
        FrozenDeclarations.RangeSeal range = null;
        if (identitySource.hasAnyRange()) {
            FrozenDeclarations.Seat seat = new FrozenDeclarations.Seat(ticket.batch().worldId(),
                ticket.batch().domainId(), ticket.planSequence(), ticket.position());
            range = identitySource.range(seat, ticket.identity().chunkPos());
            if (range == null && identitySource.hasRange(seat)) {
                return ticketRefusal(RejectCode.VERSION_MISMATCH, ticket.position());
            }
        }
        RejectCode faultCode = code == null ? RejectCode.COUNTER_MISSING : code;
        Entry entry = new Entry(++sequence, tickIndex, ticket.planSequence(), ticket.position(),
            ticket.batch().worldId(), ticket.batch().domainId(), ticket.batch().nodeKey(), 0L,
            ticket.batch().kind(), ticket.batch().expectedVersion(), ticket.batch().writeSetDigest(),
            ticket.batch().rows(), Entry.Disposition.FAULT, faultCode, false, ticket.identity());
        CommitRing ring = ring(ticket.batch().worldId(), ticket.batch().domainId());
        CommitRing.Push push = store(ring, ringSlot.ticket(), entry);
        if (!push.stored()) {
            // No fault line was stored, so the ticket keeps its slot and its room.
            return ticketRefusal(push.code(), ticket.position());
        }
        consumeSlot(ringSlot);
        lastPlanOfRing.put(pairKey, ticket.planSequence());
        lastPositionOfRing.put(pairKey, ticket.position());
        noteStoredSeat(ticket.batch().worldId(), ticket.batch().domainId(), ticket.planSequence(),
            ticket.position());
        recordInstanceNamespace(pairKey, ticket.identity().instanceId(),
            instanceOf(ticket.identity(), range));
        fault++;
        ticketStored++;
        watermarks = Math.max(watermarks, ring.depth());
        return new Verdict(true, Entry.Disposition.FAULT, faultCode, sequence, ticket.position());
    }

    /** Whether this instance number is already held by another lifecycle, chunk or published state.
     * Read-only: it counts nothing, and it is asked before a reservation is taken. */
    public boolean instanceCollision(String worldId, String domainId, Identity identity) {
        return instanceCollision(worldId, domainId, identity, null);
    }

    /** The same question for a range line: the mapping is the lifecycle and the two range folds. */
    public boolean instanceCollision(String worldId, String domainId, Identity identity,
                                     FrozenDeclarations.RangeSeal range) {
        InstanceBinding held = lookupInstanceNamespace(key(worldId, domainId), identity.instanceId());
        return held != null && !held.equals(instanceOf(identity, range));
    }

    private InstanceBinding lookupInstanceNamespace(String pairKey, long instanceId) {
        InstanceRing table = instanceNamespaces.get(pairKey);
        return table == null ? null : table.get(instanceId);
    }

    private void recordInstanceNamespace(String pairKey, long instanceId, InstanceBinding instance) {
        InstanceRing table = instanceNamespaces.get(pairKey);
        if (table == null) {
            table = new InstanceRing();
            instanceNamespaces.put(pairKey, table);
        }
        table.put(instanceId, instance);
    }

    /** Holds the freeze, and for a range line the seal, while the line waits unread. */
    private void owe(FrozenDeclarations sealed, FrozenDeclarations.RangeSeal range) {
        IdentityWitness.Obligation held = identitySource.oblige(sealed);
        if (range != null) {
            held = IdentityWitness.combine(held, identitySource.oblige(range));
        }
        if (held != null && held != IdentityWitness.Obligation.NONE) {
            unread.add(held);
        }
    }

    void holdUnread(IdentityWitness.Obligation held) {
        if (held != null && held != IdentityWitness.Obligation.NONE) {
            unread.add(held);
        }
    }

    private void settleUnread() {
        for (IdentityWitness.Obligation held : unread) {
            held.settle();
        }
        unread.clear();
    }

    public int unreadObligations() {
        return unread.size();
    }

    private Verdict ticketRefusal(RejectCode code, int position) {
        ticketRefused++;
        return new Verdict(false, Entry.Disposition.DROPPED, code, sequence, position);
    }

    /** Hands out one ring slot of a pair before it is stored in; the pair has that much less room
     * while the slot is held, and {@link #releaseSlot} gives it back. */
    public RingSlot reserveSlot(String worldId, String domainId) {
        return reserveSlot(worldId, domainId, null);
    }

    /** The same, with the place the frozen plan gave the line that will fill the slot. While such a
     * slot is held the plain path may not carry the pair's order onto that place or past it. */
    public RingSlot reserveSlot(String worldId, String domainId, long planSequence, int position) {
        return reserveSlot(worldId, domainId, new long[] {planSequence, position});
    }

    private RingSlot reserveSlot(String worldId, String domainId, long[] plan) {
        CommitRing ring = ring(worldId, domainId);
        if (freeSlots(ring) <= 0) {
            reservationRefusals++;
            return null;
        }
        if (plan != null && !ascending(worldId, domainId, plan[0], (int) plan[1])) {
            // A place the pair has already passed can never be written: a slot held for it could only
            // end in a refusal, so none is handed out.
            reservationRefusals++;
            return null;
        }
        RingSlot slot = new RingSlot(worldId, domainId, ++slotTickets, lifetime, resetEpoch);
        heldSlots.put(slot.ticket(), slot);
        String pairKey = key(worldId, domainId);
        slotsByKey.merge(pairKey, 1, Integer::sum);
        if (plan != null) {
            long place = packedPlace(plan[0], (int) plan[1]);
            heldPlans.put(slot.ticket(), place);
            heldPlaces.computeIfAbsent(pairKey, pair -> new HeldPlaceQueue())
                .addOne(place);
            raiseFloor(pairKey, plan[0], (int) plan[1]);
        }
        reservationsTaken++;
        return slot;
    }

    /** Reserves one slot for each place of one pair in one step: room for every slot at once, every
     * place rising above the stored watermark and neither held nor repeated, all or nothing. This is
     * stricter than one {@link #reserveSlot(String, String, long, int)} per place, whose caller owns
     * the held and repeated checks and the per-row counts; a refused run counts nothing here. */
    public List<RingSlot> reserveSlots(String worldId, String domainId, long planSequence,
                                       List<Integer> positions) {
        if (positions == null || positions.isEmpty()) {
            return List.of();
        }
        int len = positions.size();
        int[] raw = new int[len];
        for (int i = 0; i < len; i++) {
            raw[i] = positions.get(i);
        }
        RingSlot[] reserved = reserveSlotsArray(worldId, domainId, planSequence, raw, len);
        if (reserved == null) {
            return null;
        }
        return java.util.Arrays.asList(reserved);
    }

    RingSlot[] reserveSlotsArray(String worldId, String domainId, long planSequence,
                                 int[] positions, int len) {
        if (len == 0) {
            return new RingSlot[0];
        }
        String pairKey = key(worldId, domainId);
        CommitRing ring = ring(worldId, domainId);
        if (freeSlots(ring) < len) {
            return null;
        }
        HeldPlaceQueue places = heldPlaces.get(pairKey);
        boolean strictlyAscending = true;
        int prevPosition = Integer.MIN_VALUE;
        for (int i = 0; i < len; i++) {
            int pos = positions[i];
            if (pos <= prevPosition) {
                strictlyAscending = false;
                break;
            }
            prevPosition = pos;
        }
        if (strictlyAscending) {
            int firstPos = positions[0];
            if (!ascending(worldId, domainId, planSequence, firstPos)) {
                return null;
            }
            if (places != null && !places.isEmpty()
                && places.lastLongKey() >= packedPlace(planSequence, firstPos)) {
                for (int i = 0; i < len; i++) {
                    if (places.containsKey(packedPlace(planSequence, positions[i]))) {
                        return null;
                    }
                }
            }
        } else {
            LongOpenHashSet seen = new LongOpenHashSet(Math.max(16, len * 2));
            for (int i = 0; i < len; i++) {
                int position = positions[i];
                long place = packedPlace(planSequence, position);
                if (!ascending(worldId, domainId, planSequence, position)
                    || (places != null && places.containsKey(place))
                    || !seen.add(place)) {
                    return null;
                }
            }
        }
        RingSlot[] slots = new RingSlot[len];
        HeldPlaceQueue tree = heldPlaces.computeIfAbsent(pairKey,
            pair -> new HeldPlaceQueue());
        if (scratchReservePlaces.length < len) {
            scratchReservePlaces = new long[len];
        }
        long[] packedPlaces = scratchReservePlaces;
        long baseTicket = slotTickets + 1L;
        slotTickets += len;
        int floorPosition = Integer.MAX_VALUE;
        for (int i = 0; i < len; i++) {
            int position = positions[i];
            slots[i] = new RingSlot(worldId, domainId, baseTicket + i, lifetime, resetEpoch);
            packedPlaces[i] = packedPlace(planSequence, position);
            if (position < floorPosition) {
                floorPosition = position;
            }
        }
        heldSlots.putContiguous(baseTicket, slots, len);
        heldPlans.putContiguous(baseTicket, packedPlaces, len);
        if (strictlyAscending) {
            tree.addAscendingBatch(packedPlaces, len);
        } else {
            for (int i = 0; i < len; i++) {
                tree.addOne(packedPlaces[i]);
            }
        }
        slotsByKey.merge(pairKey, len, Integer::sum);
        raiseFloor(pairKey, planSequence, floorPosition);
        reservationsTaken += len;
        return slots;
    }

    /** Whether a line of this place still rises above what the pair has taken. Read-only: it counts
     * nothing and takes no slot, so a caller that reserves can tell a place that is gone from a ring
     * that has no room. */
    public boolean placeAscending(String worldId, String domainId, long planSequence, int position) {
        return ascending(worldId, domainId, planSequence, position);
    }

    /** Whether a line of this place was already stored by the pair. Read-only: a stored line
     * consumes its seat, so a reservation for the same place can only end in a refusal. */
    public boolean placeSpent(String worldId, String domainId, long planSequence, int position) {
        String key = key(worldId, domainId);
        Long plan = lastPlanOfRing.get(key);
        Integer lastPosition = lastPositionOfRing.get(key);
        if (plan == null || lastPosition == null) {
            return false;
        }
        return planSequence < plan || (planSequence == plan && position <= lastPosition);
    }

    /** Whether any seat is currently recorded as stored for this exact plan of the pair. */
    public boolean hasStoredSeatsForPlan(String worldId, String domainId, long planSequence) {
        Map<String, Map<Long, BitSet>> byDomain = storedSeats.get(worldId);
        if (byDomain == null) {
            return false;
        }
        Map<Long, BitSet> byPlan = byDomain.get(domainId);
        if (byPlan == null) {
            return false;
        }
        BitSet seats = byPlan.get(planSequence);
        return seats != null && !seats.isEmpty();
    }

    /** Whether one exact seat already carries a stored line. Unlike the pair's watermark this is not
     * raised by a line at a later place, so a declared prefix is not read as done by a gap. */
    public boolean seatStored(String worldId, String domainId, long planSequence, int position) {
        if (position < 0) {
            return false;
        }
        Map<String, Map<Long, BitSet>> byDomain = storedSeats.get(worldId);
        if (byDomain == null) {
            return false;
        }
        Map<Long, BitSet> byPlan = byDomain.get(domainId);
        if (byPlan == null) {
            return false;
        }
        BitSet seats = byPlan.get(planSequence);
        return seats != null && seats.get(position);
    }

    /** Records one stored seat and drops the plan history this pair no longer reports into. */
    private void noteStoredSeat(String worldId, String domainId, long planSequence, int position) {
        if (position < 0) {
            return;
        }
        Map<String, Map<Long, BitSet>> byDomain = storedSeats.get(worldId);
        if (byDomain == null) {
            byDomain = new LinkedHashMap<>();
            storedSeats.put(worldId, byDomain);
        }
        Map<Long, BitSet> byPlan = byDomain.get(domainId);
        if (byPlan == null) {
            byPlan = new LinkedHashMap<>();
            byDomain.put(domainId, byPlan);
        }
        BitSet seats = byPlan.get(planSequence);
        if (seats == null) {
            if (!byPlan.isEmpty()) {
                byPlan.keySet().removeIf(plan -> plan < planSequence);
            }
            seats = new BitSet(Math.max(64, position + 1));
            byPlan.put(planSequence, seats);
        }
        seats.set(position);
    }

    /** Read-only snapshot of one pair's lookup tables during a single inspect batch. */
    final class BatchPairState {
        private final InstanceRing instanceRing;
        private final long maxRecordedInstanceId;
        private final boolean hasLast;
        private final long lastPlan;
        private final int lastPosition;
        private final HeldPlaceQueue held;
        private final boolean hasHeld;
        private final long lastHeldPlace;

        private BatchPairState(InstanceRing instanceRing, Long plan, Integer pos,
                               HeldPlaceQueue held) {
            this.instanceRing = instanceRing;
            this.maxRecordedInstanceId = instanceRing == null
                ? Long.MIN_VALUE : instanceRing.maxRecordedInstanceId;
            this.hasLast = plan != null && pos != null;
            this.lastPlan = this.hasLast ? plan : Long.MIN_VALUE;
            this.lastPosition = this.hasLast ? pos : Integer.MIN_VALUE;
            this.held = held;
            this.hasHeld = held != null && !held.isEmpty();
            this.lastHeldPlace = this.hasHeld ? held.lastLongKey() : Long.MIN_VALUE;
        }

        boolean instanceCollides(Identity identity) {
            if (instanceRing == null) {
                return false;
            }
            long id = identity.instanceId();
            if (id > maxRecordedInstanceId) {
                return false;
            }
            InstanceBinding existing = instanceRing.get(id);
            return existing != null && !existing.matchesUnranged(identity);
        }

        boolean placeAscending(long planSequence, int position) {
            if (!hasLast || planSequence > lastPlan) {
                return true;
            }
            return planSequence == lastPlan && position >= lastPosition;
        }

        boolean placeSpent(long planSequence, int position) {
            if (!hasLast) {
                return false;
            }
            return planSequence < lastPlan || (planSequence == lastPlan && position <= lastPosition);
        }

        long maxRecordedInstanceId() {
            return maxRecordedInstanceId;
        }

        boolean hasHeldAtOrAfter(long planSequence, int firstPosition) {
            return hasHeld && (firstPosition < 0
                || packedPlace(planSequence, firstPosition) <= lastHeldPlace);
        }

        boolean placeHeld(long planSequence, int position) {
            if (!hasHeld) {
                return false;
            }
            long place = packedPlace(planSequence, position);
            return place <= lastHeldPlace && held.containsKey(place);
        }
    }

    BatchPairState batchPairState(String worldId, String domainId) {
        String pairKey = key(worldId, domainId);
        return new BatchPairState(instanceNamespaces.get(pairKey), lastPlanOfRing.get(pairKey),
            lastPositionOfRing.get(pairKey), heldPlaces.get(pairKey));
    }

    boolean placesRunnableBatch(String worldId, String domainId, long planSequence,
                                List<CommitTicket> batch) {
        long[] floor = reservedFloors.get(key(worldId, domainId));
        if (floor == null) {
            return true;
        }
        if (floor[0] != planSequence) {
            return false;
        }
        long floorPos = floor[1];
        boolean overlap = overlappingBegins;
        for (int i = 0; i < batch.size(); i++) {
            int pos = batch.get(i).position();
            if (pos != floorPos && !(overlap && floorPos < pos)) {
                return false;
            }
        }
        return true;
    }

    /** O(1) runnability check for a strictly ascending batch starting at {@code firstPos}. */
    boolean placesRunnableAscending(String worldId, String domainId, long planSequence,
                                    int firstPos, int count) {
        long[] floor = reservedFloors.get(key(worldId, domainId));
        if (floor == null) {
            return true;
        }
        if (floor[0] != planSequence) {
            return false;
        }
        long floorPos = floor[1];
        if (overlappingBegins) {
            return firstPos >= floorPos;
        }
        return count == 1 && firstPos == floorPos;
    }

    /** Whether a reservation of the pair already holds this place. A seat is handed out once, so a
     * second reservation for the same place would run an effect whose line the log cannot take. */
    public boolean placeHeld(String worldId, String domainId, long planSequence, int position) {
        HeldPlaceQueue places = heldPlaces.get(key(worldId, domainId));
        return places != null && places.containsKey(packedPlace(planSequence, position));
    }

    /** Whether this place may start its side effect: no reservation of the pair holds a place before
     * it. Read-only, like the check above.
     *
     * <p>The floor is the earliest place a held reservation carries. The default rule starts only that
     * earliest place, so the begin order is the seat order one place at a time. {@link #overlappingBegins}
     * lets a later place start while an earlier one is still running, which is what a body window
     * needs; it never lets a place start when an earlier held place exists, and it never touches the
     * terminal order: {@link #holdsAnEarlierPlace} still refuses a terminal whose earlier place is
     * held. Begin may overlap, finish may not. */
    public boolean placeRunnable(String worldId, String domainId, long planSequence, int position) {
        long[] floor = reservedFloors.get(key(worldId, domainId));
        if (floor == null) {
            return true;
        }
        if (floor[0] != planSequence) {
            return false;
        }
        return floor[1] == position || (overlappingBegins && floor[1] < position);
    }

    /** Lets the begin of a place overlap a held earlier place; off keeps the one-place-at-a-time rule.
     * Set once when the log is built for a batch that declares the body window. */
    public void setOverlappingBegins(boolean value) {
        this.overlappingBegins = value;
    }

    /** The incarnation of one world this log currently holds, or {@link #NO_WORLD_EPOCH} while it
     * holds none. Read-only: nothing is counted and no state is touched. */
    public long worldEpochOf(String worldId) {
        Long epoch = worldId == null ? null : worldEpochs.get(worldId);
        return epoch == null ? NO_WORLD_EPOCH : epoch;
    }

    /** Starts a new incarnation of one world under the next generation this log mints, and returns
     * it; {@link #NO_WORLD_EPOCH} means no boundary was started. */
    public long beginWorldIncarnation(String worldId) {
        if (worldId == null || worldId.isEmpty()) {
            return NO_WORLD_EPOCH;
        }
        long next = worldEpochOf(worldId) + 1L;
        return beginWorldIncarnation(worldId, next) ? next : NO_WORLD_EPOCH;
    }

    /** Starts a new incarnation of one world at the given generation. A generation that is not live
     * or does not rise above the one this log holds is refused and changes nothing, so a repeated
     * call is no boundary. The boundary clears only that world's rings, and the order, instance and
     * held-slot memory of its pairs: the new incarnation starts at its own lower places, while the
     * other worlds and the log's lifecycle are untouched. The ring key stays (world, domain): this is
     * a reset boundary of that world's state, not a ring-key expansion, so the two incarnations never
     * share a ring at the same time. Like every other control operation, it is confined to the owner
     * thread that serves the world. */
    public boolean beginWorldIncarnation(String worldId, long worldEpoch) {
        if (worldId == null || worldId.isEmpty() || !liveWorldEpoch(worldEpoch)
            || worldEpoch <= worldEpochOf(worldId)) {
            return false;
        }
        if (holdsSlotOf(worldId)) {
            // A reservation of this world is still in flight: its side effect may be running and its
            // room is promised. The boundary is a safe point, so it waits for that ticket to end.
            return false;
        }
        clearWorld(worldId);
        worldEpochs.put(worldId, worldEpoch);
        return true;
    }

    /** Whether one world holds a ring slot right now: a reserved place whose line is not stored yet
     * belongs to the incarnation that granted it and keeps that incarnation's boundary from ending. */
    private boolean holdsSlotOf(String worldId) {
        for (RingSlot held : heldSlots.values()) {
            if (held.worldId().equals(worldId)) {
                return true;
            }
        }
        return false;
    }

    /** Drops everything this log holds for one world alone. What the world's rings still carried is
     * read first so the records its typed lines pointed at are copied and released, and their read
     * obligations end with the next traversal; the steps themselves are not kept, because the
     * incarnation they came from ended at this boundary. */
    private void clearWorld(String worldId) {
        List<String> pairKeys = new ArrayList<>();
        for (CommitRing ring : rings.values()) {
            if (ring.worldId().equals(worldId)) {
                pairKeys.add(ring.key());
            }
        }
        for (RingSlot slot : heldSlots.values()) {
            if (slot.worldId().equals(worldId)) {
                String pairKey = key(slot.worldId(), slot.domainId());
                if (!pairKeys.contains(pairKey)) {
                    pairKeys.add(pairKey);
                }
            }
        }
        for (String pairKey : pairKeys) {
            CommitRing ring = rings.remove(pairKey);
            if (ring != null) {
                drainRing(ring);
                ring.reset(clear(ring));
            }
            lastPlanOfRing.remove(pairKey);
            lastPositionOfRing.remove(pairKey);
            reservedFloors.remove(pairKey);
            slotsByKey.remove(pairKey);
            heldPlaces.remove(pairKey);
        }
        List<Long> slotTickets = new ArrayList<>();
        for (RingSlot slot : heldSlots.values()) {
            if (slot.worldId().equals(worldId)) {
                slotTickets.add(slot.ticket());
            }
        }
        for (Long ticket : slotTickets) {
            heldSlots.remove(ticket);
            heldPlans.remove(ticket);
        }
        storedSeats.remove(worldId);
        instanceNamespaces.keySet().removeIf(instanceKey ->
            pairKeys.stream().anyMatch(pairKey -> instanceKey.startsWith(pairKey + "/")));
    }

    /** Reads one ring before it is cleared, copying and releasing the record of every typed line. */
    private void drainRing(CommitRing ring) {
        RingAuthority permission = read(ring);
        Entry entry;
        while ((entry = ring.pop(permission)) != null) {
            if (entry.identity().effectRef() != NO_EFFECT) {
                typedStep(entry);
            }
        }
    }

    private void raiseFloor(String key, long planSequence, int position) {
        long[] floor = reservedFloors.get(key);
        if (floor == null) {
            reservedFloors.put(key, new long[] {planSequence, position});
        } else if (planSequence < floor[0]
            || (planSequence == floor[0] && position < floor[1])) {
            floor[0] = planSequence;
            floor[1] = position;
        }
    }

    private void lowerFloor(String key) {
        HeldPlaceQueue places = heldPlaces.get(key);
        if (places == null || places.isEmpty()) {
            reservedFloors.remove(key);
        } else {
            long first = places.firstLongKey();
            long[] floor = reservedFloors.get(key);
            if (floor == null) {
                reservedFloors.put(key, new long[] {first >> 32, (int) first});
            } else {
                floor[0] = first >> 32;
                floor[1] = (int) first;
            }
        }
    }

    /** Gives back a slot that was not filled, answered against the whole handle this log saved: a
     * handle of another log, pair or lifecycle is not a slot of this one. */
    public boolean releaseSlot(RingSlot slot) {
        if (slot == null) {
            return false;
        }
        RingSlot held = heldSlots.get(slot.ticket());
        if (held == null || !held.equals(slot) || held.lifetime() != lifetime
            || held.resetEpoch() != resetEpoch) {
            return false;
        }
        heldSlots.remove(held.ticket());
        dropHeld(held);
        reservationsReleased++;
        return true;
    }

    /** Fills a held slot with the line that was reserved for it. */
    private void consumeSlot(RingSlot slot) {
        RingSlot held = heldSlots.get(slot.ticket());
        if (held == null || !held.equals(slot)) {
            return;
        }
        heldSlots.remove(held.ticket());
        dropHeld(held);
        reservationsConsumed++;
    }

    /** Drops the room one saved slot held, by the pair the log saved with it. */
    private void dropHeld(RingSlot held) {
        String key = key(held.worldId(), held.domainId());
        Integer count = slotsByKey.get(key);
        if (count == null || count <= 1) {
            slotsByKey.remove(key);
        } else {
            slotsByKey.put(key, count - 1);
        }
        long place = heldPlans.remove(held.ticket());
        if (place != Long.MIN_VALUE) {
            HeldPlaceQueue places = heldPlaces.get(key);
            if (places != null) {
                places.removeOne(place);
                if (places.isEmpty()) {
                    heldPlaces.remove(key);
                }
            }
        }
        lowerFloor(key);
    }

    /** Gives back the record and the ring slot of a line that is not stored after all. */
    private void giveBack(long effectRef, RingSlot slot) {
        effects.unpin(effectRef);
        effects.evict(effectRef);
        releaseSlot(slot);
    }

    private int freeSlots(CommitRing ring) {
        return ring.capacity() - ring.depth() - slotsByKey.getOrDefault(ring.key(), 0);
    }

    private Verdict typedRefusal(RejectCode code, int position) {
        typedRefused++;
        return new Verdict(false, Entry.Disposition.DROPPED, code, sequence, position);
    }

    /** The one place the cross-run logical key of a verified seat is rebuilt, read by all three
     * sites; a seat the table wrote nothing for is answered with null and never with an empty key. */
    public static IdentityWitness.LogicalKey logicalKeyOf(FrozenDeclarations.Entry entry) {
        if (entry == null || entry.seat() == null) {
            return null;
        }
        return new IdentityWitness.LogicalKey(entry.seat().worldId(), entry.seat().domainId(),
            entry.nodeKey(), entry.role(), entry.packedChunkPos(), entry.targetStatus());
    }

    /** The same key read from the line: its artefact columns and the rank the frozen order gave it. */
    public static IdentityWitness.LogicalKey logicalKeyOf(String worldId, String domainId,
                                                          String nodeKey, int role,
                                                          Identity identity) {
        if (identity == null) {
            return null;
        }
        return new IdentityWitness.LogicalKey(worldId, domainId, nodeKey, role, identity.chunkPos(),
            identity.targetStatus());
    }

    /** The range key of one seal as its witness carries it, folds included. */
    public static IdentityWitness.LogicalKey logicalKeyOf(FrozenDeclarations.RangeSeal range) {
        if (range == null || range.seat() == null) {
            return null;
        }
        return IdentityWitness.LogicalKey.ranged(range.seat().worldId(), range.seat().domainId(),
            range.nodeKey(), range.role(), range.spaceDigest(), range.statusMapDigest());
    }

    /** The same key rebuilt with both folds recomputed from the cells and the status map. */
    public static IdentityWitness.LogicalKey logicalKeyOfRange(String worldId, String domainId,
                                                               String nodeKey, int role,
                                                               FrozenDeclarations.RangeSeal range) {
        if (range == null) {
            return null;
        }
        return IdentityWitness.LogicalKey.ranged(worldId, domainId, nodeKey, role,
            RangeDigests.spaceDigest(range.cells()),
            RangeDigests.statusMapDigest(range.statuses()));
    }

    /** One instance number names one instance in one log: its lifecycle, the chunk it publishes and
     * the state it publishes there (or the range folds for a range line). */
    private static InstanceBinding instanceOf(Identity identity, FrozenDeclarations.RangeSeal range) {
        CommitNamespaces.Namespace prod = identity.producer();
        CommitNamespaces.Namespace ctrl = identity.controller();
        if (range == null) {
            return new InstanceBinding(prod.ownerId(), prod.lifetime(), prod.resetEpoch(),
                ctrl.ownerId(), ctrl.lifetime(), ctrl.resetEpoch(),
                identity.chunkPos(), identity.targetStatus(), null, null);
        }
        return new InstanceBinding(prod.ownerId(), prod.lifetime(), prod.resetEpoch(),
            ctrl.ownerId(), ctrl.lifetime(), ctrl.resetEpoch(),
            0L, null, range.spaceDigest(), range.statusMapDigest());
    }

    private static Entry.Disposition dispositionOf(Batch.Kind kind) {
        return switch (kind) {
            case APPLY -> Entry.Disposition.ACCEPTED;
            case MERGE -> Entry.Disposition.MERGED;
            case INTENT -> Entry.Disposition.INTENT;
            case RETRY -> Entry.Disposition.RETRIED;
            case DROP -> Entry.Disposition.DROPPED;
        };
    }

    private TypedStep typedStep(Entry entry) {
        long effectRef = entry.identity().effectRef();
        EffectStore.Recorded record = effects == null ? null : effects.record(effectRef);
        if (record == null) {
            effectMissingSteps++;
        } else {
            // The full normalized record is copied here, before the reference the line held is
            // released: a reader of the replay never needs the store to still be holding it.
            effects.unpin(effectRef);
        }
        return new TypedStep(entry.planSequence(), entry.position(), entry.writeSetDigest(),
            entry.worldId(), entry.domainId(), entry.nodeKey(), entry.expectedVersion(), entry.rows(),
            entry.identity(), entry.disposition(), record);
    }

    /** Whether this place is at or past the floor a reservation of the pair holds. The floor is the
     * earliest place a held reservation carries, and a plain or versioned line stays strictly before
     * it; with nothing held there is no floor and nothing here reads. */
    private boolean crossesReservedFloor(String pairKey, long planSequence, long position) {
        long[] floor = reservedFloors.get(pairKey);
        return floor != null && (planSequence > floor[0]
            || (planSequence == floor[0] && position >= floor[1]));
    }

    /** Whether a reservation of this pair still holds a place before this one. Only the earliest
     * place the pair holds may end, so the terminal of a later place waits for it instead of writing
     * past it and leaving the ring in an order the plan never gave. */
    private boolean holdsAnEarlierPlace(String pairKey, long planSequence, int position) {
        long[] floor = reservedFloors.get(pairKey);
        return floor != null && (floor[0] < planSequence
            || (floor[0] == planSequence && floor[1] < position));
    }

    private boolean ascending(String worldId, String domainId, long planSequence, long position) {
        String key = key(worldId, domainId);
        Long plan = lastPlanOfRing.get(key);
        Integer lastPosition = lastPositionOfRing.get(key);
        if (plan == null || lastPosition == null) {
            return true;
        }
        if (planSequence > plan) {
            return true;
        }
        return planSequence == plan && position >= lastPosition;
    }

    private CommitRing ring(String worldId, String domainId) {
        return rings.computeIfAbsent(key(worldId, domainId),
            key -> new CommitRing(worldId, domainId, ringCapacity.getAsInt(), lifetime, ringKey));
    }

    /** The one place a ring is filled: the permission is looked up and spent in the same call, so
     * a line the log refused to admit takes no entry with it. */
    private CommitRing.Push store(CommitRing ring, long slotTicket, Entry entry) {
        return ring.push(entry, fill(ring, slotTicket));
    }

    /** A permission to fill one ring, minted only while the reservation it names is this log's, of
     * this pair and lifecycle; every mint is spent by the push in the same call. */
    private RingAuthority fill(CommitRing ring, long slotTicket) {
        if (slotTicket == 0L) {
            // The plain path is admitted by the room check that precedes it, and the mint repeats it
            // rather than trusting the caller: a line that was never admitted gets no permission.
            return freeSlots(ring) > 0 ? mint(ring, 0L) : null;
        }
        RingSlot held = heldSlots.get(slotTicket);
        if (held == null || held.lifetime() != lifetime || held.resetEpoch() != resetEpoch
            || !ring.worldId().equals(held.worldId()) || !ring.domainId().equals(held.domainId())) {
            return null;
        }
        return mint(ring, slotTicket);
    }

    private RingAuthority mint(CommitRing ring, long slotTicket) {
        return new RingAuthority(RingAuthority.Kind.FILL, lifetime, ring.ringId(), ring.worldId(),
            ring.domainId(), slotTicket, ringKey);
    }

    private RingAuthority read(CommitRing ring) {
        return new RingAuthority(RingAuthority.Kind.READ, lifetime, ring.ringId(), ring.worldId(),
            ring.domainId(), 0L, ringKey);
    }

    private RingAuthority clear(CommitRing ring) {
        return new RingAuthority(RingAuthority.Kind.CLEAR, lifetime, ring.ringId(), ring.worldId(),
            ring.domainId(), 0L, ringKey);
    }

    /** One (plan sequence, position) place as a single ordered key: the plan in the high half and
     * the position in the low half, so the natural order of the packed values is the place order. */
    private static long packedPlace(long planSequence, int position) {
        return (planSequence << 32) | (position & 0xffffffffL);
    }

    /** The pair ids of one memoized key; the three fields are written together and never changed. */
    private record PairKey(String worldId, String domainId, String key) {
    }

    private String key(String worldId, String domainId) {
        PairKey last = lastPairKey;
        if (last != null && last.worldId().equals(worldId) && last.domainId().equals(domainId)) {
            return last.key();
        }
        String built = worldId + "/" + domainId;
        lastPairKey = new PairKey(worldId, domainId, built);
        return built;
    }

    private static long fold(long hash, String text) {
        long value = hash;
        for (int index = 0; index < text.length(); index++) {
            value ^= text.charAt(index);
            value *= PRIME;
        }
        return value;
    }

    /** The terminal projection of the lifecycle that ended at the last reset: what the rings still
     * carried then, with the records copied. A further reset replaces it instead of piling up. */
    public SchemaReplay lastResetTyped() {
        return lastReset;
    }

    private SchemaReplay drain() {
        List<Entry.Step> plain = new ArrayList<>();
        List<TypedStep> typed = new ArrayList<>();
        List<String> keys = new ArrayList<>(rings.keySet());
        keys.sort(String::compareTo);
        for (String key : keys) {
            CommitRing ring = rings.get(key);
            RingAuthority permission = read(ring);
            Entry entry;
            while ((entry = ring.pop(permission)) != null) {
                if (entry.identity().effectRef() != NO_EFFECT) {
                    typed.add(typedStep(entry));
                } else {
                    plain.add(entry.step());
                }
            }
        }
        settleUnread();
        return new SchemaReplay(typed.isEmpty() ? SCHEMA_UNDECLARED : SCHEMA_TYPED, plain, typed,
            unresolvedOf(typed));
    }

    /** The tick the log was last opened at, read by the holder to age an obligation. Internal to the
     * package: no read key is added for it. */
    long tickIndex() {
        return tickIndex;
    }

    public long sequence() {
        return sequence;
    }

    public long accepted() {
        return accepted;
    }

    public long merged() {
        return merged;
    }

    public long intents() {
        return intents;
    }

    public long dropped() {
        return dropped;
    }

    public long retried() {
        return retried;
    }

    public long orderViolations() {
        return orderViolations;
    }

    public long refusedFull() {
        return refusedFull;
    }

    public long unplanned() {
        return unplanned;
    }

    public long ticks() {
        return ticks;
    }

    public int watermarks() {
        return watermarks;
    }

    public long firstDivergencePosition() {
        return firstDivergencePosition;
    }

    public int ringCount() {
        return rings.size();
    }

    public int ringDepth() {
        int depth = 0;
        for (CommitRing ring : rings.values()) {
            depth += ring.depth();
        }
        return depth;
    }

    public int ringCapacity() {
        return Math.max(1, ringCapacity.getAsInt());
    }

    /** The rings in a fixed order, for a reader that publishes them. */
    public List<CommitRing> rings() {
        List<String> keys = new ArrayList<>(rings.keySet());
        keys.sort(String::compareTo);
        List<CommitRing> ordered = new ArrayList<>(keys.size());
        for (String key : keys) {
            ordered.add(rings.get(key));
        }
        return ordered;
    }

    /** The number of accepted writes still held by the rings. */
    public int held() {
        return ringDepth();
    }

    /** The ring slots handed out and neither filled nor given back. */
    public int reservedSlots() {
        return heldSlots.size();
    }

    public long reservationsTaken() {
        return reservationsTaken;
    }

    public long reservationsReleased() {
        return reservationsReleased;
    }

    public long reservationsConsumed() {
        return reservationsConsumed;
    }

    public long reservationRefusals() {
        return reservationRefusals;
    }

    /** The versioned reports the log took. */
    public long typedStored() {
        return typedStored;
    }

    /** The versioned reports the log refused, which took no report number of their own. */
    public long typedRefused() {
        return typedRefused;
    }

    /** The versioned reports refused because their instance number is already held by another
     * lifecycle. */
    public long identityCollisions() {
        return identityCollisions;
    }

    /** The typed steps whose effect could not be resolved when the ring was read. */
    public long effectMissingSteps() {
        return effectMissingSteps;
    }

    /** The plain reports refused because a reservation of their pair held the place they named. */
    public long hybridOrderRefusals() {
        return hybridOrderRefusals;
    }

    /** The lines recorded from a reservation that was taken before the side effect. */
    public long ticketStored() {
        return ticketStored;
    }

    public long ticketRefused() {
        return ticketRefused;
    }

    /** Tickets of another log or of another store, answered as unknown instead of written. */
    public long crossLogRefusals() {
        return crossLogRefusals;
    }

    /** Tickets whose slot this log no longer holds: an earlier lifecycle, or a spent reservation. */
    public long staleTicketRefusals() {
        return staleTicketRefusals;
    }

    /** Terminal records that outgrew the room reserved for them. */
    public long integrityFaults() {
        return integrityFaults;
    }

    /** The reservations that carry the place the frozen plan gave them. */
    public int heldPlans() {
        return heldPlans.size();
    }

    /** The identity of this log, minted with it: a ticket names the log it belongs to. */
    public long logLifetime() {
        return lifetime;
    }

    /** Ends this lifecycle. The lines the rings still carry are folded into the terminal projection
     * of that lifecycle first, and the record a versioned line points at is copied before the one
     * reference the line holds is given back: a reset that is repeated cannot leave a reference
     * behind and cannot exhaust the store, while a reference held by someone else stays theirs. */
    public void reset() {
        lastReset = drain();
        for (CommitRing ring : rings.values()) {
            ring.reset(clear(ring));
        }
        rings.clear();
        worldEpochs.clear();
        storedSeats.clear();
        lastPlanOfRing.clear();
        lastPositionOfRing.clear();
        sequence = 0L;
        tickIndex = 0L;
        accepted = 0L;
        merged = 0L;
        intents = 0L;
        dropped = 0L;
        retried = 0L;
        partial = 0L;
        fault = 0L;
        orderViolations = 0L;
        refusedFull = 0L;
        unplanned = 0L;
        ticks = 0L;
        watermarks = 0;
        last = null;
        firstDivergencePosition = -1L;
        lastSchema = null;
        heldSlots.clear();
        heldPlans.clear();
        reservedFloors.clear();
        heldPlaces.clear();
        lastPairKey = null;
        slotsByKey.clear();
        instanceNamespaces.clear();
        resetEpoch++;
        reservationsTaken = 0L;
        reservationsReleased = 0L;
        reservationsConsumed = 0L;
        reservationRefusals = 0L;
        typedStored = 0L;
        typedRefused = 0L;
        identityCollisions = 0L;
        effectMissingSteps = 0L;
        hybridOrderRefusals = 0L;
        ticketStored = 0L;
        ticketRefused = 0L;
        crossLogRefusals = 0L;
        staleTicketRefusals = 0L;
        integrityFaults = 0L;
    }
}
