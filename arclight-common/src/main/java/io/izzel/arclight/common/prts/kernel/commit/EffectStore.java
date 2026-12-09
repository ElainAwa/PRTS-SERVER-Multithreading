/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.commit;

import io.izzel.arclight.common.prts.kernel.codes.RejectCode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;

/** The typed effect records one commit line may point at: one immutable record per line that
 * declares one, bounded by the bytes and by the record count the store was built with, and never
 * evicted while a line still holds it.
 *
 * <p>Room is taken before anything is stored: a reservation charges the record it will hold and
 * freezes what it charged for, so a second record cannot be admitted into room the first one already
 * owns and a reservation cannot be filled with another record of the same length. A store built with
 * no room at all is refused rather than accepted as an empty and always-failing table.
 *
 * <p>Room alone may also be reserved, for a line whose outcome is not known until the side effect
 * has run: that reservation promises how many records and how many bytes the terminal record will
 * take, and the record is written inside that promise without asking for room again. A terminal
 * record that outgrows its promise is not written and not thrown away: it is counted as an
 * integrity fault and stays readable, and the store answers every later reservation with a refusal.
 *
 * <p>Room is handed out only while the store is whole: once a terminal record outgrew its promise
 * the store is halted, and every later reservation is refused on every path, the freeze path
 * included.
 *
 * <p>Every method that reads the ledgers and then moves them runs under the store's monitor, so a
 * handle is checked and consumed in one step: of two threads ending the same room-only handle one
 * terminal is admitted and the other is answered as a handle this store does not hold, and no ledger
 * is moved twice. What a caller reads of those ledgers is read under the same monitor.
 *
 * <p>The store is in memory only: nothing here writes a file, so nothing here survives a restart.
 * A reference that cannot be resolved is answered as missing and never as an empty record. */
public final class EffectStore {

    /** Precomputed normalized rows, declared fields, byte charge, and hex digest for one effect. */
    static final class PreparedPayload {
        final List<String> content;
        final List<String> declared;
        final long charge;
        final String digestHex;

        PreparedPayload(List<String> content, List<String> declared, long charge, String digestHex) {
            this.content = content;
            this.declared = declared;
            this.charge = charge;
            this.digestHex = digestHex;
        }
    }

    static PreparedPayload preparePayload(String operationKind, String outcome, List<String> rows) {
        List<String> content = normalize(rows);
        List<String> declared = declaredOf(content);
        long bytes = HEADER_BYTES + utf8(operationKind) + utf8(outcome);
        long hash = OFFSET_BASIS;
        for (int i = 0, n = content.size(); i < n; i++) {
            String row = content.get(i);
            int len = row.length();
            bytes += ROW_BYTES;
            for (int j = 0; j < len; j++) {
                char c = row.charAt(j);
                hash = (hash ^ c) * PRIME;
                if (c < 0x80) {
                    bytes += 1;
                } else if (c < 0x800) {
                    bytes += 2;
                } else if (Character.isHighSurrogate(c) && j + 1 < len
                    && Character.isLowSurrogate(row.charAt(j + 1))) {
                    hash = (hash ^ row.charAt(j + 1)) * PRIME;
                    bytes += 4;
                    j++;
                } else {
                    bytes += 3;
                }
            }
            hash = (hash ^ '\n') * PRIME;
        }
        for (int i = 0, n = declared.size(); i < n; i++) {
            bytes += FIELD_BYTES + utf8(declared.get(i));
        }
        return new PreparedPayload(content, declared, bytes, Long.toHexString(hash));
    }

    /** One effect a producer declares: the operation, the outcome and the rows describing what was
     * published. The rows are normalized when the record is stored, not when they arrive. */
    public static final class Effect {

        private final long effectRef;
        private final String operationKind;
        private final String outcome;
        private final List<String> rows;
        private final PreparedPayload prepared;
        private final int cachedNormalizedRowCount;

        public Effect(long effectRef, String operationKind, String outcome, List<String> rows) {
            this(effectRef, operationKind, outcome, rows, null);
        }

        Effect(long effectRef, String operationKind, String outcome, List<String> rows,
               PreparedPayload prepared) {
            this(effectRef, operationKind, outcome, rows, prepared, false);
        }

        Effect(long effectRef, String operationKind, String outcome, List<String> rows,
               PreparedPayload prepared, boolean trustImmutableRows) {
            this.effectRef = effectRef;
            this.operationKind = operationKind == null ? "" : operationKind;
            this.outcome = outcome == null ? "" : outcome;
            this.rows = trustImmutableRows && rows != null ? rows
                : List.copyOf(rows == null ? List.of() : rows);
            this.prepared = prepared;
            this.cachedNormalizedRowCount = prepared != null ? prepared.content.size()
                : EffectStore.normalizedRowCount(this.rows);
        }

        public long effectRef() {
            return effectRef;
        }

        public String operationKind() {
            return operationKind;
        }

        public String outcome() {
            return outcome;
        }

        public List<String> rows() {
            return rows;
        }

        PreparedPayload prepared() {
            return prepared;
        }

        int normalizedRowCount() {
            return cachedNormalizedRowCount;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            return other instanceof Effect that
                && effectRef == that.effectRef
                && operationKind.equals(that.operationKind)
                && outcome.equals(that.outcome)
                && rows.equals(that.rows);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(effectRef, operationKind, outcome, rows);
        }

        @Override
        public String toString() {
            return "Effect[effectRef=" + effectRef + ", operationKind=" + operationKind
                + ", outcome=" + outcome + ", rows=" + rows + "]";
        }
    }

    /** A stored record: the normalized rows, the field names they declare, the digest of the rows
     * read as bytes, the room it takes and the order it was stored in. */
    public record Recorded(long effectRef, String operationKind, String outcome, List<String> declared,
                           List<String> content, String contentDigest, int bytes, long sequence) {

        public Recorded {
            declared = List.copyOf(declared);
            content = List.copyOf(content);
        }
    }

    /** The room one effect was charged for, and the record that room was charged for: the normalized
     * content, the operation and the outcome are frozen here, so the reservation is a statement of
     * what will be stored and not only of how much room it takes. */
    public record Slot(long ticket, long effectRef, int bytes, String operationKind, String outcome,
                       String contentDigest, List<String> content) {

        public Slot {
            content = List.copyOf(content == null ? List.of() : content);
        }
    }

    /** What one reservation or one store did. */
    public record Result(boolean admitted, RejectCode code, Slot slot, Recorded record) {
    }

    /** A reservation of room alone: the reference the terminal record will carry, the records and
     * bytes it may take, and the store that handed it out. The record itself is not known yet, which
     * is why this is a second protocol and not a relaxation of the first one. */
    public record CapacitySlot(long ticket, long effectRef, int maxRecords, int maxBytes, long storeId) {
    }

    /** What one room-only reservation did. */
    public record CapacityResult(boolean admitted, RejectCode code, CapacitySlot slot, Recorded record) {
    }

    /** Room a held capacity slot has grown by: the effective terminal bound of that slot is its own
     * immutable promise plus this addition, so the public slot value never changes. */
    private record Grow(int records, int bytes) {

        private Grow plus(Grow other) {
            return new Grow(records + other.records, bytes + other.bytes);
        }
    }

    private static final int HEADER_BYTES = 48;
    private static final int ROW_BYTES = 4;
    private static final int FIELD_BYTES = 4;
    private static final int NAME_BYTES = 4;
    private static final long OFFSET_BASIS = 0xcbf29ce484222325L;
    private static final long PRIME = 0x100000001b3L;

    private static final AtomicLong STORE_IDS = new AtomicLong(1L);

    private static <V> it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<V> stableLongMap() {
        return new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(64) {
            @Override
            protected void rehash(int newN) {
                if (newN < this.n) {
                    return;
                }
                super.rehash(newN);
            }
        };
    }

    private final long storeId = STORE_IDS.getAndIncrement();
    private final int capacityBytes;
    private final int capacityRecords;
    private final MonotonicLongMaps.ObjMap<Recorded> records = new MonotonicLongMaps.ObjMap<>();
    /** The published archive is bounded by a two-generation modulo ring sized from the live
     * record room: every published row is consumed here, so rotation drops old entries in O(1). */
    private final int archiveCap;
    private long[] consumedKeys;
    private Recorded[] consumedVals;
    private int[] consumedGens;
    private int consumedMask;
    private int consumedGeneration = 1;
    private int consumedCurrentCount;
    private it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Recorded> consumedOverflowCurrent;
    private it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Recorded> consumedOverflowPrevious;
    private final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Slot> slots = stableLongMap();
    private final MonotonicLongMaps.ObjMap<CapacitySlot> capacitySlots =
        new MonotonicLongMaps.ObjMap<>();
    private final MonotonicLongMaps.LongSet reservedEffectRefs =
        new MonotonicLongMaps.LongSet();
    /** The extra room each still-held capacity slot has grown by, keyed by that slot's ticket. The
     * slot value itself stays immutable and exact; only its effective bound moves. */
    private final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Grow> additionalCapacity =
        stableLongMap();
    private final MonotonicLongMaps.LongMap pins = new MonotonicLongMaps.LongMap(0L);
    private int usedBytes;
    private int reservedBytes;
    private int capacityReservedBytes;
    private int capacityReservedRecords;
    private long tickets;
    private long sequence;
    private long stored;
    private long refused;
    private long released;
    private long consumedRecords;
    private long committed;
    private long evicted;
    private long missing;
    private long evictionRefusals;
    private long capacityReserved;
    private long capacityFinalized;
    private long capacityReleased;
    private long foreignHandles;
    private long integrityFaults;
    private long maxRecordedRef = Long.MIN_VALUE;
    private volatile boolean halted;
    private String integrityReason = "";

    /** A store with no byte or no record room is not executable: it is refused here instead of
     * answering every reservation with a refusal while it looks like an empty and healthy table. */
    public EffectStore(int capacityBytes, int capacityRecords) {
        if (capacityBytes <= 0 || capacityRecords <= 0) {
            throw new IllegalArgumentException("an effect store needs room in bytes and in records: "
                + capacityBytes + " bytes, " + capacityRecords + " records");
        }
        this.capacityBytes = capacityBytes;
        this.capacityRecords = capacityRecords;
        this.archiveCap = Math.max(1024L, (long) capacityRecords * 2L) > Integer.MAX_VALUE
            ? Integer.MAX_VALUE : Math.max(1024, capacityRecords * 2);
    }

    /** Charges the room one effect will take and freezes the record it charged for. Nothing is
     * stored yet; the slot is filled by {@link #commit} or given back by {@link #release}. */
    public synchronized Result reserve(Effect effect) {
        if (halted) {
            refused++;
            return new Result(false, RejectCode.QUEUE_CAP_EXCEEDED, null, null);
        }
        if (effect == null || effect.effectRef() <= 0L) {
            refused++;
            return new Result(false, RejectCode.COUNTER_MISSING, null, null);
        }
        List<String> content = normalize(effect.rows());
        long charge = chargedBytes(effect.operationKind(), effect.outcome(), content);
        if (records.containsKey(effect.effectRef()) || holdsTicketFor(effect.effectRef())
            || !fitsRecords(records.size(), slots.size() + capacityReservedRecords + 1L, capacityRecords)
            || !fitsBytes(usedBytes, reservedBytes + capacityReservedBytes, charge, capacityBytes)) {
            refused++;
            return new Result(false, RejectCode.QUEUE_CAP_EXCEEDED, null, null);
        }
        Slot slot = new Slot(++tickets, effect.effectRef(), (int) charge, effect.operationKind(),
            effect.outcome(), digestOf(content), content);
        slots.put(slot.ticket(), slot);
        reservedEffectRefs.add(slot.effectRef());
        reservedBytes += slot.bytes();
        return new Result(true, null, slot, null);
    }

    /** Stores the record one reservation was charged for. The frozen record and the one that arrives
     * are compared field by field, so a record that changed in between is refused and its room is
     * given back even when the two are the same length. */
    public synchronized Result commit(Slot slot, Effect effect) {
        Slot held = slot == null ? null : slots.get(slot.ticket());
        if (held == null || effect == null || held.effectRef() != effect.effectRef()) {
            refused++;
            return new Result(false, RejectCode.COUNTER_MISSING, null, null);
        }
        if (held != slot) {
            // The handle this store saved is the only one that may fill this slot: a slot of another
            // store carries the same ticket number and an equal value, and would take the room of a
            // reservation it never made.
            foreignHandles++;
            refused++;
            return new Result(false, RejectCode.COUNTER_MISSING, null, null);
        }
        List<String> content = normalize(effect.rows());
        if (!isTheReservedRecord(held, effect, content)) {
            release(held);
            refused++;
            return new Result(false, RejectCode.VERSION_MISMATCH, null, null);
        }
        slots.remove(held.ticket());
        reservedEffectRefs.remove(held.effectRef());
        reservedBytes -= held.bytes();
        Recorded record = new Recorded(effect.effectRef(), effect.operationKind(), effect.outcome(),
            declaredOf(content), content, held.contentDigest(), held.bytes(), ++sequence);
        records.put(record.effectRef(), record);
        if (record.effectRef() > maxRecordedRef) {
            maxRecordedRef = record.effectRef();
        }
        pins.put(record.effectRef(), 1);
        usedBytes += held.bytes();
        stored++;
        committed++;
        return new Result(true, null, null, record);
    }

    private static boolean isTheReservedRecord(Slot held, Effect arriving, List<String> content) {
        return held.bytes() == chargedBytes(arriving.operationKind(), arriving.outcome(), content)
            && held.operationKind().equals(arriving.operationKind())
            && held.outcome().equals(arriving.outcome())
            && held.content().equals(content)
            && held.contentDigest().equals(digestOf(content));
    }

    /** Gives back a reservation that was not used. A ticket that is not held is a no-op, and a
     * handle another store handed out is refused instead of giving back this store's room. */
    public synchronized boolean release(Slot slot) {
        Slot held = slot == null ? null : slots.get(slot.ticket());
        if (held == null || held != slot) {
            if (slot != null) {
                foreignHandles++;
            }
            return false;
        }
        slots.remove(held.ticket());
        reservedEffectRefs.remove(held.effectRef());
        reservedBytes -= held.bytes();
        released++;
        return true;
    }

    /** Charges room for a record whose outcome is not known yet: the room covers the largest of the
     * terminal variants the caller declares, and the record is written later inside that promise. */
    public synchronized CapacityResult reserveCapacity(long effectRef, int maxRecords, int maxBytes) {
        if (halted) {
            refused++;
            return new CapacityResult(false, RejectCode.QUEUE_CAP_EXCEEDED, null, null);
        }
        if (effectRef <= 0L || maxRecords <= 0 || maxBytes <= 0) {
            refused++;
            return new CapacityResult(false, RejectCode.COUNTER_MISSING, null, null);
        }
        if (records.containsKey(effectRef) || holdsTicketFor(effectRef)
            || !fitsRecords(records.size(), slots.size() + capacityReservedRecords + (long) maxRecords,
                capacityRecords)
            || !fitsBytes(usedBytes, reservedBytes + capacityReservedBytes + (long) maxBytes, 0L,
                capacityBytes)) {
            refused++;
            return new CapacityResult(false, RejectCode.QUEUE_CAP_EXCEEDED, null, null);
        }
        CapacitySlot slot = new CapacitySlot(++tickets, effectRef, maxRecords, maxBytes, storeId);
        capacitySlots.put(slot.ticket(), slot);
        reservedEffectRefs.add(effectRef);
        capacityReservedBytes += maxBytes;
        capacityReservedRecords += maxRecords;
        capacityReserved++;
        return new CapacityResult(true, null, slot, null);
    }

    /** Reserves capacity slots directly into a {@link CapacitySlot} array under one monitor
     * acquisition, avoiding per-row result wrappers; returns null with no state changes on refusal. */
    synchronized CapacitySlot[] reserveCapacitySlotsArray(long[] effectRefs, int[] maxRecords,
                                                          int[] maxBytes, int count) {
        if (halted || count <= 0) {
            return null;
        }
        long totalRecords = 0L;
        long totalBytes = 0L;
        long maxRec = maxRecordedRef;
        boolean checkRecords = !records.isEmpty();
        for (int i = 0; i < count; i++) {
            long ref = effectRefs[i];
            int recs = maxRecords[i];
            int bytes = maxBytes[i];
            if (ref <= 0L || recs <= 0 || bytes <= 0) {
                return null;
            }
            if (checkRecords && ref <= maxRec && records.containsKey(ref)) {
                return null;
            }
            totalRecords += recs;
            totalBytes += bytes;
        }
        if (!fitsRecords(records.size(), slots.size() + capacityReservedRecords + totalRecords,
                capacityRecords)
            || !fitsBytes(usedBytes, reservedBytes + capacityReservedBytes + totalBytes, 0L,
                capacityBytes)) {
            return null;
        }
        CapacitySlot[] reserved = new CapacitySlot[count];
        long baseTicket = tickets + 1L;
        for (int i = 0; i < count; i++) {
            long ref = effectRefs[i];
            if (!reservedEffectRefs.add(ref)) {
                for (int r = 0; r < i; r++) {
                    reservedEffectRefs.remove(effectRefs[r]);
                }
                return null;
            }
            reserved[i] = new CapacitySlot(baseTicket + i, ref, maxRecords[i], maxBytes[i], storeId);
        }
        tickets += count;
        capacitySlots.putContiguous(baseTicket, reserved, count);
        capacityReservedBytes += (int) totalBytes;
        capacityReservedRecords += (int) totalRecords;
        capacityReserved += count;
        return reserved;
    }

    /** Reserves capacity slots for an all-or-nothing batch under one monitor acquisition; returns
     * null with no state or counter changes if any row is invalid, duplicated, or exceeds room so the
     * caller can fall back to per-row admission with exact refusal accounting. */
    public synchronized CapacityResult[] reserveCapacityBatch(long[] effectRefs, int[] maxRecords,
                                                              int[] maxBytes, int count) {
        if (halted || count <= 0) {
            return null;
        }
        long totalRecords = 0L;
        long totalBytes = 0L;
        long maxRec = maxRecordedRef;
        boolean checkRecords = !records.isEmpty();
        for (int i = 0; i < count; i++) {
            long ref = effectRefs[i];
            int recs = maxRecords[i];
            int bytes = maxBytes[i];
            if (ref <= 0L || recs <= 0 || bytes <= 0) {
                return null;
            }
            if (checkRecords && ref <= maxRec && records.containsKey(ref)) {
                return null;
            }
            totalRecords += recs;
            totalBytes += bytes;
        }
        if (!fitsRecords(records.size(), slots.size() + capacityReservedRecords + totalRecords,
                capacityRecords)
            || !fitsBytes(usedBytes, reservedBytes + capacityReservedBytes + totalBytes, 0L,
                capacityBytes)) {
            return null;
        }
        CapacityResult[] results = new CapacityResult[count];
        for (int i = 0; i < count; i++) {
            long ref = effectRefs[i];
            if (!reservedEffectRefs.add(ref)) {
                for (int r = 0; r < i; r++) {
                    capacitySlots.remove(results[r].slot().ticket());
                    reservedEffectRefs.remove(effectRefs[r]);
                }
                tickets -= i;
                return null;
            }
            CapacitySlot slot = new CapacitySlot(++tickets, ref, maxRecords[i], maxBytes[i], storeId);
            capacitySlots.put(slot.ticket(), slot);
            results[i] = new CapacityResult(true, null, slot, null);
        }
        capacityReservedBytes += (int) totalBytes;
        capacityReservedRecords += (int) totalRecords;
        capacityReserved += count;
        return results;
    }

    /** Writes the terminal record inside the room that was reserved for it. The promise is the
     * bound: a record that outgrows it is not written, not billed and not dropped quietly. The handle
     * is looked up and consumed in one step, so one reservation ends exactly once. */
    public synchronized CapacityResult finalizeCapacity(CapacitySlot slot, Effect terminal) {
        CapacitySlot held = slot == null ? null : capacitySlots.get(slot.ticket());
        if (held == null || held != slot || slot.storeId() != storeId || terminal == null
            || terminal.effectRef() != held.effectRef()) {
            foreignHandles++;
            return new CapacityResult(false, RejectCode.COUNTER_MISSING, null, null);
        }
        List<String> content;
        List<String> declared;
        long charge;
        String digestHex;
        PreparedPayload pre = terminal.prepared();
        if (pre != null) {
            content = pre.content;
            declared = pre.declared;
            charge = pre.charge;
            digestHex = pre.digestHex;
        } else {
            content = normalize(terminal.rows());
            declared = declaredOf(content);
            long[] hashOut = new long[1];
            charge = chargedBytesAndDigest(terminal.operationKind(), terminal.outcome(), content,
                declared, hashOut);
            digestHex = Long.toHexString(hashOut[0]);
        }
        Grow grow = additionalCapacity.isEmpty() ? null : additionalCapacity.get(held.ticket());
        int maxRecords = held.maxRecords() + (grow == null ? 0 : grow.records());
        int maxBytes = held.maxBytes() + (grow == null ? 0 : grow.bytes());
        if (content.size() > maxRecords || charge > maxBytes) {
            // The prompt bound was wrong or the outcome grew past it. The room is not raised after
            // the side effect, and the audit is not thrown away: the item stays reserved and
            // readable while the store stops handing out room.
            integrityFaults++;
            halted = true;
            integrityReason = "reserved-bound-exceeded";
            return new CapacityResult(false, RejectCode.QUEUE_CAP_EXCEEDED, held, null);
        }
        capacitySlots.remove(held.ticket());
        reservedEffectRefs.remove(held.effectRef());
        if (grow != null) {
            additionalCapacity.remove(held.ticket());
        }
        capacityReservedBytes -= maxBytes;
        capacityReservedRecords -= maxRecords;
        Recorded record = new Recorded(terminal.effectRef(), terminal.operationKind(),
            terminal.outcome(), declared, content, digestHex, (int) charge,
            ++sequence);
        records.put(record.effectRef(), record);
        if (record.effectRef() > maxRecordedRef) {
            maxRecordedRef = record.effectRef();
        }
        pins.put(record.effectRef(), 1);
        usedBytes += record.bytes();
        stored++;
        committed++;
        capacityFinalized++;
        return new CapacityResult(true, null, null, record);
    }

    /** Finalizes a batch of capacity slots under one monitor acquisition. */
    public synchronized CapacityResult[] finalizeCapacityBatch(CapacitySlot[] slots,
                                                               Effect[] terminals, int count) {
        CapacityResult[] results = new CapacityResult[count];
        boolean noAdditional = additionalCapacity.isEmpty();
        long localStoreId = this.storeId;
        int freedBytes = 0;
        int freedRecords = 0;
        int addedBytes = 0;
        int fastDone = 0;
        for (int i = 0; i < count; i++) {
            CapacitySlot slot = slots[i];
            Effect terminal = terminals[i];
            PreparedPayload pre = terminal == null ? null : terminal.prepared();
            if (noAdditional && pre != null && slot != null && slot.storeId() == localStoreId) {
                CapacitySlot held = capacitySlots.get(slot.ticket());
                if (held == slot && terminal.effectRef() == held.effectRef()
                    && pre.content.size() <= held.maxRecords() && pre.charge <= held.maxBytes()) {
                    capacitySlots.remove(held.ticket());
                    reservedEffectRefs.remove(held.effectRef());
                    freedBytes += held.maxBytes();
                    freedRecords += held.maxRecords();
                    Recorded record = new Recorded(terminal.effectRef(), terminal.operationKind(),
                        terminal.outcome(), pre.declared, pre.content, pre.digestHex,
                        (int) pre.charge, ++sequence);
                    records.put(record.effectRef(), record);
                    if (record.effectRef() > maxRecordedRef) {
                        maxRecordedRef = record.effectRef();
                    }
                    pins.put(record.effectRef(), 1L);
                    addedBytes += record.bytes();
                    fastDone++;
                    results[i] = new CapacityResult(true, null, null, record);
                    continue;
                }
            }
            if (fastDone > 0) {
                capacityReservedBytes -= freedBytes;
                capacityReservedRecords -= freedRecords;
                usedBytes += addedBytes;
                stored += fastDone;
                committed += fastDone;
                capacityFinalized += fastDone;
                freedBytes = 0;
                freedRecords = 0;
                addedBytes = 0;
                fastDone = 0;
            }
            results[i] = finalizeCapacity(slot, terminal);
            noAdditional = additionalCapacity.isEmpty();
        }
        if (fastDone > 0) {
            capacityReservedBytes -= freedBytes;
            capacityReservedRecords -= freedRecords;
            usedBytes += addedBytes;
            stored += fastDone;
            committed += fastDone;
            capacityFinalized += fastDone;
        }
        return results;
    }

    /** Zero-allocation fast finalization for an all-prepared batch; returns false without mutating
     * any state if any slot cannot take the direct path. */
    synchronized boolean finalizeCapacityBatchFast(java.util.List<CommitTicket> tickets,
                                                   java.util.List<CommitTicket.Outcome> outcomes,
                                                   int count) {
        return finalizeCapacityBatchFast(tickets, outcomes, count, false);
    }

    /** Fast finalization for an all-prepared batch with optional immediate archival into the
     * consumed ring when the caller has already verified that every row will consume without fault. */
    synchronized boolean finalizeCapacityBatchFast(java.util.List<CommitTicket> tickets,
                                                   java.util.List<CommitTicket.Outcome> outcomes,
                                                   int count, boolean consumeImmediately) {
        if (!additionalCapacity.isEmpty()) {
            return false;
        }
        long localStoreId = this.storeId;
        long firstCapTicket = tickets.get(0).effectSlot() == null ? Long.MIN_VALUE
            : tickets.get(0).effectSlot().ticket();
        boolean contiguousCapTickets = firstCapTicket != Long.MIN_VALUE;
        for (int i = 0; i < count; i++) {
            CommitTicket t = tickets.get(i);
            CapacitySlot slot = t.effectSlot();
            if (slot == null || slot.storeId() != localStoreId) {
                return false;
            }
            if (contiguousCapTickets && slot.ticket() != firstCapTicket + i) {
                contiguousCapTickets = false;
            }
            CapacitySlot held = capacitySlots.get(slot.ticket());
            if (held != slot) {
                return false;
            }
            long expectedRef = t.identity().effectRef();
            CommitTicket.Outcome o = outcomes.get(i);
            PreparedPayload pre = o.preparedPayload();
            if (pre == null || expectedRef != held.effectRef()
                || pre.content.size() > held.maxRecords() || pre.charge > held.maxBytes()) {
                return false;
            }
        }
        if (contiguousCapTickets) {
            capacitySlots.removeContiguous(firstCapTicket, count);
        }
        int freedBytes = 0;
        int freedRecords = 0;
        int addedBytes = 0;
        long seq = sequence;
        long maxRef = maxRecordedRef;
        int genLimit = Math.max(1, archiveCap / 2);
        int keepConsumedStart = 0;
        if (consumeImmediately && count > genLimit * 2) {
            keepConsumedStart = count - genLimit * 2;
            consumedOverflowPrevious = null;
            consumedOverflowCurrent = null;
            consumedGeneration += 2;
            consumedCurrentCount = 0;
        }
        for (int i = 0; i < count; i++) {
            CommitTicket t = tickets.get(i);
            CapacitySlot held = t.effectSlot();
            CommitTicket.Outcome o = outcomes.get(i);
            PreparedPayload pre = o.preparedPayload();
            if (!contiguousCapTickets) {
                capacitySlots.remove(held.ticket());
            }
            long ref = held.effectRef();
            reservedEffectRefs.remove(ref);
            freedBytes += held.maxBytes();
            freedRecords += held.maxRecords();
            ++seq;
            if (ref > maxRef) {
                maxRef = ref;
            }
            if (consumeImmediately) {
                if (i >= keepConsumedStart) {
                    Recorded record = new Recorded(ref, o.operationKind(), o.label(), pre.declared,
                        pre.content, pre.digestHex, (int) pre.charge, seq);
                    putConsumed(ref, record);
                }
            } else {
                Recorded record = new Recorded(ref, o.operationKind(), o.label(), pre.declared,
                    pre.content, pre.digestHex, (int) pre.charge, seq);
                records.put(ref, record);
                pins.put(ref, 1L);
                addedBytes += record.bytes();
            }
        }
        sequence = seq;
        maxRecordedRef = maxRef;
        capacityReservedBytes -= freedBytes;
        capacityReservedRecords -= freedRecords;
        stored += count;
        committed += count;
        capacityFinalized += count;
        if (consumeImmediately) {
            consumedRecords += count;
        } else {
            usedBytes += addedBytes;
        }
        return true;
    }

    /** Whether the exact capacity slot is still held. A slot that already ended (finalized or
     * released) answers false, so a late mutation cannot append past a reservation that is gone. */
    public synchronized boolean holdsCapacitySlot(CapacitySlot slot) {
        return slot != null && capacitySlots.get(slot.ticket()) == slot
            && slot.storeId() == storeId;
    }

    /** Gives back room that was reserved and not used. The handle is looked up and given back in
     * one step, so a give-back that races the terminal of the same handle loses to it. */
    public synchronized boolean releaseCapacity(CapacitySlot slot) {
        CapacitySlot held = slot == null ? null : capacitySlots.get(slot.ticket());
        if (held == null || held != slot || slot.storeId() != storeId) {
            foreignHandles++;
            return false;
        }
        capacitySlots.remove(held.ticket());
        reservedEffectRefs.remove(held.effectRef());
        Grow grow = additionalCapacity.remove(held.ticket());
        capacityReservedBytes -= held.maxBytes() + (grow == null ? 0 : grow.bytes());
        capacityReservedRecords -= held.maxRecords() + (grow == null ? 0 : grow.records());
        capacityReleased++;
        return true;
    }

    /** Grows the room a still-held capacity slot promises, before its terminal is written. The slot
     * value itself stays the immutable handle the reservation handed out; the addition is kept beside
     * it, so the effective bound is the slot plus this room. The check and both ledger moves run
     * under the monitor: an addition that does not fit leaves every ledger and the held slot exactly
     * where they were, and the ticket can still finish inside its original promise. */
    public synchronized boolean reserveAdditionalCapacity(CapacitySlot slot, int deltaRecords,
                                                          int deltaBytes) {
        if (halted) {
            refused++;
            return false;
        }
        CapacitySlot held = slot == null ? null : capacitySlots.get(slot.ticket());
        if (held == null || held != slot || slot.storeId() != storeId) {
            if (slot != null) {
                foreignHandles++;
            }
            return false;
        }
        if (deltaRecords < 0 || deltaBytes < 0 || (deltaRecords == 0 && deltaBytes == 0)) {
            refused++;
            return false;
        }
        long grownRecords = (long) capacityReservedRecords + deltaRecords;
        long grownBytes = (long) capacityReservedBytes + deltaBytes;
        if (grownRecords > Integer.MAX_VALUE || grownBytes > Integer.MAX_VALUE
            || !fitsRecords(records.size(), (long) slots.size() + grownRecords, capacityRecords)
            || !fitsBytes(usedBytes, (long) reservedBytes + grownBytes, 0L, capacityBytes)) {
            refused++;
            return false;
        }
        Grow previous = additionalCapacity.get(held.ticket());
        Grow addition = new Grow(deltaRecords, deltaBytes);
        additionalCapacity.put(held.ticket(),
            previous == null ? addition : previous.plus(addition));
        capacityReservedRecords = (int) grownRecords;
        capacityReservedBytes = (int) grownBytes;
        return true;
    }

    private static final long CONSUMED_EMPTY = Long.MIN_VALUE;
    private static final int CONSUMED_MAX_CAP = 65536;

    private void putConsumed(long effectRef, Recorded record) {
        int genLimit = Math.max(1, archiveCap / 2);
        if (effectRef != CONSUMED_EMPTY) {
            if (consumedKeys == null) {
                int cap = Math.min(CONSUMED_MAX_CAP,
                    Math.max(256, Integer.highestOneBit(Math.max(1, archiveCap) - 1) << 2));
                consumedKeys = new long[cap];
                java.util.Arrays.fill(consumedKeys, CONSUMED_EMPTY);
                consumedVals = new Recorded[cap];
                consumedGens = new int[cap];
                consumedMask = cap - 1;
            }
            int s = (int) effectRef & consumedMask;
            long existing = consumedKeys[s];
            if (existing == effectRef) {
                if (consumedGens[s] != consumedGeneration) {
                    consumedGens[s] = consumedGeneration;
                    consumedCurrentCount++;
                }
                consumedVals[s] = record;
                maybeRotateConsumed(genLimit);
                return;
            }
            if (existing == CONSUMED_EMPTY || consumedGens[s] < consumedGeneration - 1) {
                consumedKeys[s] = effectRef;
                consumedVals[s] = record;
                consumedGens[s] = consumedGeneration;
                consumedCurrentCount++;
                maybeRotateConsumed(genLimit);
                return;
            }
        }
        if (consumedOverflowCurrent == null) {
            consumedOverflowCurrent = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(64);
        }
        if (consumedOverflowCurrent.put(effectRef, record) == null) {
            consumedCurrentCount++;
        }
        maybeRotateConsumed(genLimit);
    }

    private void maybeRotateConsumed(int genLimit) {
        if (consumedCurrentCount >= genLimit) {
            consumedOverflowPrevious = consumedOverflowCurrent;
            consumedOverflowCurrent = null;
            consumedGeneration++;
            consumedCurrentCount = 0;
        }
    }

    private Recorded getConsumed(long effectRef) {
        if (effectRef != CONSUMED_EMPTY && consumedKeys != null) {
            int s = (int) effectRef & consumedMask;
            if (consumedKeys[s] == effectRef && consumedGens[s] >= consumedGeneration - 1) {
                return consumedVals[s];
            }
        }
        if (consumedOverflowCurrent != null) {
            Recorded r = consumedOverflowCurrent.get(effectRef);
            if (r != null) {
                return r;
            }
        }
        return consumedOverflowPrevious == null ? null : consumedOverflowPrevious.get(effectRef);
    }

    /** Moves one published record out of the live room into the published archive: the record stays
     * readable for the line that points at it, while the bytes and record slot are free again. Only
     * a record the publication path consumed goes here; it is not an eviction of an audited line. */
    public synchronized boolean consume(long effectRef) {
        Recorded record = records.remove(effectRef);
        if (record == null) {
            missing++;
            return false;
        }
        if (!pins.isEmpty()) {
            pins.remove(effectRef);
        }
        usedBytes -= record.bytes();
        putConsumed(effectRef, record);
        consumedRecords++;
        return true;
    }

    /** Consumes a batch of published records under one lock, returning per-item results. */
    public synchronized boolean[] consumeBatch(long[] effectRefs, int count) {
        boolean[] results = new boolean[count];
        boolean hasPins = !pins.isEmpty();
        for (int i = 0; i < count; i++) {
            long effectRef = effectRefs[i];
            Recorded record = records.remove(effectRef);
            if (record == null) {
                missing++;
                results[i] = false;
                continue;
            }
            if (hasPins) {
                pins.remove(effectRef);
            }
            usedBytes -= record.bytes();
            putConsumed(effectRef, record);
            consumedRecords++;
            results[i] = true;
        }
        return results;
    }

    /** The stored record one reference names, or null and a missing count when there is none. */
    public synchronized Recorded record(long effectRef) {
        Recorded record = records.get(effectRef);
        if (record == null) {
            record = getConsumed(effectRef);
        }
        if (record == null) {
            missing++;
            if (UpdateIdentityTrace.on()) {
                UpdateIdentityTrace.line("effect", "", "effectRef=" + effectRef, "found=0");
            }
        } else if (UpdateIdentityTrace.on()) {
            UpdateIdentityTrace.line("effect", "", "effectRef=" + effectRef, "found=1");
        }
        return record;
    }

    /** Adds one reference to a stored record. The line that points at a record holds one. */
    public synchronized boolean pin(long effectRef) {
        if (!records.containsKey(effectRef)) {
            missing++;
            return false;
        }
        pins.addTo(effectRef, 1);
        return true;
    }

    /** Looks up and unpins a batch of effect references under one monitor acquisition; matches
     * per-entry {@link #record(long)} followed by {@link #unpin(long)} when found. */
    public synchronized void takeAndUnpinBatch(long[] effectRefs, Recorded[] out, int count) {
        boolean traceOn = UpdateIdentityTrace.on();
        boolean noLive = records.isEmpty();
        boolean noPins = pins.isEmpty();
        for (int i = 0; i < count; i++) {
            long effectRef = effectRefs[i];
            Recorded record = noLive ? null : records.get(effectRef);
            if (record == null) {
                record = getConsumed(effectRef);
            }
            if (record == null) {
                missing++;
                if (traceOn) {
                    UpdateIdentityTrace.line("effect", "", "effectRef=" + effectRef, "found=0");
                }
            } else {
                if (traceOn) {
                    UpdateIdentityTrace.line("effect", "", "effectRef=" + effectRef, "found=1");
                }
                if (!noPins) {
                    long held = pins.get(effectRef);
                    if (held == 1L) {
                        pins.remove(effectRef);
                    } else if (held > 1L) {
                        pins.put(effectRef, held - 1L);
                    }
                }
            }
            out[i] = record;
        }
    }

    /** Drops one reference from a stored record. */
    public synchronized boolean unpin(long effectRef) {
        long held = pins.get(effectRef);
        if (held <= 0L) {
            return false;
        }
        if (held == 1L) {
            pins.remove(effectRef);
        } else {
            pins.put(effectRef, held - 1L);
        }
        return true;
    }

    /** Drops a record and gives its room back. A record a line still holds is not evicted. */
    public synchronized boolean evict(long effectRef) {
        Recorded record = records.get(effectRef);
        if (record == null) {
            missing++;
            return false;
        }
        if (pins.get(effectRef) > 0L) {
            evictionRefusals++;
            return false;
        }
        records.remove(effectRef);
        usedBytes -= record.bytes();
        evicted++;
        return true;
    }

    private boolean holdsTicketFor(long effectRef) {
        return reservedEffectRefs.contains(effectRef);
    }

    /** The room one record of these rows is charged for, as the reservation will charge it: the
     * caller that promises a bound computes it with the same rule the store bills with. */
    public static List<String> normalizedRows(List<String> rows) {
        return normalize(rows == null ? List.of() : rows);
    }

    /** Fast row-count check matching {@code normalizedRows(rows).size()} without allocating a list
     * for the common single trimmed row case. */
    static int normalizedRowCount(List<String> rows) {
        if (rows == null || rows.isEmpty()) {
            return 0;
        }
        if (rows.size() == 1) {
            String row = rows.get(0);
            if (row == null) {
                return 0;
            }
            int len = row.length();
            if (len > 0 && row.charAt(0) > ' ' && row.charAt(len - 1) > ' ') {
                return 1;
            }
            return row.trim().isEmpty() ? 0 : 1;
        }
        return normalize(rows).size();
    }

    /** The digest of these rows, computed from the rows themselves: a reader that is handed a stored
     * record recomputes it instead of trusting the digest that came along with it. */
    public static String contentDigest(List<String> rows) {
        return digestOf(normalize(rows == null ? List.of() : rows));
    }

    /** The field names these rows declare, computed from the rows themselves, in the order the store
     * writes them. */
    public static List<String> declaredRows(List<String> rows) {
        return declaredOf(normalize(rows == null ? List.of() : rows));
    }

    public static long chargeOf(String operationKind, String outcome, List<String> rows) {
        return chargedBytes(operationKind == null ? "" : operationKind,
            outcome == null ? "" : outcome, normalize(rows == null ? List.of() : rows));
    }

    private static List<String> normalize(List<String> rows) {
        if (rows.size() == 1) {
            String row = rows.get(0);
            if (row != null) {
                int len = row.length();
                if (len > 0 && row.charAt(0) > ' ' && row.charAt(len - 1) > ' ') {
                    return List.of(row);
                }
                String trimmed = row.trim();
                if (!trimmed.isEmpty()) {
                    return List.of(trimmed);
                }
            }
            return List.of();
        }
        TreeSet<String> normalized = new TreeSet<>();
        for (String row : rows) {
            if (row == null) {
                continue;
            }
            int len = row.length();
            if (len > 0 && row.charAt(0) > ' ' && row.charAt(len - 1) > ' ') {
                normalized.add(row);
                continue;
            }
            String trimmed = row.trim();
            if (!trimmed.isEmpty()) {
                normalized.add(trimmed);
            }
        }
        return List.copyOf(normalized);
    }

    private static final List<String> DECLARED_ENTITY_ROW = List.of("entity");

    private static List<String> declaredOf(List<String> content) {
        if (content.size() == 1) {
            String row = content.get(0);
            int equals = row.indexOf('=');
            if (equals == 6 && row.startsWith("entity=")) {
                return DECLARED_ENTITY_ROW;
            }
            String candidate = equals < 0 ? row : row.substring(0, equals);
            int len = candidate.length();
            String name = (len > 0 && candidate.charAt(0) > ' ' && candidate.charAt(len - 1) > ' ')
                ? candidate : candidate.trim();
            return name.isEmpty() ? List.of() : List.of(name);
        }
        TreeSet<String> names = new TreeSet<>();
        for (String row : content) {
            int equals = row.indexOf('=');
            String candidate = equals < 0 ? row : row.substring(0, equals);
            int len = candidate.length();
            String name = (len > 0 && candidate.charAt(0) > ' ' && candidate.charAt(len - 1) > ' ')
                ? candidate : candidate.trim();
            if (!name.isEmpty()) {
                names.add(name);
            }
        }
        return List.copyOf(names);
    }

    /** The room one record is charged for: the fixed header, every content row, the two variable
     * fields and the field names the record declares. A record is charged for what it carries, so an
     * operation or an outcome of any length is paid for like a row is. */
    private static long chargedBytes(String operationKind, String outcome, List<String> content) {
        return chargeBase(operationKind, content) + outcomeCharge(outcome);
    }

    private static long chargedBytesAndDigest(String operationKind, String outcome,
                                              List<String> content, List<String> declared,
                                              long[] hashOut) {
        String kind = operationKind == null ? "" : operationKind;
        long bytes = HEADER_BYTES;
        long hash = OFFSET_BASIS;
        for (int r = 0; r < content.size(); r++) {
            String row = content.get(r);
            int length = row.length();
            boolean ascii = true;
            long rowHash = hash;
            for (int index = 0; index < length; index++) {
                char ch = row.charAt(index);
                if (ch >= 0x80) {
                    ascii = false;
                    break;
                }
                rowHash ^= (ch & 0xff);
                rowHash *= PRIME;
            }
            if (ascii) {
                hash = rowHash;
                bytes += length + ROW_BYTES;
            } else {
                byte[] encoded = row.getBytes(StandardCharsets.UTF_8);
                for (byte value : encoded) {
                    hash ^= (value & 0xff);
                    hash *= PRIME;
                }
                bytes += utf8(row) + ROW_BYTES;
            }
            hash ^= '\n';
            hash *= PRIME;
        }
        hashOut[0] = hash;
        bytes += utf8(kind) + FIELD_BYTES;
        for (int i = 0; i < declared.size(); i++) {
            bytes += utf8(declared.get(i)) + NAME_BYTES;
        }
        return bytes + outcomeCharge(outcome);
    }

    /** The charge of one record without its outcome column: every field of it is fixed by the
     * operation and the rows, so a caller that prices several outcomes of one variant pays for the
     * base once. */
    static long chargeBase(String operationKind, List<String> content) {
        String kind = operationKind == null ? "" : operationKind;
        long bytes = HEADER_BYTES;
        for (String row : content) {
            bytes += utf8(row) + ROW_BYTES;
        }
        bytes += utf8(kind) + FIELD_BYTES;
        for (String name : declaredOf(content)) {
            bytes += utf8(name) + NAME_BYTES;
        }
        return bytes;
    }

    /** The column one outcome adds to the base charge. */
    static long outcomeCharge(String outcome) {
        return utf8(outcome == null ? "" : outcome) + FIELD_BYTES;
    }

    /** The UTF-8 length of one text without encoding it. A surrogate pair is four bytes, an
     * unpaired surrogate is the one replacement byte the encoder writes, and every other character
     * pays its UTF-8 width. */
    static int utf8(String text) {
        int bytes = 0;
        for (int index = 0; index < text.length(); index++) {
            char value = text.charAt(index);
            if (value < 0x80) {
                bytes += 1;
            } else if (value < 0x800) {
                bytes += 2;
            } else if (Character.isHighSurrogate(value) && index + 1 < text.length()
                && Character.isLowSurrogate(text.charAt(index + 1))) {
                bytes += 4;
                index++;
            } else if (Character.isSurrogate(value)) {
                bytes += 1;
            } else {
                bytes += 3;
            }
        }
        return bytes;
    }

    /** Whether a charge fits the room that is left. The three numbers are compared step by step as
     * longs, so a charge larger than any capacity is answered "no room" instead of wrapping around
     * an int and looking small. */
    static boolean fitsBytes(long usedBytes, long reservedBytes, long charge, int capacityBytes) {
        if (usedBytes < 0L || reservedBytes < 0L || charge < 0L || usedBytes > capacityBytes) {
            return false;
        }
        long left = capacityBytes - usedBytes;
        return reservedBytes <= left && charge <= left - reservedBytes;
    }

    /** The same for the record bound: the records already stored and the reservations already handed
     * out are compared against the capacity without adding the three of them up first. */
    static boolean fitsRecords(long records, long reserved, int capacityRecords) {
        if (records < 0L || reserved < 0L || records > capacityRecords) {
            return false;
        }
        return reserved <= capacityRecords - records;
    }

    private static String digestOf(List<String> content) {
        long hash = OFFSET_BASIS;
        for (String row : content) {
            int length = row.length();
            boolean ascii = true;
            for (int index = 0; index < length; index++) {
                if (row.charAt(index) >= 0x80) {
                    ascii = false;
                    break;
                }
            }
            if (ascii) {
                for (int index = 0; index < length; index++) {
                    hash ^= (row.charAt(index) & 0xff);
                    hash *= PRIME;
                }
            } else {
                for (byte value : row.getBytes(StandardCharsets.UTF_8)) {
                    hash ^= (value & 0xff);
                    hash *= PRIME;
                }
            }
            hash ^= '\n';
            hash *= PRIME;
        }
        return Long.toHexString(hash);
    }

    public int capacityBytes() {
        return capacityBytes;
    }

    public int capacityRecords() {
        return capacityRecords;
    }

    public synchronized int records() {
        return records.size();
    }

    public synchronized int bytes() {
        return usedBytes;
    }

    public synchronized int reservedBytes() {
        return reservedBytes;
    }

    public synchronized int reservedRecords() {
        return slots.size();
    }

    public synchronized int pins() {
        return (int) pins.sumValues();
    }

    public synchronized long tickets() {
        return tickets;
    }

    public synchronized long stored() {
        return stored;
    }

    public synchronized long committed() {
        return committed;
    }

    public synchronized long refused() {
        return refused;
    }

    public synchronized long released() {
        return released;
    }

    public synchronized long consumedRecords() {
        return consumedRecords;
    }

    public synchronized long evicted() {
        return evicted;
    }

    public synchronized long missing() {
        return missing;
    }

    public synchronized long evictionRefusals() {
        return evictionRefusals;
    }

    /** The store's own identity. It is minted here and rides on every room-only handle. */
    public long storeId() {
        return storeId;
    }

    public synchronized int capacityReservedBytes() {
        return capacityReservedBytes;
    }

    public synchronized int capacityReservedRecords() {
        return capacityReservedRecords;
    }

    /** The room-only reservations handed out and neither filled nor given back. */
    public synchronized int capacitySlots() {
        return capacitySlots.size();
    }

    public synchronized long capacityReserved() {
        return capacityReserved;
    }

    public synchronized long capacityFinalized() {
        return capacityFinalized;
    }

    public synchronized long capacityReleased() {
        return capacityReleased;
    }

    /** Handles of another store, of an earlier lifecycle or of no reservation at all. */
    public synchronized long foreignHandles() {
        return foreignHandles;
    }

    public synchronized long integrityFaults() {
        return integrityFaults;
    }

    /** Whether a terminal record outgrew its promise: the store then hands out no more room. */
    public boolean halted() {
        return halted;
    }

    public synchronized String integrityReason() {
        return integrityReason;
    }

    /** The terminal items that are still waiting for room: bounded by the record capacity and
     * readable, so a fault leaves a trace instead of a lost audit. */
    public synchronized List<String> unresolvedTerminals() {
        List<String> pending = new ArrayList<>();
        for (CapacitySlot slot : capacitySlots.values()) {
            Grow grow = additionalCapacity.get(slot.ticket());
            int records = slot.maxRecords() + (grow == null ? 0 : grow.records());
            int bytes = slot.maxBytes() + (grow == null ? 0 : grow.bytes());
            pending.add(slot.effectRef() + "@" + records + "r/" + bytes + "b");
        }
        return pending;
    }

    public synchronized List<Long> references() {
        return records.keyList();
    }
}
