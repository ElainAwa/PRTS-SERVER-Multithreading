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
        Map.of(), 0L);

    private final FreezeKey freeze;
    private final long planSequence;
    private final String state;
    private final Map<Seat, Entry> entries;
    private final long digest;

    private FrozenDeclarations(FreezeKey freeze, long planSequence, String state, Map<Seat, Entry> entries,
                               long digest) {
        this.freeze = freeze;
        this.planSequence = planSequence;
        this.state = state;
        this.entries = entries;
        this.digest = digest;
    }

    /** The table of a build whose producer never sealed one: a named state, not an empty success. */
    public static FrozenDeclarations none() {
        return NONE;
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
        Map<NodeKey, Candidate> byNode = new LinkedHashMap<>(Math.max(16, declared.size() * 2));
        for (Candidate candidate : declared) {
            if (candidate == null) {
                continue;
            }
            NodeKey node = keyOf(candidate.worldId(), candidate.domainId(), candidate.nodeKey());
            if (byNode.putIfAbsent(node, candidate) != null) {
                // One node of one pair is declared once inside one freeze: a second declaration of
                // the same node is refused rather than merged, because two of them cannot both be
                // the source of one line.
                return new Sealed(null, "declaration-duplicate");
            }
        }
        Map<NodeKey, Integer> roles = rolesOf(places);
        Map<Seat, Entry> sealed = new LinkedHashMap<>(Math.max(16, places.size() * 2));
        for (Assignment place : places) {
            NodeKey node = keyOf(place.worldId(), place.domainId(), place.nodeKey());
            Candidate candidate = byNode.get(node);
            if (candidate == null || !candidate.artefactDeclared() || !candidate.bindingDeclared()) {
                continue;
            }
            if (candidate.kind() == TargetKind.ENTITY
                && !candidate.targetStatus().startsWith(ENTITY_STATE_PREFIX)) {
                return new Sealed(null, "entity-target-missing");
            }
            Seat seat = new Seat(place.worldId(), place.domainId(), planSequence, place.position());
            Entry entry = new Entry(seat, place.nodeKey(), roles.getOrDefault(node, 0),
                candidate.chunk().packedPos(), candidate.targetStatus(), candidate.instanceId(),
                candidate.worldEpoch(), candidate.kind());
            if (sealed.putIfAbsent(seat, entry) != null) {
                return new Sealed(null, "declaration-place-duplicate");
            }
        }
        String state = sealed.isEmpty() ? NOT_WIRED : SEALED;
        return new Sealed(new FrozenDeclarations(freeze, planSequence, state, sealed,
            digestOf(freeze, planSequence, sealed)), "");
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
            table.isEmpty() ? NOT_WIRED : SEALED, table, digestOf(freeze, planSequence, table)), "");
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

    private static long digestOf(FreezeKey freeze, long planSequence, Map<Seat, Entry> entries) {
        long hash = foldSegment(OFFSET_BASIS, freeze.lifecycleKey());
        hash = foldSegment(hash, freeze.generation());
        hash = foldSegment(hash, planSequence);
        for (Entry entry : entries.values()) {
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
            String text = Long.toString(value);
            hash = foldLong(hash, text.length());
            hash = foldChar(hash, ':');
            return fold(hash, text);
        }
        long magnitude = value < 0L ? -value : value;
        int digits = 1;
        while (magnitude >= 10L) {
            magnitude /= 10L;
            digits++;
        }
        int length = value < 0L ? digits + 1 : digits;
        hash = foldLong(hash, length);
        hash = foldChar(hash, ':');
        return foldLong(hash, value);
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
                return fold(hash, Long.toString(value));
            }
            hash = foldChar(hash, '-');
            value = -value;
        }
        if (value == 0L) {
            return foldChar(hash, '0');
        }
        long divisor = 1L;
        long scaled = value;
        while (scaled >= 10L) {
            scaled /= 10L;
            divisor *= 10L;
        }
        for (; divisor > 0L; divisor /= 10L) {
            hash = foldChar(hash, (char) ('0' + (value / divisor) % 10L));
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
        return seat == null ? null : entries.get(seat);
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
        return entries.size();
    }

    public long digest() {
        return digest;
    }

    public List<Entry> entries() {
        return List.copyOf(entries.values());
    }

    /** The freezes one holder has replaced, kept whole as read-only snapshots so a ticket, a log or
     * an export that outlived its freeze still names the declarations its records were judged under.
     * The retention is bounded, an eviction is counted, and a table an obligation still names is not
     * evicted at all: the bound is applied to the tables nothing owes. The current table is the only
     * one that authorizes; a snapshot answers evidence and nothing else. */
    public static final class History {

        private final int cap;
        private FrozenDeclarations current = FrozenDeclarations.none();
        private final Deque<FrozenDeclarations> retained = new ArrayDeque<>();
        /** What still owes a freeze: a ticket before its terminal, an unread line or a pending item,
         * keyed by the table itself and not by a plan number two lifecycles may share. */
        private final Map<FrozenDeclarations, Integer> owed = new IdentityHashMap<>();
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
        public synchronized IdentityWitness.Obligation oblige(FrozenDeclarations table) {
            if (table == null || table.size() <= 0) {
                return IdentityWitness.Obligation.NONE;
            }
            owed.merge(table, 1, Integer::sum);
            return new IdentityWitness.Obligation() {

                private boolean settled;

                @Override
                public synchronized void settle() {
                    if (settled) {
                        return;
                    }
                    settled = true;
                    History.this.settle(table);
                }
            };
        }

        private synchronized void settle(FrozenDeclarations table) {
            Integer held = owed.get(table);
            if (held == null) {
                return;
            }
            if (held <= 1) {
                owed.remove(table);
                return;
            }
            owed.put(table, held - 1);
        }

        /** Takes a sealed table as the current one and retires the freeze it replaces. */
        public synchronized void seal(FrozenDeclarations table) {
            retire();
            current = table == null ? FrozenDeclarations.none() : table;
        }

        /** Ends the freeze this holder is in: the table becomes a snapshot that authorizes nothing.
         * A table with no entry is not kept, because nothing was ever judged at it. */
        public synchronized void retire() {
            FrozenDeclarations held = current;
            current = FrozenDeclarations.none();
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
                if (owed.remove(candidate) != null) {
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
