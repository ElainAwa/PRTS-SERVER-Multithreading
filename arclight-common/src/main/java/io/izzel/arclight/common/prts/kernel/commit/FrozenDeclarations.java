/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.commit;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The declarations one freeze accepted, sealed once and read-only afterwards. An entry exists only
 * where the frozen plan gave a declared node a place, so a lookup answers the plan's seat and never
 * the declaration order; a table that sealed nothing reads {@link #NOT_WIRED}. */
public final class FrozenDeclarations {

    /** What a frozen declaration target is: a chunk artefact of the chunk pipeline, or one entity
     * object of the entity domain. The variant keeps the chunk path validation unchanged. */
    public enum TargetKind {
        CHUNK,
        ENTITY
    }

    /** The prefix every ENTITY target status carries. */
    public static final String ENTITY_STATE_PREFIX = "entity-state:";

    /** A table that sealed at least one declaration carrying its artefact. */
    public static final String SEALED = "SEALED";

    /** No declaration reached the table with the artefact a witness needs. */
    public static final String NOT_WIRED = "NOT_WIRED";

    /** A seal that refused: the table it would have written is not there. */
    public static final String REFUSED = "REFUSED";

    /** What a declaration and an assignment are joined by: the three names as themselves. Splicing
     * them into one text would read ("a/b", "c") and ("a", "b/c") as the same node and connect a
     * declaration to a seat it never declared. */
    public record NodeKey(String worldId, String domainId, String nodeKey) {

        public NodeKey {
            worldId = worldId == null ? "" : worldId;
            domainId = domainId == null ? "" : domainId;
            nodeKey = nodeKey == null ? "" : nodeKey;
        }

        public boolean declared() {
            return !worldId.isEmpty() && !domainId.isEmpty() && !nodeKey.isEmpty();
        }
    }

    /** The chunk one declaration publishes to. Presence is this object and never a numeric
     * sentinel: the origin packs to the same value as "no chunk", and both are legal. */
    public record DeclaredChunk(long packedPos) {
    }

    /** The lifecycle one freeze belongs to: its own generation beside the key it was taken under. The
     * plan counter is not one of these, because a reset hands it back and it therefore cannot tell
     * the freeze of one lifecycle from the freeze of the next. */
    public record FreezeKey(String lifecycleKey, long generation) {

        public static final FreezeKey NONE = new FreezeKey("", 0L);

        public FreezeKey {
            lifecycleKey = lifecycleKey == null ? "" : lifecycleKey;
        }

        /** Whether this key names a freeze at all: a seal under no key is refused, not defaulted. */
        public boolean declared() {
            return generation > 0L;
        }

        public boolean sameLifecycle(FreezeKey other) {
            return other != null && lifecycleKey.equals(other.lifecycleKey);
        }

        /** The freeze after this one: another generation, never the same key twice. */
        public FreezeKey next() {
            return new FreezeKey(lifecycleKey, generation + 1L);
        }
    }

    /** What a domain hands in before the plan is frozen: the logical node it declares, the artefact
     * that node would publish and the mapping its own handle mints this run's identity from. It
     * carries no position, which is the frozen plan's to give. */
    public record Candidate(String worldId, String domainId, String nodeKey, DeclaredChunk chunk,
                            String targetStatus, long instanceId, long worldEpoch, TargetKind kind) {

        public Candidate(String worldId, String domainId, String nodeKey, DeclaredChunk chunk,
                         String targetStatus, long instanceId, long worldEpoch) {
            this(worldId, domainId, nodeKey, chunk, targetStatus, instanceId, worldEpoch,
                TargetKind.CHUNK);
        }

        public Candidate(String worldId, String domainId, String nodeKey, DeclaredChunk chunk,
                         String targetStatus) {
            this(worldId, domainId, nodeKey, chunk, targetStatus, 0L, 0L);
        }

        public Candidate {
            worldId = worldId == null ? "" : worldId;
            domainId = domainId == null ? "" : domainId;
            nodeKey = nodeKey == null ? "" : nodeKey;
            targetStatus = targetStatus == null ? "" : targetStatus;
            kind = kind == null ? TargetKind.CHUNK : kind;
        }

        /** Whether the artefact half of the declaration is there. */
        public boolean artefactDeclared() {
            return !worldId.isEmpty() && !domainId.isEmpty() && !nodeKey.isEmpty() && chunk != null
                && !targetStatus.isEmpty();
        }

        /** Whether the handle also carries the mapping a line is identified by: the instance this
         * side authorizes, read through the one positive-domain check the write side shares. */
        public boolean bindingDeclared() {
            return CommitLog.liveInstance(instanceId) && CommitLog.liveWorldEpoch(worldEpoch);
        }
    }

    /** The place the frozen plan gave one declared node: half of what a lookup is keyed by. */
    public record Seat(String worldId, String domainId, long planSequence, int position) {

        public Seat {
            worldId = worldId == null ? "" : worldId;
            domainId = domainId == null ? "" : domainId;
        }
    }

    /** One node of the frozen plan's commit order, read from the plan and not from a declaration. */
    public record Assignment(String worldId, String domainId, String nodeKey, int position) {

        public Assignment {
            worldId = worldId == null ? "" : worldId;
            domainId = domainId == null ? "" : domainId;
            nodeKey = nodeKey == null ? "" : nodeKey;
        }
    }

    /** One accepted declaration: the seat, the node it belongs to, the role the plan's declared
     * nodes give it, the artefact it publishes and the frozen mapping its identity is read from. */
    public record Entry(Seat seat, String nodeKey, int role, long packedChunkPos, String targetStatus,
                        long instanceId, long worldEpoch, TargetKind kind) {

        /** The chunk variant entry every reader built before the entity variant existed. */
        public Entry(Seat seat, String nodeKey, int role, long packedChunkPos, String targetStatus,
                     long instanceId, long worldEpoch) {
            this(seat, nodeKey, role, packedChunkPos, targetStatus, instanceId, worldEpoch,
                TargetKind.CHUNK);
        }

        /** Whether this entry carries the mapping a line has to wear: the positive domain of a seal. */
        public boolean bindingDeclared() {
            return CommitLog.liveInstance(instanceId) && CommitLog.liveWorldEpoch(worldEpoch);
        }
    }

    /** The identity of the one demand a status was read from; a stamp is copied, never derived twice. */
    public record Stamp(long taskOrdinal, String world, String mailbox, long cell, long mintTick,
                        long batchFreezeOrdinal, long planSequence, long demandToken) {

        public Stamp {
            world = world == null ? "" : world;
            mailbox = mailbox == null ? "" : mailbox;
        }
    }

    /** One cell's status inside a range seal, paired with the stamp of the task that reported it. */
    public record CellStatus(String targetStatus, Stamp stamp) {

        public CellStatus {
            targetStatus = targetStatus == null ? "" : targetStatus;
        }
    }

    /** One task's run-start seal of the range its batch covers: the batch identity, the cells the
     * freeze cut, the one status it presented and the numbers it was minted with. The other cells of
     * the range are proved by their own task's seal; a witness recomputes the folds, never trusts them. */
    public record RangeSeal(Seat seat, String nodeKey, int role, String worldId, String mailbox,
                            long freezeOrdinal, long planSequence, FreezeKey freeze, long[] cells,
                            String spaceDigest, Map<Long, CellStatus> statuses,
                            String statusMapDigest, long instanceId, long worldEpoch, Stamp stamp) {

        public RangeSeal {
            nodeKey = nodeKey == null ? "" : nodeKey;
            worldId = worldId == null ? "" : worldId;
            mailbox = mailbox == null ? "" : mailbox;
            freeze = freeze == null ? FreezeKey.NONE : freeze;
            cells = cells == null ? new long[0] : cells.clone();
            spaceDigest = spaceDigest == null ? "" : spaceDigest;
            statuses = statuses == null ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(statuses));
            statusMapDigest = statusMapDigest == null ? "" : statusMapDigest;
        }

        /** The cells of this seal, copied so a caller cannot edit the range. */
        @Override
        public long[] cells() {
            return cells.clone();
        }

        /** Whether this seal is a shape a table may publish; the folds are judged by a witness. */
        public boolean wellFormed() {
            if (seat == null || freeze == null || !freeze.declared() || stamp == null
                || nodeKey.isEmpty() || worldId.isEmpty() || mailbox.isEmpty() || role <= 0
                || freezeOrdinal <= 0L || planSequence <= 0L || seat.planSequence() != planSequence
                || !RangeDigests.wellFormed(cells) || spaceDigest.isEmpty() || statusMapDigest.isEmpty()
                || instanceId <= 0L || worldEpoch <= 0L || statuses.size() != 1) {
                return false;
            }
            Map.Entry<Long, CellStatus> only = statuses.entrySet().iterator().next();
            CellStatus status = only.getValue();
            if (only.getKey() == null || status == null || status.stamp() == null) {
                return false;
            }
            Stamp read = status.stamp();
            return stamp.equals(read) && contains(only.getKey()) && read.cell() == only.getKey()
                && read.world().equals(worldId) && read.mailbox().equals(mailbox)
                && read.batchFreezeOrdinal() == freezeOrdinal
                && read.planSequence() == planSequence && read.taskOrdinal() > 0L;
        }

        /** Whether one cell falls inside the range this seal covers. */
        public boolean contains(long cell) {
            return RangeDigests.wellFormed(cells) && Arrays.binarySearch(cells, cell) >= 0;
        }

        /** The status this seal proves for one cell, or null when the seal carries none for it. */
        public CellStatus statusFor(long cell) {
            return statuses.get(cell);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof RangeSeal seal && Objects.equals(seat, seal.seat)
                && nodeKey.equals(seal.nodeKey) && role == seal.role
                && worldId.equals(seal.worldId) && mailbox.equals(seal.mailbox)
                && freezeOrdinal == seal.freezeOrdinal && planSequence == seal.planSequence
                && Objects.equals(freeze, seal.freeze) && Arrays.equals(cells, seal.cells)
                && spaceDigest.equals(seal.spaceDigest) && statuses.equals(seal.statuses)
                && statusMapDigest.equals(seal.statusMapDigest) && instanceId == seal.instanceId
                && worldEpoch == seal.worldEpoch && Objects.equals(stamp, seal.stamp);
        }

        @Override
        public int hashCode() {
            int hash = Objects.hash(seat, nodeKey, role, worldId, mailbox, freezeOrdinal,
                planSequence, freeze, spaceDigest, statuses, statusMapDigest, instanceId, worldEpoch,
                stamp);
            return 31 * hash + Arrays.hashCode(cells);
        }
    }

    /** What a seal produced: the table, or the piece that refused it. A refusal writes no table. */
    public record Sealed(FrozenDeclarations declarations, String refusal) {

        public boolean sealed() {
            return declarations != null;
        }
    }

    private static final long OFFSET_BASIS = 0xcbf29ce484222325L;
    private static final long PRIME = 0x100000001b3L;

    private static final FrozenDeclarations NONE = new FrozenDeclarations(FreezeKey.NONE, -1L, NOT_WIRED,
        Map.of(), null, null, null, 0L, true);

    private final FreezeKey freeze;
    private final long planSequence;
    private final String state;
    private final Map<Seat, Entry> entries;
    private final String fastWorldId;
    private final String fastDomainId;
    private final Entry[] fastEntries;
    private volatile boolean digestReady;
    private long digest;

    private FrozenDeclarations(FreezeKey freeze, long planSequence, String state, Map<Seat, Entry> entries,
                               String fastWorldId, String fastDomainId, Entry[] fastEntries,
                               long digest, boolean digestReady) {
        this.freeze = freeze;
        this.planSequence = planSequence;
        this.state = state;
        this.entries = entries;
        this.fastWorldId = fastWorldId;
        this.fastDomainId = fastDomainId;
        this.fastEntries = fastEntries;
        this.digest = digest;
        this.digestReady = digestReady;
    }

    /** The table of a build whose producer never sealed one: a named state, not an empty success. */
    public static FrozenDeclarations none() {
        return NONE;
    }

    /** Package-private factory for a fused contiguous single-pair seal. */
    static FrozenDeclarations sealedContiguous(FreezeKey freeze, long planSequence,
                                               String worldId, String domainId, Entry[] entries) {
        if (entries.length == 0) {
            return new FrozenDeclarations(freeze, planSequence, NOT_WIRED,
                Map.of(), null, null, null, 0L, false);
        }
        return new FrozenDeclarations(freeze, planSequence, SEALED,
            null, worldId, domainId, entries, 0L, false);
    }

    /** Joins the declarations a domain handed in with the places the frozen plan's own commit order
     * gave them. A node the plan carried without a declaration, or with one carrying no artefact or
     * no frozen mapping, takes no entry: a seat nothing can be identified at is not a seat. */
    public static Sealed seal(FreezeKey freeze, long planSequence, List<Candidate> candidates,
                              List<Assignment> assignments) {
        if (freeze == null || !freeze.declared()) {
            return new Sealed(null, "declaration-freeze-missing");
        }
        List<Candidate> declared = candidates == null ? List.of() : candidates;
        List<Assignment> places = assignments == null ? List.of() : assignments;
        String commonWorld = null;
        String commonDomain = null;
        boolean singlePair = true;
        for (Candidate candidate : declared) {
            if (candidate == null) {
                continue;
            }
            if (commonWorld == null) {
                commonWorld = candidate.worldId();
                commonDomain = candidate.domainId();
            } else if (!commonWorld.equals(candidate.worldId())
                || !commonDomain.equals(candidate.domainId())) {
                singlePair = false;
                break;
            }
        }
        Map<String, Candidate> byNodeKey = singlePair
            ? new it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap<>(Math.max(16, declared.size() * 2)) : null;
        Map<NodeKey, Candidate> byNode = singlePair
            ? null : new java.util.HashMap<>(Math.max(16, declared.size() * 2));
        for (Candidate candidate : declared) {
            if (candidate == null) {
                continue;
            }
            if (singlePair) {
                if (byNodeKey.putIfAbsent(candidate.nodeKey(), candidate) != null) {
                    return new Sealed(null, "declaration-duplicate");
                }
            } else {
                NodeKey node = keyOf(candidate.worldId(), candidate.domainId(), candidate.nodeKey());
                if (byNode.putIfAbsent(node, candidate) != null) {
                    return new Sealed(null, "declaration-duplicate");
                }
            }
        }
        boolean strictlySorted = true;
        Assignment previous = null;
        for (Assignment place : places) {
            if (previous != null && compareAssignment(previous, place) >= 0) {
                strictlySorted = false;
                break;
            }
            previous = place;
        }
        Map<NodeKey, Integer> roles = strictlySorted ? null : rolesOf(places);
        Entry[] contiguous = singlePair && commonWorld != null && !places.isEmpty()
            ? new Entry[places.size()] : null;
        int contiguousCount = 0;
        Map<Seat, Entry> sealed = contiguous == null
            ? new LinkedHashMap<>(Math.max(16, places.size() * 2)) : null;
        int rank = 0;
        for (Assignment place : places) {
            rank++;
            Candidate candidate;
            if (singlePair) {
                candidate = commonWorld != null && commonWorld.equals(place.worldId())
                    && commonDomain.equals(place.domainId())
                    ? byNodeKey.get(place.nodeKey()) : null;
            } else {
                candidate = byNode.get(keyOf(place.worldId(), place.domainId(), place.nodeKey()));
            }
            if (candidate == null || !candidate.artefactDeclared() || !candidate.bindingDeclared()) {
                continue;
            }
            if (candidate.kind() == TargetKind.ENTITY
                && !candidate.targetStatus().startsWith(ENTITY_STATE_PREFIX)) {
                return new Sealed(null, "entity-target-missing");
            }
            Seat seat = new Seat(place.worldId(), place.domainId(), planSequence, place.position());
            int role = strictlySorted ? rank
                : roles.getOrDefault(keyOf(place.worldId(), place.domainId(), place.nodeKey()), 0);
            Entry entry = new Entry(seat, place.nodeKey(), role,
                candidate.chunk().packedPos(), candidate.targetStatus(), candidate.instanceId(),
                candidate.worldEpoch(), candidate.kind());
            if (contiguous != null) {
                if (place.position() == contiguousCount && commonWorld.equals(place.worldId())
                    && commonDomain.equals(place.domainId())) {
                    contiguous[contiguousCount++] = entry;
                    continue;
                }
                sealed = new LinkedHashMap<>(Math.max(16, places.size() * 2));
                for (int k = 0; k < contiguousCount; k++) {
                    sealed.put(contiguous[k].seat(), contiguous[k]);
                }
                contiguous = null;
            }
            if (sealed.putIfAbsent(seat, entry) != null) {
                return new Sealed(null, "declaration-place-duplicate");
            }
        }
        if (contiguous != null) {
            if (contiguousCount == 0) {
                return new Sealed(new FrozenDeclarations(freeze, planSequence, NOT_WIRED,
                    Map.of(), null, null, null, 0L, false), "");
            }
            Entry[] trimmed = contiguousCount == contiguous.length
                ? contiguous : Arrays.copyOf(contiguous, contiguousCount);
            return new Sealed(new FrozenDeclarations(freeze, planSequence, SEALED,
                null, commonWorld, commonDomain, trimmed, 0L, false), "");
        }
        String state = sealed.isEmpty() ? NOT_WIRED : SEALED;
        return new Sealed(new FrozenDeclarations(freeze, planSequence, state, sealed,
            null, null, null, 0L, false), "");
    }

    /** The table of a seal that already happened, rebuilt from the entries a reader holds: how a
     * replay closure names the freeze its records belong to without carrying the run. The entries
     * are judged by the constraints a seal itself works under, so this entry point is not a weaker
     * source than the seal: a table no seal could have written is refused instead of rebuilt. */
    public static Sealed of(FreezeKey freeze, long planSequence, List<Entry> entries) {
        if (freeze == null || !freeze.declared()) {
            return new Sealed(null, "declaration-freeze-missing");
        }
        Map<Seat, Entry> table = new LinkedHashMap<>();
        Map<NodeKey, Seat> nodes = new LinkedHashMap<>();
        Map<Integer, Seat> roles = new LinkedHashMap<>();
        for (Entry entry : entries == null ? List.<Entry>of() : entries) {
            if (entry == null || entry.seat() == null) {
                return new Sealed(null, "declaration-entry-missing");
            }
            Seat seat = entry.seat();
            NodeKey node = keyOf(seat.worldId(), seat.domainId(), entry.nodeKey());
            if (!node.declared() || entry.targetStatus() == null || entry.targetStatus().isEmpty()) {
                // A null state is a field this table does not carry, not a fault of the reader.
                return new Sealed(null, "declaration-field-missing");
            }
            if (seat.planSequence() != planSequence) {
                return new Sealed(null, "declaration-plan-mismatch");
            }
            if (entry.role() <= 0) {
                return new Sealed(null, "declaration-role-illegal");
            }
            if (!entry.bindingDeclared()) {
                return new Sealed(null, "declaration-binding-missing");
            }
            if (nodes.putIfAbsent(node, seat) != null || roles.putIfAbsent(entry.role(), seat) != null) {
                // A seal gives one node one entry and one rank, so a repeated node or a repeated
                // rank is a table the seal could not have produced. Gaps between ranks are legal:
                // a node the plan carried without an artefact takes a rank and no entry.
                return new Sealed(null, "declaration-duplicate");
            }
            if (table.putIfAbsent(seat, entry) != null) {
                return new Sealed(null, "declaration-seat-duplicate");
            }
        }
        return new Sealed(new FrozenDeclarations(freeze, planSequence,
            table.isEmpty() ? NOT_WIRED : SEALED, table, null, null, null, 0L, false), "");
    }

    /** The one-based rank every declared node carries, assigned after sorting the places by world,
     * domain and node key; a node named twice keeps its first rank. */
    public static Map<NodeKey, Integer> rolesOf(List<Assignment> places) {
        if (places == null || places.isEmpty()) {
            return new LinkedHashMap<>();
        }
        boolean sorted = true;
        Assignment previous = null;
        for (Assignment place : places) {
            if (previous != null && compareAssignment(previous, place) > 0) {
                sorted = false;
                break;
            }
            previous = place;
        }
        List<Assignment> ordered = places;
        if (!sorted) {
            ordered = new ArrayList<>(places);
            ordered.sort(FrozenDeclarations::compareAssignment);
        }
        Map<NodeKey, Integer> roles = new LinkedHashMap<>(Math.max(16, ordered.size() * 2));
        for (Assignment place : ordered) {
            roles.putIfAbsent(keyOf(place.worldId(), place.domainId(), place.nodeKey()),
                roles.size() + 1);
        }
        return roles;
    }

    private static int compareAssignment(Assignment left, Assignment right) {
        int cmp = left.worldId().compareTo(right.worldId());
        if (cmp != 0) {
            return cmp;
        }
        cmp = left.domainId().compareTo(right.domainId());
        return cmp != 0 ? cmp : left.nodeKey().compareTo(right.nodeKey());
    }

    private static NodeKey keyOf(String worldId, String domainId, String nodeKey) {
        return new NodeKey(worldId, domainId, nodeKey);
    }

    private static long digestOf(FreezeKey freeze, long planSequence, Iterable<Entry> entries) {
        long hash = foldSegment(OFFSET_BASIS, freeze.lifecycleKey());
        hash = foldSegment(hash, freeze.generation());
        hash = foldSegment(hash, planSequence);
        for (Entry entry : entries) {
            hash = foldSegment(hash, entry.seat().worldId());
            hash = foldSegment(hash, entry.seat().domainId());
            hash = foldSegment(hash, entry.seat().planSequence());
            hash = foldSegment(hash, entry.seat().position());
            hash = foldSegment(hash, entry.nodeKey());
            hash = foldSegment(hash, entry.role());
            hash = foldSegment(hash, entry.packedChunkPos());
            hash = foldSegment(hash, entry.targetStatus());
            hash = foldSegment(hash, entry.instanceId());
            hash = foldSegment(hash, entry.worldEpoch());
        }
        return hash;
    }

    /** Folds one segment — the decimal length, a colon and the text — without building the
     * concatenation the digest used to write. */
    static long foldSegment(long hash, String value) {
        String text = value == null ? "" : value;
        hash = foldLong(hash, text.length());
        hash = foldChar(hash, ':');
        return fold(hash, text);
    }

    static long foldSegment(long hash, long value) {
        if (value == Long.MIN_VALUE) {
            return fold(hash, "20:-9223372036854775808");
        }
        boolean neg = value < 0L;
        long vLong = neg ? -value : value;
        char[] digits = new char[20];
        int pos = 20;
        while (vLong > Integer.MAX_VALUE) {
            long q = vLong / 10L;
            digits[--pos] = (char) ('0' + (int) (vLong - q * 10L));
            vLong = q;
        }
        int v = (int) vLong;
        while (v >= 10) {
            int q = v / 10;
            digits[--pos] = (char) ('0' + (v - q * 10));
            v = q;
        }
        digits[--pos] = (char) ('0' + v);
        if (neg) {
            digits[--pos] = '-';
        }
        int length = 20 - pos;
        hash = foldLong(hash, length);
        hash = (hash ^ ':') * PRIME;
        for (int i = pos; i < 20; i++) {
            hash = (hash ^ digits[i]) * PRIME;
        }
        return hash;
    }

    /** One character of the fold: the one step every digest is made of. */
    static long foldChar(long hash, char value) {
        return (hash ^ value) * PRIME;
    }

    /** Folds the decimal text of a value without building it; a negative value keeps the sign the
     * concatenation would have written. */
    static long foldLong(long hash, long value) {
        if (value < 0L) {
            if (value == Long.MIN_VALUE) {
                return fold(hash, "-9223372036854775808");
            }
            hash = (hash ^ '-') * PRIME;
            value = -value;
        }
        if (value < 10L) {
            return (hash ^ (char) ('0' + (int) value)) * PRIME;
        }
        char[] digits = new char[20];
        int pos = 20;
        while (value > Integer.MAX_VALUE) {
            long q = value / 10L;
            digits[--pos] = (char) ('0' + (int) (value - q * 10L));
            value = q;
        }
        int v = (int) value;
        while (v >= 10) {
            int q = v / 10;
            digits[--pos] = (char) ('0' + (v - q * 10));
            v = q;
        }
        digits[--pos] = (char) ('0' + v);
        for (int i = pos; i < 20; i++) {
            hash = (hash ^ digits[i]) * PRIME;
        }
        return hash;
    }

    private static long fold(long hash, String text) {
        long value = hash;
        for (int index = 0; index < text.length(); index++) {
            value ^= text.charAt(index);
            value *= PRIME;
        }
        return value;
    }

    /** The place of the entry this seat holds, or null when the seal wrote none there. */
    public Entry entryAt(Seat seat) {
        if (seat == null) {
            return null;
        }
        if (fastEntries != null) {
            int pos = seat.position();
            if (pos >= 0 && pos < fastEntries.length && seat.planSequence() == planSequence
                && fastWorldId.equals(seat.worldId()) && fastDomainId.equals(seat.domainId())) {
                return fastEntries[pos];
            }
            return null;
        }
        return entries.get(seat);
    }

    public FreezeKey freeze() {
        return freeze;
    }

    public long planSequence() {
        return planSequence;
    }

    public String state() {
        return state;
    }

    public int size() {
        return fastEntries != null ? fastEntries.length : entries.size();
    }

    public long digest() {
        if (!digestReady) {
            digest = digestOf(freeze, planSequence, rawEntries());
            digestReady = true;
        }
        return digest;
    }

    public List<Entry> entries() {
        return fastEntries != null ? List.of(fastEntries) : List.copyOf(entries.values());
    }

    java.util.Collection<Entry> rawEntries() {
        return fastEntries != null ? Arrays.asList(fastEntries) : entries.values();
    }

    Entry[] contiguousEntries(String worldId, String domainId, long expectedPlanSequence) {
        if (fastEntries != null && planSequence == expectedPlanSequence
            && fastWorldId.equals(worldId) && fastDomainId.equals(domainId)) {
            return fastEntries;
        }
        return null;
    }

    /** The freezes one holder has replaced, kept whole as read-only snapshots so a ticket, a log or
     * an export that outlived its freeze still names the declarations its records were judged under.
     * The retention is bounded, an eviction is counted, and a table an obligation still names is not
     * evicted at all: the bound is applied to the tables nothing owes. The current table is the only
     * one that authorizes; a snapshot answers evidence and nothing else. */
    public static final class History {

        private record ActiveTable(FrozenDeclarations table,
                                   java.util.concurrent.atomic.AtomicInteger owed) {
        }

        private static final java.util.concurrent.atomic.AtomicIntegerFieldUpdater<CounterObligation>
            SETTLED_UPDATER = java.util.concurrent.atomic.AtomicIntegerFieldUpdater.newUpdater(
                CounterObligation.class, "settled");

        private static final class CounterObligation implements IdentityWitness.Obligation {

            private final java.util.concurrent.atomic.AtomicInteger owed;
            private volatile int settled;

            private CounterObligation(java.util.concurrent.atomic.AtomicInteger owed) {
                this.owed = owed;
            }

            @Override
            public void settle() {
                if (SETTLED_UPDATER.compareAndSet(this, 0, 1)) {
                    owed.decrementAndGet();
                }
            }
        }

        private final int cap;
        private FrozenDeclarations current = FrozenDeclarations.none();
        private volatile ActiveTable active;
        private final Deque<FrozenDeclarations> retained = new ArrayDeque<>();
        /** What still owes a freeze: a ticket before its terminal, an unread line or a pending item,
         * keyed by the table itself and not by a plan number two lifecycles may share. */
        private final Map<FrozenDeclarations, java.util.concurrent.atomic.AtomicInteger> owed =
            new IdentityHashMap<>();
        private long retired;
        private long evicted;
        private long withheld;

        public History(int cap) {
            this.cap = Math.max(1, cap);
        }

        public synchronized FrozenDeclarations current() {
            return current;
        }

        /** The table that may authorize a seat of this plan: the freeze this holder is in, and no
         * older one, whatever plan number the older table happens to carry. */
        public synchronized FrozenDeclarations authorizing(long planSequence) {
            return current.planSequence() == planSequence ? current : FrozenDeclarations.none();
        }

        /** The read-only snapshot of one named freeze, or a table that answers nothing. */
        public synchronized FrozenDeclarations snapshot(FreezeKey freeze, long planSequence) {
            for (FrozenDeclarations table : retained) {
                if (table.planSequence() == planSequence && table.freeze().equals(freeze)) {
                    return table;
                }
            }
            return FrozenDeclarations.none();
        }

        /** The newest replaced freeze with this plan number, for a reader that did not name its
         * freeze; a caller that names the freeze reads {@link #snapshot(FreezeKey, long)}. */
        public synchronized FrozenDeclarations newestSnapshot(long planSequence) {
            FrozenDeclarations found = FrozenDeclarations.none();
            for (FrozenDeclarations table : retained) {
                if (table.planSequence() == planSequence) {
                    found = table;
                }
            }
            return found;
        }

        /** Keeps the table of one verified freeze readable while an obligation still names it: the
         * ticket taken under it, the line its terminal writes, an unread line or a pending item. It
         * holds the read-only table itself, and a table that sealed nothing backs no seat to keep. */
        public IdentityWitness.Obligation oblige(FrozenDeclarations table) {
            if (table == null || table.size() <= 0) {
                return IdentityWitness.Obligation.NONE;
            }
            ActiveTable snap = this.active;
            if (snap != null && snap.table() == table) {
                snap.owed().incrementAndGet();
                return new CounterObligation(snap.owed());
            }
            synchronized (this) {
                java.util.concurrent.atomic.AtomicInteger counter =
                    owed.computeIfAbsent(table, k -> new java.util.concurrent.atomic.AtomicInteger());
                counter.incrementAndGet();
                return new CounterObligation(counter);
            }
        }

        /** Takes a sealed table as the current one and retires the freeze it replaces. */
        public synchronized void seal(FrozenDeclarations table) {
            retire();
            current = table == null ? FrozenDeclarations.none() : table;
            if (current.size() > 0) {
                java.util.concurrent.atomic.AtomicInteger counter =
                    owed.computeIfAbsent(current, k -> new java.util.concurrent.atomic.AtomicInteger());
                active = new ActiveTable(current, counter);
            } else {
                active = null;
            }
        }

        /** Ends the freeze this holder is in: the table becomes a snapshot that authorizes nothing.
         * A table with no entry is not kept, because nothing was ever judged at it. */
        public synchronized void retire() {
            FrozenDeclarations held = current;
            current = FrozenDeclarations.none();
            active = null;
            if (held.size() <= 0) {
                return;
            }
            retained.addLast(held);
            retired++;
            trim();
        }

        /** Applies the bound from the oldest table on. A freeze an obligation still names stays only
         * while it is inside the retained window; older ones are given up even when owed, otherwise a
         * single unsettled obligation of a full-scale tick would keep every older freeze alive. */
        private void trim() {
            Iterator<FrozenDeclarations> walk = retained.iterator();
            int seen = 0;
            while (walk.hasNext()) {
                FrozenDeclarations candidate = walk.next();
                seen++;
                if (seen <= cap) {
                    continue;
                }
                java.util.concurrent.atomic.AtomicInteger counter = owed.remove(candidate);
                if (counter != null && counter.get() > 0) {
                    withheld++;
                }
                walk.remove();
                evicted++;
            }
        }

        public synchronized int retained() {
            return retained.size();
        }

        public synchronized long retired() {
            return retired;
        }

        public synchronized long evicted() {
            return evicted;
        }

        /** How many evictions an obligation did not allow: "given up" and "still owed" differ. */
        public synchronized long withheld() {
            return withheld;
        }
    }
}
