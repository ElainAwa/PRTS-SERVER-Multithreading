/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.commit;

import java.util.List;

/** One reservation taken before the first side effect, and the only thing a terminal line may be
 * written from: the frozen order of the line, the two slots the reservation holds, the lifecycle
 * handle it was minted under and the identity it publishes. It is immutable, spent once, and it
 * carries no thread: the lifecycle handle is the owner, the lifetime and the reset generation.
 *
 * <p>Its room covers every terminal the line may report with every note its outcome column may
 * carry ({@link #NOTES}), and a record that grows past that bound faults. A batch ticket holds one window's rows; the single-ticket shape is this same record with none. */
public record CommitTicket(long ticketId, long logLifetime, CommitLog.Batch batch,
                           CommitLog.Identity identity, long planSequence, int position,
                           CommitLog.RingSlot ringSlot, EffectStore.CapacitySlot effectSlot,
                           CommitNamespaces.Namespace controller, List<Row> lines) {

    /** The notes the outcome column may carry beside the state of the terminal. */
    public static final List<String> NOTES = List.of("", "reset-during-publish", "plan-rebuilt",
        "publisher-threw", "publisher-silent");

    public CommitTicket {
        if (batch == null || identity == null || ringSlot == null || effectSlot == null
            || controller == null) {
            throw new IllegalArgumentException("a ticket needs a batch, an identity, two slots and a "
                + "lifecycle handle");
        }
        controller = withoutThread(controller);
        lines = lines == null || lines.isEmpty() ? List.of() : List.copyOf(lines);
        if (identity.producer().threadId() != CommitNamespaces.NO_THREAD
            || identity.controller().threadId() != CommitNamespaces.NO_THREAD) {
            identity = new CommitLog.Identity(identity.schemaVersion(), identity.instanceId(),
                identity.worldEpoch(), identity.chunkPos(), identity.targetStatus(),
                identity.authorizationGeneration(), identity.effectRef(), withoutThread(identity.producer()),
                withoutThread(identity.controller()));
        }
    }

    /** The single-line shape: a ticket whose only row is the one its own columns describe. */
    public CommitTicket(long ticketId, long logLifetime, CommitLog.Batch batch,
                        CommitLog.Identity identity, long planSequence, int position,
                        CommitLog.RingSlot ringSlot, EffectStore.CapacitySlot effectSlot,
                        CommitNamespaces.Namespace controller) {
        this(ticketId, logLifetime, batch, identity, planSequence, position, ringSlot, effectSlot,
            controller, List.of());
    }

    /** One window ticket over consecutive seats of one pair and plan. The head columns describe the
     * first row, so a reader of the single-line accessors still sees a real seat. */
    public static CommitTicket batch(long ticketId, long logLifetime, List<Row> rows,
                                     CommitNamespaces.Namespace controller) {
        if (rows == null || rows.isEmpty()) {
            throw new IllegalArgumentException("a batch ticket needs at least one row");
        }
        Row first = rows.get(0);
        for (int index = 1; index < rows.size(); index++) {
            Row row = rows.get(index);
            if (row.position() != rows.get(index - 1).position() + 1
                || row.planSequence() != first.planSequence()
                || !row.batch().worldId().equals(first.batch().worldId())
                || !row.batch().domainId().equals(first.batch().domainId())) {
                // One pair and one plan over consecutive seats lets the log open the held floor in order.
                throw new IllegalArgumentException("batch rows must hold consecutive seats of one pair");
            }
        }
        CommitLog.Batch head = new CommitLog.Batch(first.batch().worldId(), first.batch().domainId(),
            first.batch().nodeKey(), first.batch().kind(), first.batch().expectedVersion(),
            first.batch().writeSetDigest(), rows.size());
        return new CommitTicket(ticketId, logLifetime, head, first.identity(), first.planSequence(),
            first.position(), first.ringSlot(), first.effectSlot(), controller, rows);
    }

    private static CommitNamespaces.Namespace withoutThread(CommitNamespaces.Namespace namespace) {
        if (namespace.threadId() == CommitNamespaces.NO_THREAD) {
            return namespace;
        }
        return new CommitNamespaces.Namespace(namespace.ownerId(), namespace.lifetime(),
            namespace.resetEpoch(), CommitNamespaces.NO_THREAD);
    }

    public long ringSlotTicket() {
        return ringSlot.ticket();
    }

    public long effectStoreId() {
        return effectSlot.storeId();
    }

    public long effectRef() {
        return identity.effectRef();
    }

    public String worldId() {
        return batch.worldId();
    }

    public String domainId() {
        return batch.domainId();
    }

    public String nodeKey() {
        return batch.nodeKey();
    }

    public int rows() {
        return batch.rows();
    }

    public EffectStore.Effect effectOf(Outcome outcome) {
        return outcome.asEffect(effectRef());
    }

    /** One window row: its frozen seat, two slots, identity and three terminal payloads, each with
     * the room it was reserved under so recording one never borrows another row's slot. */
    public record Row(CommitLog.Batch batch, CommitLog.Identity identity, long planSequence,
                      int position, CommitLog.RingSlot ringSlot,
                      EffectStore.CapacitySlot effectSlot, EffectStore.Effect published,
                      EffectStore.Effect partial, EffectStore.Effect failed) {

        /** The terminal payload this row will record when the effect ends in that terminal. */
        public EffectStore.Effect variantOf(Terminal terminal) {
            return switch (terminal) {
                case PUBLISHED -> published;
                case PARTIAL -> partial;
                case FAILED -> failed;
            };
        }

        /** The single-line ticket this row becomes when the log records it. */
        public CommitTicket asTicket(long ticketId, long logLifetime,
                                     CommitNamespaces.Namespace controller) {
            return new CommitTicket(ticketId, logLifetime, batch, identity, planSequence, position,
                ringSlot, effectSlot, controller);
        }
    }

    /** The three terminal records a reservation may end in. */
    public enum Terminal {
        PUBLISHED,
        PARTIAL,
        FAILED
    }

    /** Why a reservation was given back without a line. */
    public enum ReleaseReason {
        CANCELLED,
        PLAN_REBUILT,
        LIFECYCLE_ENDED
    }

    /** What one reservation asks for: the frozen place of the line, the identity it publishes
     * under, and the payload of each terminal it may reach. */
    public static final class ReserveRequest {

        private final String worldId;
        private final String domainId;
        private final String nodeKey;
        private final CommitLog.Batch.Kind kind;
        private final long planSequence;
        private final int position;
        private final long expectedVersion;
        private final long writeSetDigest;
        private final int rows;
        private final CommitLog.Identity identity;
        private final CommitNamespaces.Namespace controller;
        private final EffectStore.Effect published;
        private final EffectStore.Effect partial;
        private final EffectStore.Effect failed;
        private final boolean prepared;
        private final boolean terminalsValidated;
        private final int cachedMaxRecords;
        private final int cachedMaxBytes;
        private final CommitLog.Batch cachedBatch;

        public ReserveRequest(String worldId, String domainId, String nodeKey,
                              CommitLog.Batch.Kind kind, long planSequence, int position,
                              long expectedVersion, long writeSetDigest, int rows,
                              CommitLog.Identity identity, CommitNamespaces.Namespace controller,
                              EffectStore.Effect published, EffectStore.Effect partial,
                              EffectStore.Effect failed, boolean prepared) {
            this(worldId, domainId, nodeKey, kind, planSequence, position, expectedVersion,
                writeSetDigest, rows, identity, controller, published, partial, failed, prepared,
                false, 0, 0, null);
        }

        ReserveRequest(String worldId, String domainId, String nodeKey,
                       CommitLog.Batch.Kind kind, long planSequence, int position,
                       long expectedVersion, long writeSetDigest, int rows,
                       CommitLog.Identity identity, CommitNamespaces.Namespace controller,
                       EffectStore.Effect published, EffectStore.Effect partial,
                       EffectStore.Effect failed, boolean prepared,
                       boolean terminalsValidated, int cachedMaxRecords, int cachedMaxBytes,
                       CommitLog.Batch cachedBatch) {
            this.worldId = worldId;
            this.domainId = domainId;
            this.nodeKey = nodeKey;
            this.kind = kind;
            this.planSequence = planSequence;
            this.position = position;
            this.expectedVersion = expectedVersion;
            this.writeSetDigest = writeSetDigest;
            this.rows = rows;
            this.identity = identity;
            this.controller = controller;
            this.published = published;
            this.partial = partial;
            this.failed = failed;
            this.prepared = prepared;
            this.terminalsValidated = terminalsValidated;
            this.cachedMaxRecords = cachedMaxRecords;
            this.cachedMaxBytes = cachedMaxBytes;
            this.cachedBatch = cachedBatch;
        }

        public ReserveRequest(String worldId, String domainId, String nodeKey,
                              CommitLog.Batch.Kind kind, long planSequence, int position,
                              long expectedVersion, long writeSetDigest, int rows,
                              CommitLog.Identity identity, CommitNamespaces.Namespace controller,
                              EffectStore.Effect published, EffectStore.Effect partial,
                              EffectStore.Effect failed) {
            this(worldId, domainId, nodeKey, kind, planSequence, position, expectedVersion,
                writeSetDigest, rows, identity, controller, published, partial, failed, false,
                false, 0, 0, null);
        }

        public String worldId() {
            return worldId;
        }

        public String domainId() {
            return domainId;
        }

        public String nodeKey() {
            return nodeKey;
        }

        public CommitLog.Batch.Kind kind() {
            return kind;
        }

        public long planSequence() {
            return planSequence;
        }

        public int position() {
            return position;
        }

        public long expectedVersion() {
            return expectedVersion;
        }

        public long writeSetDigest() {
            return writeSetDigest;
        }

        public int rows() {
            return rows;
        }

        public CommitLog.Identity identity() {
            return identity;
        }

        public CommitNamespaces.Namespace controller() {
            return controller;
        }

        public EffectStore.Effect published() {
            return published;
        }

        public EffectStore.Effect partial() {
            return partial;
        }

        public EffectStore.Effect failed() {
            return failed;
        }

        public boolean prepared() {
            return prepared;
        }

        boolean terminalsValidated() {
            return terminalsValidated;
        }

        int cachedMaxRecords() {
            return cachedMaxRecords;
        }

        int cachedMaxBytes() {
            return cachedMaxBytes;
        }

        CommitLog.Batch cachedBatch() {
            return cachedBatch;
        }

        /** A prepared request re-labels one already witnessed by a frozen declaration. Only the
         * admission builder, which derives every identity column from that declaration, may set it. */
        public ReserveRequest asPrepared() {
            return new ReserveRequest(worldId, domainId, nodeKey, kind, planSequence, position,
                expectedVersion, writeSetDigest, rows, identity, controller, published, partial,
                failed, true, terminalsValidated, cachedMaxRecords, cachedMaxBytes, cachedBatch);
        }

        public List<EffectStore.Effect> variants() {
            return List.of(published, partial, failed);
        }

        public EffectStore.Effect variantOf(Terminal terminal) {
            return switch (terminal) {
                case PUBLISHED -> published;
                case PARTIAL -> partial;
                case FAILED -> failed;
            };
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof ReserveRequest that)) {
                return false;
            }
            return planSequence == that.planSequence
                && position == that.position
                && expectedVersion == that.expectedVersion
                && writeSetDigest == that.writeSetDigest
                && rows == that.rows
                && prepared == that.prepared
                && java.util.Objects.equals(worldId, that.worldId)
                && java.util.Objects.equals(domainId, that.domainId)
                && java.util.Objects.equals(nodeKey, that.nodeKey)
                && kind == that.kind
                && java.util.Objects.equals(identity, that.identity)
                && java.util.Objects.equals(controller, that.controller)
                && java.util.Objects.equals(published, that.published)
                && java.util.Objects.equals(partial, that.partial)
                && java.util.Objects.equals(failed, that.failed);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(worldId, domainId, nodeKey, kind, planSequence, position,
                expectedVersion, writeSetDigest, rows, identity, controller, published, partial,
                failed, prepared);
        }

        @Override
        public String toString() {
            return "ReserveRequest[worldId=" + worldId + ", domainId=" + domainId + ", nodeKey="
                + nodeKey + ", kind=" + kind + ", planSequence=" + planSequence + ", position="
                + position + ", expectedVersion=" + expectedVersion + ", writeSetDigest="
                + writeSetDigest + ", rows=" + rows + ", identity=" + identity + ", controller="
                + controller + ", published=" + published + ", partial=" + partial + ", failed="
                + failed + ", prepared=" + prepared + "]";
        }
    }

    /** The room a reservation promises: the largest terminal the line may report. */
    public record Covered(int maxRecords, int maxBytes) {
    }

    /** What a publish action reported. The unit count is its own number: it is never read out of
     * the rows of the record or the field names it declares. */
    public static final class Outcome {

        private final Terminal terminal;
        private final String operationKind;
        private final List<String> rows;
        private final int unitCount;
        private final String note;
        private volatile EffectStore.PreparedPayload prepared;
        private volatile EffectStore.Effect cachedEffect;

        public Outcome(Terminal terminal, String operationKind, List<String> rows, int unitCount,
                       String note) {
            this.terminal = terminal;
            this.operationKind = operationKind == null ? "" : operationKind;
            this.rows = List.copyOf(rows == null ? List.of() : rows);
            this.unitCount = unitCount;
            this.note = note == null ? "" : note;
        }

        public Terminal terminal() {
            return terminal;
        }

        public String operationKind() {
            return operationKind;
        }

        public List<String> rows() {
            return rows;
        }

        public int unitCount() {
            return unitCount;
        }

        public String note() {
            return note;
        }

        public String label() {
            return note.isEmpty() ? terminal.name() : terminal.name() + "|" + note;
        }

        /** Precomputes normalized rows, UTF-8 byte charge, and content digest off the server thread. */
        public void precomputeCharge() {
            if (prepared == null) {
                prepared = EffectStore.preparePayload(operationKind, label(), rows);
            }
        }

        /** Precomputes charge and caches the bound Effect instance off the server thread. */
        public void precomputeCharge(long effectRef) {
            EffectStore.PreparedPayload payload = prepared;
            if (payload == null) {
                payload = EffectStore.preparePayload(operationKind, label(), rows);
                prepared = payload;
            }
            if (cachedEffect == null || cachedEffect.effectRef() != effectRef) {
                cachedEffect = new EffectStore.Effect(effectRef, operationKind, label(), rows,
                    payload, true);
            }
        }

        EffectStore.PreparedPayload preparedPayload() {
            return prepared;
        }

        public EffectStore.Effect asEffect(long effectRef) {
            EffectStore.Effect cached = cachedEffect;
            if (cached != null && cached.effectRef() == effectRef) {
                return cached;
            }
            return new EffectStore.Effect(effectRef, operationKind, label(), rows, prepared, true);
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            return other instanceof Outcome that
                && terminal == that.terminal
                && unitCount == that.unitCount
                && operationKind.equals(that.operationKind)
                && rows.equals(that.rows)
                && note.equals(that.note);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(terminal, operationKind, rows, unitCount, note);
        }

        @Override
        public String toString() {
            return "Outcome[terminal=" + terminal + ", operationKind=" + operationKind
                + ", rows=" + rows + ", unitCount=" + unitCount + ", note=" + note + "]";
        }
    }
}
