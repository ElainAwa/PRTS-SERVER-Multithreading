/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.interaction;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** One holder per point-of-interest record; claims of different records never share a barrier. */
public final class PoiClaimStore {

    /** What one claim or release did. */
    public record Claim(boolean granted, String recordKey, String holderSite) {

        public Claim {
            Objects.requireNonNull(recordKey, "recordKey");
        }
    }

    /** The cross-tick holder identity of one record: the stable holder id, its lifecycle
     * generation and the logical update that acquired it. */
    public record Holding(String holderId, long generation, long updateOrdinal, long stateRevision) {

        public Holding {
            Objects.requireNonNull(holderId, "holderId");
        }
    }

    private final ConcurrentHashMap<String, Holding> holders = new ConcurrentHashMap<>();
    private final AtomicLong claims = new AtomicLong();
    private final AtomicLong refusals = new AtomicLong();
    private final AtomicLong releases = new AtomicLong();

    /** Claims one record for one holding; the first holding wins and a different one is refused. */
    public Claim claim(String recordKey, Holding holding) {
        Objects.requireNonNull(recordKey, "recordKey");
        Objects.requireNonNull(holding, "holding");
        Holding installed = holders.putIfAbsent(recordKey, holding);
        if (installed == null) {
            claims.incrementAndGet();
            return new Claim(true, recordKey, holding.holderId());
        }
        if (installed.holderId().equals(holding.holderId())) {
            // The same holder asking twice is the same claim, not a competing one.
            return new Claim(true, recordKey, holding.holderId());
        }
        refusals.incrementAndGet();
        return new Claim(false, recordKey, installed.holderId());
    }

    /** Releases one record; only the same holding id and generation may release it. */
    public Claim release(String recordKey, Holding holding) {
        Objects.requireNonNull(recordKey, "recordKey");
        Objects.requireNonNull(holding, "holding");
        Holding current = holders.get(recordKey);
        if (current == null) {
            refusals.incrementAndGet();
            return new Claim(false, recordKey, null);
        }
        if (!current.holderId().equals(holding.holderId())
            || (holding.generation() > 0L && current.generation() != holding.generation())) {
            refusals.incrementAndGet();
            return new Claim(false, recordKey, current.holderId());
        }
        boolean removed = holders.remove(recordKey, current);
        if (removed) {
            releases.incrementAndGet();
            return new Claim(true, recordKey, holding.holderId());
        }
        refusals.incrementAndGet();
        return new Claim(false, recordKey, holderOf(recordKey));
    }

    /** Legacy string-keyed claim for the test-only admission and REST bridge; a duplicate take,
     * even by the same site, stays a separate refused input as the old contract expects. */
    public Claim claim(String recordKey, String holderSite) {
        Objects.requireNonNull(recordKey, "recordKey");
        Objects.requireNonNull(holderSite, "holderSite");
        Holding installed = holders.putIfAbsent(recordKey, new Holding(holderSite, 0L, 0L, 0L));
        if (installed == null) {
            claims.incrementAndGet();
            return new Claim(true, recordKey, holderSite);
        }
        refusals.incrementAndGet();
        return new Claim(false, recordKey, installed.holderId());
    }

    /** Legacy string-keyed release for the test-only admission and REST bridge. */
    public Claim release(String recordKey, String holderSite) {
        Objects.requireNonNull(recordKey, "recordKey");
        Objects.requireNonNull(holderSite, "holderSite");
        Holding current = holders.get(recordKey);
        if (current == null || !current.holderId().equals(holderSite)) {
            refusals.incrementAndGet();
            return new Claim(false, recordKey, current == null ? null : current.holderId());
        }
        boolean removed = holders.remove(recordKey, current);
        if (removed) {
            releases.incrementAndGet();
            return new Claim(true, recordKey, holderSite);
        }
        refusals.incrementAndGet();
        return new Claim(false, recordKey, holderOf(recordKey));
    }

    /** The current holder of one record, or null when nobody holds it. */
    public String holderOf(String recordKey) {
        Holding holding = holders.get(recordKey);
        return holding == null ? null : holding.holderId();
    }

    /** Whether one site holds the record. */
    public boolean heldBy(String recordKey, String holderSite) {
        return holderSite.equals(holderOf(recordKey));
    }

    public int heldRecords() {
        return holders.size();
    }

    public long claimedCount() {
        return claims.get();
    }

    public long refusedCount() {
        return refusals.get();
    }

    public long releasedCount() {
        return releases.get();
    }
}
