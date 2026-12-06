/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.auth;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** The registry is the only place a write right comes from. Its mutations are serialized so two
 * holders cannot both win the same parent or child level and a set of demands is installed
 * atomically; lookups stay inexpensive. A right is also bounded in time and in generation: a
 * released or reset generation leaves a tombstone behind, so the same value cannot be installed
 * again, and a token that covers a parent level of a domain cannot be installed for another holder
 * while a child level of the same domain is held. An isolated domain names one whose actual state
 * is unknown after a partial effect: its right is kept past expiry, release and reset leave it in
 * place, and reads and writes are refused until its holder resolves it. */
public final class OwnerRegistry {

    private static final WriteLevel[] WRITE_LEVELS = WriteLevel.values();

    private final Map<OwnershipDomain, OwnerToken> tokens = new ConcurrentHashMap<>();
    private final Map<OwnershipDomain, Set<ReadLease>> readers = new java.util.HashMap<>();
    private final Map<String, Integer> worldReaderCounts = new java.util.HashMap<>();
    private final Map<String, Long> readerEpochs = new java.util.HashMap<>();
    private volatile boolean readersPresent;

    /** A scoped shared read. A write-wave handoff removes only its declared write domains from
     * {@link #held}; the remaining read-only domains stay until a later close. */
    public final class ReadLease implements AutoCloseable {
        private final OwnerRegistry owner = OwnerRegistry.this;
        private final List<OwnershipDomain> domains;
        private final long worldEpoch;
        private final Set<OwnershipDomain> held;
        private boolean closed;

        private ReadLease(List<OwnershipDomain> domains, long worldEpoch) {
            this.domains = domains;
            this.worldEpoch = worldEpoch;
            this.held = new java.util.LinkedHashSet<>(domains);
        }

        OwnerRegistry owner() {
            return owner;
        }

        public List<OwnershipDomain> domains() {
            return domains;
        }

        public long worldEpoch() {
            return worldEpoch;
        }

        @Override
        public void close() {
            synchronized (OwnerRegistry.this) {
                if (closed) return;
                closed = true;
                for (OwnershipDomain domain : new java.util.ArrayList<>(held)) {
                    removeRead(this, domain);
                }
                held.clear();
            }
        }
    }

    private void removeRead(ReadLease lease, OwnershipDomain domain) {
        Set<ReadLease> held = readers.get(domain);
        if (held != null && held.remove(lease)) {
            int remaining = worldReaderCounts.getOrDefault(domain.worldId(), 0) - 1;
            if (remaining <= 0) {
                worldReaderCounts.remove(domain.worldId());
                readerEpochs.remove(domain.worldId());
            } else {
                worldReaderCounts.put(domain.worldId(), remaining);
            }
        }
        if (held != null && held.isEmpty()) readers.remove(domain);
        if (readers.isEmpty()) readersPresent = false;
    }

    /**
     * Atomically transfers the wave's read rights on the candidates' domains into one exclusive
     * write-wave retention, leaving every other read domain held. The candidates carry the real
     * expected version, authorization epoch/plan and world incarnation; they are installed as given,
     * never synthesized with an absent version. All or nothing: an external reader at any level, a
     * missing/foreign/closed lease, an inconsistent epoch, an isolated domain, a retired generation
     * or an existing token refuses and no lease entry moves. Read-only domains are never upgraded.
     */
    public synchronized WriteWaveRetention retainWriteWave(List<ReadLease> leases,
            List<OwnerToken> candidates) {
        if (leases == null || leases.isEmpty() || candidates == null || candidates.isEmpty()) {
            return null;
        }
        Map<OwnershipDomain, OwnerToken> byDomain = new java.util.LinkedHashMap<>();
        for (OwnerToken candidate : candidates) {
            if (candidate == null || candidate.holderKind() == null
                || candidate.holderKind() == HolderKind.UNREGISTERED
                || candidate.worldId() == null || candidate.domainId() == null
                || candidate.domainId().isBlank()
                || candidate.holderSiteId() == null || candidate.holderSiteId().isBlank()
                || candidate.expectedVersion() <= 0L || candidate.worldEpoch() <= 0L
                || candidate.epoch() <= 0L || candidate.planSequence() <= 0L
                || (candidate.expireTick() > 0L && candidate.expireTick() <= candidate.holdStartTick())
                || byDomain.putIfAbsent(candidate.domain(), candidate) != null) {
                return null;
            }
        }
        for (var entry : byDomain.entrySet()) {
            OwnershipDomain domain = entry.getKey();
            OwnerToken candidate = entry.getValue();
            boolean covered = false;
            for (WriteLevel level : WRITE_LEVELS) {
                Set<ReadLease> levelReaders = readers.get(
                    new OwnershipDomain(domain.worldId(), level, domain.domainId()));
                if (levelReaders == null || levelReaders.isEmpty()) {
                    continue;
                }
                if (level != domain.level()) {
                    return null;
                }
                long epoch = 0L;
                for (ReadLease lease : levelReaders) {
                    if (lease.owner() != this || lease.closed || !leases.contains(lease)
                        || !lease.held.contains(domain)) {
                        return null;
                    }
                    if (epoch != 0L && epoch != lease.worldEpoch) {
                        return null;
                    }
                    epoch = lease.worldEpoch;
                }
                if (epoch <= 0L || epoch != candidate.worldEpoch()) {
                    return null;
                }
                covered = true;
            }
            if (!covered) {
                return null;
            }
            long live = worldEpochOf(domain.worldId());
            if (live <= 0L || live != candidate.worldEpoch()) {
                return null;
            }
            Long retiredEpoch = retired.get(domain);
            if (retiredEpoch != null && candidate.epoch() <= retiredEpoch) {
                return null;
            }
            if (isIsolated(domain.worldId(), domain.domainId()) || tokens.containsKey(domain)) {
                return null;
            }
            for (WriteLevel level : WRITE_LEVELS) {
                if (level != domain.level() && tokens.containsKey(
                    new OwnershipDomain(domain.worldId(), level, domain.domainId()))) {
                    return null;
                }
            }
        }
        for (OwnershipDomain domain : byDomain.keySet()) {
            for (ReadLease lease : new java.util.ArrayList<>(readers.getOrDefault(domain, Set.of()))) {
                if (leases.contains(lease) && lease.held.remove(domain)) {
                    removeRead(lease, domain);
                }
            }
        }
        List<OwnerToken> installed = new java.util.ArrayList<>(byDomain.values());
        for (OwnerToken token : installed) {
            tokens.put(token.domain(), token);
            pinned.put(token.domain(), token.epoch());
            acquired.incrementAndGet();
        }
        return new WriteWaveRetention(this, installed);
    }

    /** The exclusive right over one wave's declared write domains, holding the real candidate
     * tokens. It is released on a clean finish or retained after a partial one; a released or
     * retained retention never reports a later clean success. */
    public static final class WriteWaveRetention {

        private enum State { ACTIVE, RELEASED, RETAINED, FAILED }

        private final OwnerRegistry registry;
        private final List<OwnerToken> tokens;
        private final Map<OwnershipDomain, OwnerToken> byDomain;
        private State state = State.ACTIVE;
        private boolean faultMarked;

        private WriteWaveRetention(OwnerRegistry registry, List<OwnerToken> tokens) {
            this.registry = registry;
            this.tokens = List.copyOf(tokens);
            this.byDomain = new java.util.LinkedHashMap<>();
            for (OwnerToken token : tokens) {
                byDomain.put(token.domain(), token);
            }
        }

        /** The exact candidate tokens this wave installed, in declaration order. */
        public List<OwnerToken> tokens() {
            return tokens;
        }

        /** The registry that holds this wave's tokens. */
        public OwnerRegistry registry() {
            return registry;
        }

        /** Marks a partial effect and immediately isolates every token of this one wave component,
         * so no later actor of the same wave can borrow or observe an unknown prefix. A refused
         * isolate leaves the wave in its failed state, which the finish then surfaces. */
        public synchronized void markFault() {
            faultMarked = true;
            if (state == State.ACTIVE) {
                for (OwnerToken token : tokens) {
                    if (!registry.isolate(token)) {
                        state = State.FAILED;
                    }
                }
            }
        }

        /** Whether a partial effect was observed for this wave component. */
        public synchronized boolean faultMarked() {
            return faultMarked;
        }

        /** Whether this wave may still lend the domain for a write; a faulted wave never does. */
        public synchronized boolean coversWrite(OwnershipDomain domain) {
            return state == State.ACTIVE && !faultMarked && byDomain.containsKey(domain);
        }

        /** The exact candidate token for one declared write domain, only while the wave is active,
         * unfaulted, and the token is still installed, pinned and not isolated. */
        public synchronized OwnerToken tokenFor(OwnershipDomain domain) {
            if (state != State.ACTIVE || faultMarked) {
                return null;
            }
            OwnerToken token = byDomain.get(domain);
            if (token == null || registry.isIsolated(domain.worldId(), domain.domainId())
                || !registry.isPinned(domain, token.epoch())) {
                return null;
            }
            return registry.lookup(domain.worldId(), domain.level(), domain.domainId())
                .filter(live -> live.equals(token)).orElse(null);
        }

        /** Clean finish: settles every token; a refused release is isolated and stays a failure. */
        public synchronized boolean release() {
            if (state == State.RELEASED) {
                return true;
            }
            if (state != State.ACTIVE) {
                return false;
            }
            boolean clean = true;
            for (OwnerToken token : tokens) {
                if (!registry.release(token)) {
                    registry.isolate(token);
                    clean = false;
                }
            }
            state = clean ? State.RELEASED : State.FAILED;
            return clean;
        }

        /** Partial finish: isolates every token so an unknown prefix keeps its right. */
        public synchronized boolean retain() {
            if (state == State.RETAINED) {
                return true;
            }
            if (state != State.ACTIVE) {
                return false;
            }
            boolean clean = true;
            for (OwnerToken token : tokens) {
                if (!registry.isolate(token)) {
                    clean = false;
                }
            }
            state = clean ? State.RETAINED : State.FAILED;
            return clean;
        }

        /** Settles the wave: retains on a fault (or a marked partial effect), otherwise releases.
         * A settlement that cannot complete its obligations surfaces the existing invariant error. */
        public synchronized void finish(boolean faulted) {
            boolean clean = faulted || faultMarked ? retain() : release();
            if (!clean) {
                throw new IllegalStateException(
                    "write-wave retention could not settle its declared write domains");
            }
        }

        /** Whether this retention already reached its terminal released or retained state. */
        public synchronized boolean finished() {
            return state != State.ACTIVE;
        }
    }

    /** Takes shared rights all or none. An existing writer or isolated resource refuses the read. */
    public synchronized ReadLease acquireRead(List<OwnershipDomain> domains, long worldEpoch) {
        List<OwnershipDomain> keys = List.copyOf(new java.util.LinkedHashSet<>(domains));
        for (OwnershipDomain domain : keys) {
            long live = worldEpochOf(domain.worldId());
            if ((live > 0L && live != worldEpoch) || isIsolated(domain.worldId(), domain.domainId())) {
                return null;
            }
            Long heldEpoch = readerEpochs.get(domain.worldId());
            if (heldEpoch != null && heldEpoch != worldEpoch) return null;
            for (WriteLevel level : WRITE_LEVELS) {
                if (tokens.containsKey(new OwnershipDomain(domain.worldId(), level, domain.domainId()))) {
                    return null;
                }
            }
        }
        ReadLease lease = new ReadLease(keys, worldEpoch);
        for (OwnershipDomain domain : keys) {
            readers.computeIfAbsent(domain, key -> new HashSet<>()).add(lease);
            worldReaderCounts.merge(domain.worldId(), 1, Integer::sum);
            readerEpochs.put(domain.worldId(), worldEpoch);
        }
        if (!readers.isEmpty()) {
            readersPresent = true;
        }
        return lease;
    }

    boolean hasReaders(OwnershipDomain domain) {
        if (!readersPresent) {
            return false;
        }
        synchronized (this) {
            for (WriteLevel level : WRITE_LEVELS) {
                if (readers.containsKey(new OwnershipDomain(domain.worldId(), level, domain.domainId()))) {
                    return true;
                }
            }
            return false;
        }
    }
    /** The newest retired generation of one domain: no token at or below it is installed again. */
    private final Map<OwnershipDomain, Long> retired = new ConcurrentHashMap<>();
    /** The generation of each domain whose actual state is unknown after a partial effect. The right
     * stays installed and readers are isolated; expiry, release and a lifecycle reset leave it alone
     * until the owning holder resolves it explicitly. */
    private final Map<OwnershipDomain, Long> isolated = new ConcurrentHashMap<>();
    /** The installed generation of each domain an in-flight or publishing body still owns. Set in
     * the acquisition's critical section; expiry, reset and world change do not retire it, and only
     * the release of that generation clears it. A pin names one generation. */
    private final Map<OwnershipDomain, Long> pinned = new ConcurrentHashMap<>();
    /** The world incarnation the registry was last told about, one value per world. */
    private final Map<String, Long> worldEpochs = new ConcurrentHashMap<>();
    private final AtomicLong lifecycleGeneration = new AtomicLong(1L);
    private final AtomicLong nextEpoch = new AtomicLong(1L);
    private final AtomicLong acquired = new AtomicLong();
    private final AtomicLong reacquired = new AtomicLong();
    private final AtomicLong acquireCalls = new AtomicLong();
    private final AtomicLong released = new AtomicLong();
    private final AtomicLong releaseRefused = new AtomicLong();
    private final AtomicLong releaseCalls = new AtomicLong();
    private final AtomicLong expiredReclaimed = new AtomicLong();
    private final AtomicLong reclaimPasses = new AtomicLong();
    private final AtomicLong doubleHolder = new AtomicLong();
    private final AtomicLong staleAcquisitions = new AtomicLong();
    private final AtomicLong overlapRefusals = new AtomicLong();
    private final AtomicLong lifecycleRetired = new AtomicLong();

    /** Acquires a domain for a holder. A retirement or an overlap with another holder's level of the
     * same domain refuses the acquisition; renewing the installed token of the same holder keeps its
     * generation and only rebinds the plan, the world incarnation and the hold window. */
    public synchronized boolean acquire(OwnerToken token) {
        return acquire(token, false);
    }

    /** Acquires a domain for a holder and pins the installed generation in the same critical section,
     * so an expiry sweep, a lifecycle reset or a world incarnation change cannot retire the right
     * before its holder releases it. The pin covers a body that may still publish; it is not a
     * relaxation of the hold window, only a publication obligation on top of it. */
    public synchronized boolean acquirePinned(OwnerToken token) {
        return acquire(token, true);
    }

    private boolean acquire(OwnerToken token, boolean pin) {
        acquireCalls.incrementAndGet();
        if (token == null) {
            doubleHolder.incrementAndGet();
            return false;
        }
        if (hasReaders(token.domain())) {
            overlapRefusals.incrementAndGet();
            return false;
        }
        OwnerToken installed = tokens.get(token.domain());
        boolean ok;
        if (installed != null) {
            ok = renew(installed, token);
        } else {
            Long retiredEpoch = retired.get(token.domain());
            if (retiredEpoch != null && token.epoch() <= retiredEpoch) {
                staleAcquisitions.incrementAndGet();
                return false;
            }
            if (overlapsAnotherLevel(token)) {
                overlapRefusals.incrementAndGet();
                return false;
            }
            installed = tokens.putIfAbsent(token.domain(), token);
            if (installed == null) {
                acquired.incrementAndGet();
                ok = true;
            } else {
                ok = renew(installed, token);
            }
        }
        if (ok && pin) {
            pinned.put(token.domain(), token.epoch());
        }
        return ok;
    }

    private boolean canRenew(OwnerToken installed, OwnerToken candidate) {
        return sameHolder(installed, candidate)
            && (!isolationHolds(installed.domain(), installed)
                || (installed.worldEpoch() == candidate.worldEpoch()
                    && installed.planSequence() == candidate.planSequence()
                    && installed.expectedVersion() == candidate.expectedVersion()));
    }

    private boolean renew(OwnerToken installed, OwnerToken token) {
        if (!canRenew(installed, token)) {
            doubleHolder.incrementAndGet();
            return false;
        }
        reacquired.incrementAndGet();
        if (installed.planSequence() != token.planSequence()
            || installed.worldEpoch() != token.worldEpoch()
            || installed.expectedVersion() != token.expectedVersion()
            || installed.expireTick() != token.expireTick()) {
            // The generation stays; the binding it names moves with the plan that renewed it.
            tokens.replace(token.domain(), installed, token);
        }
        return true;
    }


    /** Acquires a set of demands all or none. Every candidate is checked against the installed
     * rights and the other candidates before any of them is installed, so a reader either sees the
     * whole set or none of it. */
    public synchronized boolean acquireAll(List<OwnerToken> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return true;
        }
        acquireCalls.addAndGet(candidates.size());
        Set<OwnershipDomain> seen = new HashSet<>();
        for (OwnerToken candidate : candidates) {
            if (candidate == null) {
                doubleHolder.addAndGet(candidates.size());
                return false;
            }
            if (!seen.add(candidate.domain()) || hasReaders(candidate.domain())) {
                overlapRefusals.addAndGet(candidates.size());
                return false;
            }
            OwnerToken installed = tokens.get(candidate.domain());
            if (installed != null) {
                if (isolationHolds(candidate.domain(), installed) || !canRenew(installed, candidate)) {
                    doubleHolder.addAndGet(candidates.size());
                    return false;
                }
                continue;
            }
            Long retiredEpoch = retired.get(candidate.domain());
            if (retiredEpoch != null && candidate.epoch() <= retiredEpoch) {
                staleAcquisitions.addAndGet(candidates.size());
                return false;
            }
            if (overlapsAnotherLevel(candidate) || overlapsCandidate(candidate, candidates)) {
                overlapRefusals.addAndGet(candidates.size());
                return false;
            }
        }
        for (OwnerToken candidate : candidates) {
            OwnerToken installed = tokens.get(candidate.domain());
            if (installed != null) {
                renew(installed, candidate);
            } else {
                tokens.put(candidate.domain(), candidate);
                acquired.incrementAndGet();
            }
        }
        return true;
    }

    private boolean overlapsCandidate(OwnerToken candidate, List<OwnerToken> candidates) {
        for (OwnerToken other : candidates) {
            if (other == null || other == candidate
                || !other.worldId().equals(candidate.worldId())
                || !other.domainId().equals(candidate.domainId())
                || other.level() == candidate.level()
                || sameHolderSite(other, candidate)) {
                continue;
            }
            return true;
        }
        return false;
    }

    /** Releases the exact installed credential; a stale lease cannot release its replacement. A
     * successful release clears the publication pin of that exact generation. */
    public synchronized boolean release(OwnerToken expected) {
        if (expected == null) {
            releaseCalls.incrementAndGet();
            releaseRefused.incrementAndGet();
            return false;
        }
        if (!expected.equals(tokens.get(expected.domain()))) {
            // The named binding is gone or was replaced: its pin names a dead generation and must
            // not linger. An installed token at another generation never inherits it.
            releaseCalls.incrementAndGet();
            releaseRefused.incrementAndGet();
            clearPin(expected.domain(), expected.epoch());
            return false;
        }
        return release(expected.domain(), expected.holderSiteId());
    }

    /** Releases a domain, but only for the holder that owns it. An isolated right is kept: its
     * effect is unknown, so the holder cannot hand it back until the isolation is resolved. */
    public synchronized boolean release(OwnershipDomain domain, String siteId) {
        releaseCalls.incrementAndGet();
        OwnerToken current = tokens.get(domain);
        if (current == null || !current.holderSiteId().equals(siteId)) {
            releaseRefused.incrementAndGet();
            return false;
        }
        if (isolationHolds(domain, current)) {
            releaseRefused.incrementAndGet();
            return false;
        }
        if (tokens.remove(domain, current)) {
            isolated.remove(domain);
            clearPin(domain, current.epoch());
            retire(domain, current.epoch());
            released.incrementAndGet();
            return true;
        }
        releaseRefused.incrementAndGet();
        return false;
    }

    /** Looks up the token of a domain. */
    public synchronized Optional<OwnerToken> lookup(String worldId, WriteLevel level, String domainId) {
        return Optional.ofNullable(tokens.get(new OwnershipDomain(worldId, level, domainId)));
    }

    /** Reclaims every token whose expiry tick has passed, except the isolated and pinned ones: an
     * unknown effect and an in-flight publication both keep their right across the end of the hold
     * window. The hold window itself is unchanged; only the explicit obligation keeps it. */
    public synchronized int reclaimExpired(long tickIndex) {
        reclaimPasses.incrementAndGet();
        int reclaimed = 0;
        for (Map.Entry<OwnershipDomain, OwnerToken> entry : tokens.entrySet()) {
            if (isolationHolds(entry.getKey(), entry.getValue())
                || pinHolds(entry.getKey(), entry.getValue())
                || !entry.getValue().expiredAt(tickIndex)) {
                continue;
            }
            if (tokens.remove(entry.getKey(), entry.getValue())) {
                isolated.remove(entry.getKey());
                retire(entry.getKey(), entry.getValue().epoch());
                reclaimed++;
            }
        }
        if (reclaimed > 0) {
            expiredReclaimed.addAndGet(reclaimed);
        }
        return reclaimed;
    }

    /** Records the incarnation of one world. A change of incarnation retires every right of that
     * world before the new one is served, so a token of the world that was replaced cannot grant. */
    public synchronized void noteWorldEpoch(String worldId, long epoch) {
        if (worldId == null || epoch <= 0L) {
            return;
        }
        Long installedEpoch = worldEpochs.get(worldId);
        if ((installedEpoch == null || installedEpoch != epoch)
            && worldReaderCounts.containsKey(worldId)) {
            throw new IllegalStateException("world readers must leave before incarnation changes");
        }
        Long previous = worldEpochs.put(worldId, epoch);
        if (previous != null && previous != epoch) {
            retireWorld(worldId);
        }
    }

    /** The incarnation of one world the registry was last told about, or zero while untracked. */
    public long worldEpochOf(String worldId) {
        Long epoch = worldId == null ? null : worldEpochs.get(worldId);
        return epoch == null ? 0L : epoch;
    }

    /** Ends one registry lifecycle: every installed right is retired, the world incarnations are
     * forgotten and the generation advances, so no value from before the reset can be installed or
     * matched afterwards. An isolated right survives the reset with its world incarnation: its
     * effect is still unknown, so a reset cannot clear it. A pinned right also survives while its
     * holder still owes a publication; dropping it would let a later body run against a state the
     * in-flight publication has not closed yet. */
    public synchronized void resetLifecycle() {
        if (!readers.isEmpty()) {
            throw new IllegalStateException("active resource readers prevent a lifecycle reset");
        }
        int removed = 0;
        Set<String> retainedWorlds = new HashSet<>();
        for (Map.Entry<OwnershipDomain, OwnerToken> entry : tokens.entrySet()) {
            if (isolationHolds(entry.getKey(), entry.getValue())
                || pinHolds(entry.getKey(), entry.getValue())) {
                retainedWorlds.add(entry.getKey().worldId());
                continue;
            }
            if (tokens.remove(entry.getKey(), entry.getValue())) {
                isolated.remove(entry.getKey());
                retire(entry.getKey(), entry.getValue().epoch());
                removed++;
            }
        }
        worldEpochs.keySet().retainAll(retainedWorlds);
        lifecycleGeneration.incrementAndGet();
        if (removed > 0) {
            lifecycleRetired.addAndGet(removed);
        }
    }

    public synchronized int activeTokens() {
        return tokens.size();
    }

    /** Records that the actual state of a domain is unknown after a partial effect. The right stays
     * installed and no sweep, release or reset can clear it. Only the holder that owns the domain
     * may raise the isolation, and the generation it names is the one installed at that moment. */
    public synchronized boolean isolate(OwnerToken expected) {
        if (expected == null || !expected.equals(tokens.get(expected.domain()))) {
            return false;
        }
        isolated.put(expected.domain(), expected.epoch());
        return true;
    }

    synchronized boolean isolate(OwnershipDomain domain, String holderSiteId) {
        OwnerToken current = tokens.get(domain);
        if (current == null || holderSiteId == null
            || !current.holderSiteId().equals(holderSiteId)) {
            return false;
        }
        isolated.put(domain, current.epoch());
        return true;
    }

    /** Clears an isolation only for the owning holder and only for the generation it was raised
     * for, so a renewed, replaced or reincarnated right never inherits an old fault. */
    synchronized boolean resolveIsolation(OwnershipDomain domain, String holderSiteId) {
        OwnerToken current = tokens.get(domain);
        Long generation = isolated.get(domain);
        if (current == null || generation == null || holderSiteId == null
            || !current.holderSiteId().equals(holderSiteId)
            || generation.longValue() != current.epoch()) {
            return false;
        }
        isolated.remove(domain, generation);
        return true;
    }

    /** Whether any domain in this registry currently carries an isolation marker. */
    public boolean hasAnyIsolated() {
        return !isolated.isEmpty();
    }

    /** Whether the state of a domain is unknown because of a partial effect. Another level of the
     * same world and identity is the same affected resource, so it is isolated as well. */
    public boolean isIsolated(String worldId, String domainId) {
        if (isolated.isEmpty()) {
            return false;
        }
        synchronized (this) {
            for (WriteLevel level : WRITE_LEVELS) {
                OwnershipDomain key = new OwnershipDomain(worldId, level, domainId);
                Long epoch = isolated.get(key);
                OwnerToken live = tokens.get(key);
                if (epoch != null && live != null && epoch.longValue() == live.epoch()) {
                    return true;
                }
            }
            return false;
        }
    }

    private boolean isolationHolds(OwnershipDomain domain, OwnerToken live) {
        Long generation = isolated.get(domain);
        return generation != null && live != null && generation.longValue() == live.epoch();
    }

    private boolean pinHolds(OwnershipDomain domain, OwnerToken live) {
        Long generation = pinned.get(domain);
        return generation != null && live != null && generation.longValue() == live.epoch();
    }

    private void clearPin(OwnershipDomain domain, long epoch) {
        Long generation = pinned.get(domain);
        if (generation != null && generation.longValue() == epoch) {
            pinned.remove(domain, generation);
        }
    }

    /** Whether the exact generation of a domain still carries an in-flight publication pin. */
    public synchronized boolean isPinned(OwnershipDomain domain, long epoch) {
        Long generation = pinned.get(domain);
        return generation != null && generation.longValue() == epoch;
    }

    /** Ends a registry lifecycle only while no right is active; a busy registry keeps every token
     * and generation, so a reset cannot retire a right a writer is still holding. */
    public synchronized boolean resetLifecycleIfIdle() {
        if (!tokens.isEmpty() || !readers.isEmpty()) {
            return false;
        }
        resetLifecycle();
        return true;
    }

    public long lifecycleGeneration() {
        return lifecycleGeneration.get();
    }

    /** Mints one authorization generation. Every issuer draws from this one counter, so two issuers
     * cannot hand out the same value. */
    public long mintEpoch() {
        return nextEpoch.getAndIncrement();
    }

    public synchronized Map<OwnershipDomain, OwnerToken> snapshot() {
        return Map.copyOf(tokens);
    }

    /** How often a domain was asked for; every acquisition leaves by one of the countable cells. */
    public long acquireCalls() {
        return acquireCalls.get();
    }

    public long releaseCalls() {
        return releaseCalls.get();
    }

    public long acquiredCount() {
        return acquired.get();
    }

    public long releasedCount() {
        return released.get();
    }

    public long expiredReclaimedCount() {
        return expiredReclaimed.get();
    }

    /** Returns how often the expiry sweep ran. Reclaiming belongs to the write-right lifecycle and
     * not to the observation of it, so this count keeps moving while the metering switches are
     * off; a readout that shows it standing still is showing that the kernel is not being driven
     * at all. */
    public long reclaimPasses() {
        return reclaimPasses.get();
    }

    public long doubleHolderCount() {
        return doubleHolder.get();
    }

    /** How often a retired generation was asked for again. */
    public long staleAcquisitionCount() {
        return staleAcquisitions.get();
    }

    /** How often a parent and a child level of one domain were asked for by two holders. */
    public long overlapRefusalCount() {
        return overlapRefusals.get();
    }

    /** How many rights ended with a lifecycle reset rather than a release or an expiry. */
    public long lifecycleRetiredCount() {
        return lifecycleRetired.get();
    }

    /** How often a holder that already owned the domain asked for it again. */
    public long reacquiredCount() {
        return reacquired.get();
    }

    /** How often a release did not name the holder the domain is registered to. */
    public long releaseRefusedCount() {
        return releaseRefused.get();
    }

    /** The write right balance: every acquisition leaves by exactly one of the countable cells, every
     * release by one of the two, and a token is active exactly while it was acquired and neither
     * released, reclaimed nor retired by a lifecycle reset. A reading of the comparisons says
     * whether the registry closed. */
    public boolean conservationHolds() {
        return acquireCalls.get() == acquired.get() + reacquired.get() + doubleHolder.get()
            + staleAcquisitions.get() + overlapRefusals.get()
            && releaseCalls.get() == released.get() + releaseRefused.get()
            && activeTokens() == acquired.get() - released.get() - expiredReclaimed.get()
                - lifecycleRetired.get();
    }

    private boolean overlapsAnotherLevel(OwnerToken candidate) {
        for (WriteLevel level : WRITE_LEVELS) {
            if (level == candidate.level()) {
                continue;
            }
            OwnerToken installed = tokens.get(
                new OwnershipDomain(candidate.worldId(), level, candidate.domainId()));
            if (installed != null && !sameHolderSite(installed, candidate)) {
                return true;
            }
        }
        return false;
    }

    private void retireWorld(String worldId) {
        int removed = 0;
        for (Map.Entry<OwnershipDomain, OwnerToken> entry : tokens.entrySet()) {
            if (!entry.getKey().worldId().equals(worldId)) {
                continue;
            }
            // An in-flight body/right still owes its publication even when its world was replaced;
            // dropping it here would let a later body take the domain while that publication is
            // unresolved. The pin is cleared only by the holder's release.
            if (pinHolds(entry.getKey(), entry.getValue())) {
                continue;
            }
            // A reincarnated world has no state left to isolate: the old incarnation's right is
            // dead there, so a new incarnation starts without inheriting its fault.
            if (tokens.remove(entry.getKey(), entry.getValue())) {
                isolated.remove(entry.getKey());
                retire(entry.getKey(), entry.getValue().epoch());
                removed++;
            }
        }
        if (removed > 0) {
            lifecycleRetired.addAndGet(removed);
        }
    }

    private void retire(OwnershipDomain domain, long epoch) {
        retired.merge(domain, epoch, Math::max);
    }

    private static boolean sameHolder(OwnerToken installed, OwnerToken candidate) {
        return sameHolderSite(installed, candidate) && installed.epoch() == candidate.epoch();
    }

    private static boolean sameHolderSite(OwnerToken installed, OwnerToken candidate) {
        return installed.holderKind() == candidate.holderKind()
            && installed.holderSiteId().equals(candidate.holderSiteId());
    }

    /** The key of one write right domain. A right is always held for one world and one level of that
     * world, so the pair plus the identity inside the level is the key the owner registry stores a
     * token under. */
    public record OwnershipDomain(String worldId, WriteLevel level, String domainId) {
    }
}
