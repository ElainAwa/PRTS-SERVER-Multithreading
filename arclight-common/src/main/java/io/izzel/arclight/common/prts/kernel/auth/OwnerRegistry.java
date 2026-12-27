/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.auth;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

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

    private static final Logger LOGGER = LogManager.getLogger("PRTS-OwnerRegistry");
    private static final long ISOLATION_LOG_WINDOW_NANOS = 10_000_000_000L;
    private static final long ISOLATION_INITIAL_BURST = 16L;
    private static final String BLOCK_SECTION_PREFIX = "block-section:";
    private static final String POI_OCCUPANCY_PREFIX = "poi-occupancy:";
    private static final String ENTITY_STATE_PREFIX = "entity-state:";

    private static final WriteLevel[] WRITE_LEVELS = WriteLevel.values();

    private final Map<OwnershipDomain, OwnerToken> tokens = new ConcurrentHashMap<>(64);
    private final Map<OwnershipDomain, Object> readers = new java.util.HashMap<>(64);
    private ReadLease activeSingleReadLease;
    private final Map<String, Integer> worldReaderCounts = new java.util.HashMap<>();
    private final Map<String, Long> readerEpochs = new java.util.HashMap<>();
    private int nonObjectReaderCount;
    private volatile boolean readersPresent;

    /** A scoped shared read. A write-wave handoff removes only its declared write domains from
     * {@link #held}; the remaining read-only domains stay until a later close. */
    public final class ReadLease implements AutoCloseable {
        private final OwnerRegistry owner = OwnerRegistry.this;
        private final List<OwnershipDomain> domains;
        private final OwnershipDomain[] sortedDomains;
        private final long worldEpoch;
        private Set<OwnershipDomain> held;
        private int heldCount;
        private boolean heldCleared;
        private boolean closed;

        private ReadLease(List<OwnershipDomain> domains, Set<OwnershipDomain> held, long worldEpoch) {
            this.domains = domains;
            this.sortedDomains = null;
            this.worldEpoch = worldEpoch;
            this.held = held;
            this.heldCount = held.size();
        }

        private ReadLease(List<OwnershipDomain> domains, OwnershipDomain[] sortedDomains,
                          long worldEpoch) {
            this.domains = domains;
            this.sortedDomains = sortedDomains;
            this.worldEpoch = worldEpoch;
            this.held = null;
            this.heldCount = domains.size();
        }

        private Set<OwnershipDomain> heldSet() {
            Set<OwnershipDomain> set = this.held;
            if (set == null) {
                if (heldCleared || domains.isEmpty()) {
                    set = new java.util.HashSet<>(4);
                } else {
                    var fast = new it.unimi.dsi.fastutil.objects.ObjectOpenHashSet<OwnershipDomain>(
                        Math.max(16, domains.size()), 0.5f);
                    fast.addAll(domains);
                    set = fast;
                }
                this.held = set;
            }
            return set;
        }

        private int heldSize() {
            return held != null ? held.size() : (heldCleared ? 0 : heldCount);
        }

        private boolean heldContains(OwnershipDomain domain) {
            if (held != null) {
                return held.contains(domain);
            }
            if (heldCleared || heldCount == 0) {
                return false;
            }
            if (sortedDomains != null) {
                return binarySearchDomain(sortedDomains, domain) >= 0;
            }
            return heldSet().contains(domain);
        }

        private void clearHeld() {
            if (held != null) {
                held.clear();
            }
            heldCount = 0;
            heldCleared = true;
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
                if (activeSingleReadLease == this) {
                    activeSingleReadLease = null;
                    clearHeld();
                    worldReaderCounts.clear();
                    readerEpochs.clear();
                    nonObjectReaderCount = 0;
                    readersPresent = !readers.isEmpty();
                    return;
                }
                if (activeSingleReadLease != null) {
                    materializeSingleReadLease();
                }
                if (heldSize() > 0) {
                    Iterable<OwnershipDomain> toRemove = held != null
                        ? new java.util.ArrayList<>(held) : domains;
                    for (OwnershipDomain domain : toRemove) {
                        removeRead(this, domain);
                    }
                    clearHeld();
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void materializeSingleReadLease() {
        ReadLease lease = activeSingleReadLease;
        if (lease == null) {
            return;
        }
        activeSingleReadLease = null;
        Iterable<OwnershipDomain> active = lease.held != null
            ? lease.held : (lease.heldCleared ? List.of() : lease.domains);
        for (OwnershipDomain domain : active) {
            Object existing = readers.get(domain);
            if (existing == null) {
                readers.put(domain, lease);
            } else if (existing instanceof ReadLease prior) {
                Set<ReadLease> set = new HashSet<>(4);
                set.add(prior);
                set.add(lease);
                readers.put(domain, set);
            } else {
                ((Set<ReadLease>) existing).add(lease);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void removeRead(ReadLease lease, OwnershipDomain domain) {
        Object held = readers.get(domain);
        boolean removed = false;
        if (held == lease) {
            readers.remove(domain);
            removed = true;
        } else if (held instanceof Set<?> set) {
            if (((Set<ReadLease>) set).remove(lease)) {
                removed = true;
                if (set.isEmpty()) {
                    readers.remove(domain);
                }
            }
        }
        if (removed) {
            if (domain.level() != WriteLevel.OBJECT && nonObjectReaderCount > 0) {
                nonObjectReaderCount--;
            }
            int remaining = worldReaderCounts.getOrDefault(domain.worldId(), 0) - 1;
            if (remaining <= 0) {
                worldReaderCounts.remove(domain.worldId());
                readerEpochs.remove(domain.worldId());
            } else {
                worldReaderCounts.put(domain.worldId(), remaining);
            }
        }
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
        ReadLease singleLease = leases.size() == 1 ? leases.get(0) : null;
        Set<ReadLease> leaseSet = singleLease == null ? new HashSet<>(leases) : null;
        int cLen = candidates.size();
        OwnershipDomain[] leaseArr = singleLease != null
            && singleLease.sortedDomains != null && singleLease.sortedDomains.length == cLen
            ? singleLease.sortedDomains : null;
        List<OwnershipDomain> leaseDomains = leaseArr == null && singleLease != null
            && singleLease.domains.size() == cLen ? singleLease.domains : null;
        boolean fastSingleRead = singleLease != null && activeSingleReadLease == singleLease
            && readers.isEmpty() && !singleLease.closed && singleLease.owner() == this
            && nonObjectReaderCount == 0 && (leaseArr != null || leaseDomains != null)
            && singleLease.heldSize() == cLen && singleLease.worldEpoch > 0L;
        OwnershipDomain[] domainOrder = null;
        OwnerToken[] tokenOrder = new OwnerToken[cLen];
        boolean exactLeaseOrder = leaseArr != null;
        boolean sortedUnique = true;
        boolean singleWorldOrder = true;
        String firstWorld = null;
        WriteLevel firstLevel = null;
        OwnershipDomain prevKey = null;
        String lastGoodSite = null;
        for (int ci = 0; ci < cLen; ci++) {
            OwnerToken candidate = candidates.get(ci);
            if (candidate == null || candidate.holderKind() == null
                || candidate.holderKind() == HolderKind.UNREGISTERED
                || candidate.worldId() == null || isBlankFast(candidate.domainId())
                || candidate.expectedVersion() <= 0L || candidate.worldEpoch() <= 0L
                || candidate.epoch() <= 0L || candidate.planSequence() <= 0L
                || (candidate.expireTick() > 0L && candidate.expireTick() <= candidate.holdStartTick())) {
                return null;
            }
            String siteId = candidate.holderSiteId();
            if (siteId != lastGoodSite) {
                if (isBlankFast(siteId)) {
                    return null;
                }
                lastGoodSite = siteId;
            }
            OwnershipDomain cachedDomain = null;
            if (leaseArr != null) {
                OwnershipDomain probe = leaseArr[ci];
                if (probe.level() == candidate.level()
                    && (probe.domainId() == candidate.domainId()
                        || probe.domainId().equals(candidate.domainId()))
                    && (probe.worldId() == candidate.worldId()
                        || probe.worldId().equals(candidate.worldId()))) {
                    cachedDomain = probe;
                }
            } else if (leaseDomains != null) {
                OwnershipDomain probe = leaseDomains.get(ci);
                if (probe.level() == candidate.level()
                    && (probe.domainId() == candidate.domainId()
                        || probe.domainId().equals(candidate.domainId()))
                    && (probe.worldId() == candidate.worldId()
                        || probe.worldId().equals(candidate.worldId()))) {
                    cachedDomain = probe;
                }
            }
            if (fastSingleRead && (cachedDomain == null || cachedDomain.level() != WriteLevel.OBJECT
                || singleLease.worldEpoch != candidate.worldEpoch())) {
                fastSingleRead = false;
            }
            OwnershipDomain key = cachedDomain != null ? cachedDomain : candidate.domain();
            if (exactLeaseOrder) {
                if (cachedDomain != leaseArr[ci]) {
                    exactLeaseOrder = false;
                    domainOrder = new OwnershipDomain[cLen];
                    System.arraycopy(leaseArr, 0, domainOrder, 0, ci);
                    domainOrder[ci] = key;
                    if (ci > 0) {
                        prevKey = leaseArr[ci - 1];
                        if (singleWorldOrder) {
                            if (key.level() == firstLevel
                                && (key.worldId() == firstWorld || firstWorld.equals(key.worldId()))) {
                                if (prevKey.domainId().compareTo(key.domainId()) >= 0) {
                                    sortedUnique = false;
                                }
                            } else {
                                singleWorldOrder = false;
                                if (compareDomains(prevKey, key) >= 0) {
                                    sortedUnique = false;
                                }
                            }
                        } else if (compareDomains(prevKey, key) >= 0) {
                            sortedUnique = false;
                        }
                    } else {
                        firstWorld = key.worldId();
                        firstLevel = key.level();
                    }
                    prevKey = key;
                } else if (ci == 0) {
                    firstWorld = key.worldId();
                    firstLevel = key.level();
                } else if (singleWorldOrder
                    && (key.level() != firstLevel
                        || (key.worldId() != firstWorld && !firstWorld.equals(key.worldId())))) {
                    singleWorldOrder = false;
                }
            } else {
                if (domainOrder == null) {
                    domainOrder = new OwnershipDomain[cLen];
                }
                if (sortedUnique) {
                    if (ci == 0) {
                        firstWorld = key.worldId();
                        firstLevel = key.level();
                    } else {
                        if (singleWorldOrder) {
                            if (key.level() == firstLevel
                                && (key.worldId() == firstWorld || firstWorld.equals(key.worldId()))) {
                                if (prevKey.domainId().compareTo(key.domainId()) >= 0) {
                                    sortedUnique = false;
                                }
                            } else {
                                singleWorldOrder = false;
                                if (compareDomains(prevKey, key) >= 0) {
                                    sortedUnique = false;
                                }
                            }
                        } else if (compareDomains(prevKey, key) >= 0) {
                            sortedUnique = false;
                        }
                    }
                    prevKey = key;
                }
                domainOrder[ci] = key;
            }
            tokenOrder[ci] = candidate;
        }
        if (exactLeaseOrder) {
            domainOrder = leaseArr;
        }
        Map<OwnershipDomain, OwnerToken> immutableByDomain;
        if (sortedUnique) {
            immutableByDomain = new SortedWaveMap(singleWorldOrder ? firstWorld : null,
                singleWorldOrder ? firstLevel : null, domainOrder, tokenOrder);
        } else {
            it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap<OwnershipDomain, OwnerToken> byDomain =
                new it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap<>(Math.max(16, cLen), 0.5f);
            for (int ci = 0; ci < cLen; ci++) {
                if (byDomain.putIfAbsent(domainOrder[ci], tokenOrder[ci]) != null) {
                    return null;
                }
            }
            immutableByDomain = java.util.Collections.unmodifiableMap(byDomain);
        }
        if (activeWaveTokens != null) {
            materializeWaveTokens();
        }
        if (!fastSingleRead && activeSingleReadLease != null) {
            materializeSingleReadLease();
        }
        boolean tokensEmpty = tokens.isEmpty();
        boolean isolatedEmpty = !isolatedPresent;
        boolean objectOnlyReaders = nonObjectReaderCount == 0;
        String cachedWorld = null;
        long cachedLiveEpoch = 0L;
        for (int ci = 0; ci < cLen; ci++) {
            OwnershipDomain domain = domainOrder[ci];
            OwnerToken candidate = tokenOrder[ci];
            if (!fastSingleRead) {
                boolean covered = false;
                if (objectOnlyReaders && domain.level() == WriteLevel.OBJECT) {
                    Object levelReaders = readers.get(domain);
                    if (levelReaders instanceof ReadLease lease) {
                        boolean inLeases = singleLease != null
                            ? lease == singleLease : leaseSet.contains(lease);
                        if (lease.owner() != this || lease.closed || !inLeases
                            || !lease.heldContains(domain)
                            || lease.worldEpoch <= 0L || lease.worldEpoch != candidate.worldEpoch()) {
                            return null;
                        }
                        covered = true;
                    } else if (levelReaders instanceof Set<?> set && !set.isEmpty()) {
                        long epoch = 0L;
                        for (Object item : set) {
                            ReadLease lease = (ReadLease) item;
                            boolean inLeases = singleLease != null
                                ? lease == singleLease : leaseSet.contains(lease);
                            if (lease.owner() != this || lease.closed || !inLeases
                                || !lease.heldContains(domain)) {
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
                } else {
                    for (WriteLevel level : WRITE_LEVELS) {
                        OwnershipDomain probe = level == domain.level()
                            ? domain : new OwnershipDomain(domain.worldId(), level, domain.domainId());
                        Object levelReaders = readers.get(probe);
                        if (levelReaders == null
                            || (levelReaders instanceof Set<?> s && s.isEmpty())) {
                            continue;
                        }
                        if (level != domain.level()) {
                            return null;
                        }
                        if (levelReaders instanceof ReadLease lease) {
                            boolean inLeases = singleLease != null
                                ? lease == singleLease : leaseSet.contains(lease);
                            if (lease.owner() != this || lease.closed || !inLeases
                                || !lease.heldContains(domain)
                                || lease.worldEpoch <= 0L || lease.worldEpoch != candidate.worldEpoch()) {
                                return null;
                            }
                            covered = true;
                        } else if (levelReaders instanceof Set<?> set) {
                            long epoch = 0L;
                            for (Object item : set) {
                                ReadLease lease = (ReadLease) item;
                                boolean inLeases = singleLease != null
                                    ? lease == singleLease : leaseSet.contains(lease);
                                if (lease.owner() != this || lease.closed || !inLeases
                                    || !lease.heldContains(domain)) {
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
                    }
                }
                if (!covered) {
                    return null;
                }
            }
            long live;
            if (domain.worldId() == cachedWorld || domain.worldId().equals(cachedWorld)) {
                live = cachedLiveEpoch;
            } else {
                cachedWorld = domain.worldId();
                live = worldEpochOf(cachedWorld);
                cachedLiveEpoch = live;
            }
            if (live <= 0L || live != candidate.worldEpoch()) {
                return null;
            }
            if (candidate.epoch() <= maxRetiredEpoch) {
                long retiredEpoch = retiredEpochOf(domain);
                if (retiredEpoch != Long.MIN_VALUE && candidate.epoch() <= retiredEpoch) {
                    return null;
                }
            }
            if ((!isolatedEmpty && isIsolated(domain.worldId(), domain.domainId()))
                || (!tokensEmpty && tokens.containsKey(domain))) {
                return null;
            }
            if (!tokensEmpty) {
                for (WriteLevel level : WRITE_LEVELS) {
                    if (level != domain.level() && tokens.containsKey(
                        new OwnershipDomain(domain.worldId(), level, domain.domainId()))) {
                        return null;
                    }
                }
            }
        }
        if (fastSingleRead) {
            activeSingleReadLease = null;
            singleLease.clearHeld();
            worldReaderCounts.clear();
            readerEpochs.clear();
            nonObjectReaderCount = 0;
            readersPresent = false;
        } else if (singleLease != null) {
            if (singleLease.heldSize() == cLen && readers.size() == cLen) {
                readers.clear();
                singleLease.clearHeld();
                worldReaderCounts.clear();
                readerEpochs.clear();
                nonObjectReaderCount = 0;
                readersPresent = false;
            } else {
                Set<OwnershipDomain> singleHeld = singleLease.heldSet();
                int removedFromWorld = 0;
                String batchWorld = null;
                boolean singleWorld = true;
                for (int ci = 0; ci < cLen; ci++) {
                    OwnershipDomain domain = domainOrder[ci];
                    Object domainReaders = readers.get(domain);
                    boolean removed = false;
                    if (domainReaders == singleLease) {
                        if (singleHeld.remove(domain)) {
                            readers.remove(domain);
                            removed = true;
                        }
                    } else if (domainReaders instanceof Set<?> set && !set.isEmpty()) {
                        @SuppressWarnings("unchecked")
                        Set<ReadLease> typed = (Set<ReadLease>) set;
                        if (typed.remove(singleLease) && singleHeld.remove(domain)) {
                            if (typed.isEmpty()) {
                                readers.remove(domain);
                            }
                            removed = true;
                        }
                    }
                    if (removed) {
                        if (domain.level() != WriteLevel.OBJECT && nonObjectReaderCount > 0) {
                            nonObjectReaderCount--;
                        }
                        if (batchWorld == null) {
                            batchWorld = domain.worldId();
                            removedFromWorld = 1;
                        } else if (singleWorld && batchWorld.equals(domain.worldId())) {
                            removedFromWorld++;
                        } else {
                            if (singleWorld) {
                                decrementWorldReaderCount(batchWorld, removedFromWorld);
                                singleWorld = false;
                            }
                            decrementWorldReaderCount(domain.worldId(), 1);
                        }
                    }
                }
                if (singleWorld && batchWorld != null && removedFromWorld > 0) {
                    decrementWorldReaderCount(batchWorld, removedFromWorld);
                }
                if (readers.isEmpty()) {
                    readersPresent = false;
                }
            }
        } else {
            for (int ci = 0; ci < cLen; ci++) {
                OwnershipDomain domain = domainOrder[ci];
                Object domainReaders = readers.get(domain);
                if (domainReaders instanceof ReadLease lease) {
                    if (leaseSet.contains(lease) && lease.heldSet().remove(domain)) {
                        removeRead(lease, domain);
                    }
                } else if (domainReaders instanceof Set<?> set && !set.isEmpty()) {
                    for (Object item : new java.util.ArrayList<>(set)) {
                        ReadLease lease = (ReadLease) item;
                        if (leaseSet.contains(lease) && lease.heldSet().remove(domain)) {
                            removeRead(lease, domain);
                        }
                    }
                }
            }
        }
        boolean useWaveMap = tokens.isEmpty() && activeWaveTokens == null
            && activeWavePin == null && pinned.isEmpty();
        if (useWaveMap) {
            activeWaveTokens = immutableByDomain;
            activeWavePin = immutableByDomain;
        } else {
            for (int ci = 0; ci < cLen; ci++) {
                tokens.put(domainOrder[ci], tokenOrder[ci]);
                pinned.put(domainOrder[ci], tokenOrder[ci].epoch());
            }
        }
        acquired.addAndGet(cLen);
        return new WriteWaveRetention(this, java.util.Arrays.asList(tokenOrder),
            immutableByDomain, domainOrder, tokenOrder);
    }

    /** The exclusive right over one wave's declared write domains, holding the real candidate
     * tokens. It is released on a clean finish or retained after a partial one; a released or
     * retained retention never reports a later clean success. */
    public static final class WriteWaveRetention {

        private enum State { ACTIVE, RELEASED, RETAINED, FAILED }

        private final OwnerRegistry registry;
        private final List<OwnerToken> tokens;
        private final Map<OwnershipDomain, OwnerToken> byDomain;
        private final OwnershipDomain[] domainOrder;
        private final OwnerToken[] tokenOrder;
        private final Set<OwnershipDomain> isolatedDomains = ConcurrentHashMap.newKeySet();
        private final Set<OwnershipDomain> releasedDomains = ConcurrentHashMap.newKeySet();
        private volatile State state = State.ACTIVE;
        private volatile boolean faultMarked;

        private WriteWaveRetention(OwnerRegistry registry, List<OwnerToken> tokens,
                                   Map<OwnershipDomain, OwnerToken> byDomain,
                                   OwnershipDomain[] domainOrder, OwnerToken[] tokenOrder) {
            this.registry = registry;
            this.tokens = java.util.Collections.unmodifiableList(tokens);
            this.byDomain = byDomain;
            this.domainOrder = domainOrder;
            this.tokenOrder = tokenOrder;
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
                    if (releasedDomains.contains(token.domain())
                        || isolatedDomains.contains(token.domain())) {
                        continue;
                    }
                    if (!registry.isolate(token)) {
                        state = State.FAILED;
                    } else {
                        isolatedDomains.add(token.domain());
                    }
                }
            }
        }

        /** Isolates only the specified declared domain after a single-actor partial fault without
         * poisoning unrelated healthy sibling actors in the same parallel write wave. */
        public synchronized boolean isolateDomain(OwnershipDomain domain) {
            if (domain == null) {
                return false;
            }
            OwnerToken token = byDomain.get(domain);
            if (token == null || releasedDomains.contains(domain)) {
                return false;
            }
            if (isolatedDomains.contains(domain)) {
                return true;
            }
            if (!registry.isolate(token)) {
                state = State.FAILED;
                return false;
            }
            isolatedDomains.add(domain);
            return true;
        }

        /** Releases only the specified declared domain once its terminal has been archived. */
        public synchronized boolean releaseDomain(OwnershipDomain domain) {
            if (domain == null) {
                return false;
            }
            if (releasedDomains.contains(domain)) {
                return true;
            }
            if (state != State.ACTIVE || faultMarked || isolatedDomains.contains(domain)) {
                return false;
            }
            OwnerToken token = byDomain.get(domain);
            if (token == null) {
                return false;
            }
            if (!registry.release(token)) {
                registry.isolate(token);
                isolatedDomains.add(domain);
                state = State.FAILED;
                return false;
            }
            releasedDomains.add(domain);
            return true;
        }

        /** Whether this specific domain has been isolated by a partial fault. */
        public boolean isDomainIsolated(OwnershipDomain domain) {
            return faultMarked || (domain != null && isolatedDomains.contains(domain));
        }

        /** Whether any individual domain in this wave was isolated. */
        public boolean hasIsolatedDomains() {
            return faultMarked || !isolatedDomains.isEmpty();
        }

        /** Whether a partial effect was observed for this wave component. */
        public boolean faultMarked() {
            return faultMarked;
        }

        /** Whether this wave may still lend the domain for a write; a faulted wave never does. */
        public boolean coversWrite(OwnershipDomain domain) {
            return state == State.ACTIVE && !faultMarked && domain != null
                && !isolatedDomains.contains(domain) && !releasedDomains.contains(domain)
                && byDomain.containsKey(domain);
        }

        /** The exact candidate token for one declared write domain, only while the wave is active,
         * unfaulted, and the token is still installed, pinned and not isolated. */
        public OwnerToken tokenFor(OwnershipDomain domain) {
            if (state != State.ACTIVE || faultMarked || domain == null
                || isolatedDomains.contains(domain) || releasedDomains.contains(domain)) {
                return null;
            }
            OwnerToken token = byDomain.get(domain);
            if (token == null || registry.isIsolated(domain.worldId(), domain.domainId())) {
                return null;
            }
            if (registry.activeWaveTokens == byDomain && registry.activeWavePin == byDomain) {
                return token;
            }
            if (!registry.isPinnedFast(domain, token.epoch())) {
                return null;
            }
            OwnerToken live = registry.lookupTokenFast(domain);
            return token.equals(live) ? live : null;
        }

        /** Clean finish: settles every remaining healthy token in one registry batch; individually
         * isolated domains remain isolated, and a refused release is isolated and stays a failure. */
        public synchronized boolean release() {
            if (state == State.RELEASED) {
                return true;
            }
            if (state != State.ACTIVE) {
                return false;
            }
            boolean clean = registry.releaseWriteWaveBatch(byDomain, domainOrder, tokenOrder,
                releasedDomains, isolatedDomains);
            if (!clean) {
                state = State.FAILED;
                return false;
            }
            state = isolatedDomains.isEmpty() ? State.RELEASED : State.RETAINED;
            return true;
        }

        /** Partial finish: isolates every remaining non-released token so an unknown prefix keeps its right. */
        public synchronized boolean retain() {
            if (state == State.RETAINED) {
                return true;
            }
            if (state != State.ACTIVE) {
                return false;
            }
            boolean clean = true;
            for (OwnerToken token : tokens) {
                if (releasedDomains.contains(token.domain())
                    || isolatedDomains.contains(token.domain())) {
                    continue;
                }
                if (!registry.isolate(token)) {
                    clean = false;
                } else {
                    isolatedDomains.add(token.domain());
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
        public boolean finished() {
            return state != State.ACTIVE;
        }
    }

    /** Takes shared rights all or none. An existing writer or isolated resource refuses the read. */
    @SuppressWarnings("unchecked")
    public synchronized ReadLease acquireRead(List<OwnershipDomain> domains, long worldEpoch) {
        int dLen = domains.size();
        if (dLen > 1 && activeWaveTokens == null && tokens.isEmpty() && !isolatedPresent
            && activeSingleReadLease == null && readers.isEmpty()) {
            OwnershipDomain first = domains.get(0);
            if (first != null && first.worldId() != null && first.level() == WriteLevel.OBJECT
                && first.domainId() != null) {
                String singleWorld = first.worldId();
                long live = worldEpochOf(singleWorld);
                if (live > 0L && live != worldEpoch) {
                    return null;
                }
                Long heldEpoch = readerEpochs.get(singleWorld);
                if (heldEpoch != null && heldEpoch != worldEpoch) {
                    return null;
                }
                OwnershipDomain[] arr = new OwnershipDomain[dLen];
                arr[0] = first;
                String prevId = first.domainId();
                boolean fastOk = true;
                for (int i = 1; i < dLen; i++) {
                    OwnershipDomain d = domains.get(i);
                    if (d == null || d.level() != WriteLevel.OBJECT
                        || (d.worldId() != singleWorld && !singleWorld.equals(d.worldId()))
                        || d.domainId() == null || prevId.compareTo(d.domainId()) >= 0) {
                        fastOk = false;
                        break;
                    }
                    arr[i] = d;
                    prevId = d.domainId();
                }
                if (fastOk) {
                    List<OwnershipDomain> keys =
                        java.util.Collections.unmodifiableList(java.util.Arrays.asList(arr));
                    ReadLease lease = new ReadLease(keys, arr, worldEpoch);
                    worldReaderCounts.merge(singleWorld, dLen, Integer::sum);
                    readerEpochs.put(singleWorld, worldEpoch);
                    activeSingleReadLease = lease;
                    readersPresent = true;
                    return lease;
                }
            }
        }
        List<OwnershipDomain> keys;
        Set<OwnershipDomain> ownedHeld = null;
        OwnershipDomain[] sortedCopy = null;
        if (dLen <= 1) {
            keys = List.copyOf(domains);
            if (dLen == 1) {
                sortedCopy = new OwnershipDomain[] { keys.get(0) };
            }
        } else {
            OwnershipDomain[] arr = new OwnershipDomain[dLen];
            boolean strictlySorted = true;
            OwnershipDomain prev = null;
            for (int i = 0; i < dLen; i++) {
                OwnershipDomain d = domains.get(i);
                if (d == null || d.worldId() == null || d.level() == null || d.domainId() == null) {
                    strictlySorted = false;
                    break;
                }
                if (prev != null && compareDomains(prev, d) >= 0) {
                    strictlySorted = false;
                    break;
                }
                arr[i] = d;
                prev = d;
            }
            if (strictlySorted) {
                keys = java.util.Collections.unmodifiableList(java.util.Arrays.asList(arr));
                sortedCopy = arr;
            } else {
                it.unimi.dsi.fastutil.objects.ObjectOpenHashSet<OwnershipDomain> dedup =
                    new it.unimi.dsi.fastutil.objects.ObjectOpenHashSet<>(Math.max(16, dLen), 0.5f);
                ArrayList<OwnershipDomain> ordered = new ArrayList<>(dLen);
                for (int i = 0; i < dLen; i++) {
                    OwnershipDomain d = domains.get(i);
                    if (dedup.add(d)) {
                        ordered.add(d);
                    }
                }
                keys = java.util.Collections.unmodifiableList(ordered);
                ownedHeld = dedup;
            }
        }
        if (activeWaveTokens != null) {
            materializeWaveTokens();
        }
        boolean tokensEmpty = tokens.isEmpty();
        boolean isolatedEmpty = !isolatedPresent;
        String cachedWorld = null;
        long cachedLive = 0L;
        Long cachedHeldEpoch = null;
        for (int ki = 0, kLen = keys.size(); ki < kLen; ki++) {
            OwnershipDomain domain = keys.get(ki);
            long live;
            Long heldEpoch;
            if (domain.worldId().equals(cachedWorld)) {
                live = cachedLive;
                heldEpoch = cachedHeldEpoch;
            } else {
                cachedWorld = domain.worldId();
                live = worldEpochOf(cachedWorld);
                cachedLive = live;
                heldEpoch = readerEpochs.get(cachedWorld);
                cachedHeldEpoch = heldEpoch;
            }
            if ((live > 0L && live != worldEpoch)
                || (!isolatedEmpty && isIsolated(domain.worldId(), domain.domainId()))) {
                return null;
            }
            if (heldEpoch != null && heldEpoch != worldEpoch) return null;
            if (!tokensEmpty) {
                for (WriteLevel level : WRITE_LEVELS) {
                    OwnershipDomain probe = level == domain.level()
                        ? domain : new OwnershipDomain(domain.worldId(), level, domain.domainId());
                    if (tokens.containsKey(probe)) {
                        return null;
                    }
                }
            }
        }
        ReadLease lease = ownedHeld != null
            ? new ReadLease(keys, ownedHeld, worldEpoch)
            : new ReadLease(keys, sortedCopy, worldEpoch);
        boolean useSingleFast = activeSingleReadLease == null && readers.isEmpty() && !keys.isEmpty();
        if (!useSingleFast && activeSingleReadLease != null) {
            materializeSingleReadLease();
        }
        String batchWorld = null;
        int batchWorldCount = 0;
        boolean singleWorld = true;
        for (int ki = 0, kLen = keys.size(); ki < kLen; ki++) {
            OwnershipDomain domain = keys.get(ki);
            if (!useSingleFast) {
                Object existing = readers.get(domain);
                if (existing == null) {
                    readers.put(domain, lease);
                } else if (existing instanceof ReadLease prior) {
                    Set<ReadLease> set = new HashSet<>(4);
                    set.add(prior);
                    set.add(lease);
                    readers.put(domain, set);
                } else {
                    ((Set<ReadLease>) existing).add(lease);
                }
            }
            if (domain.level() != WriteLevel.OBJECT) {
                nonObjectReaderCount++;
            }
            if (batchWorld == null) {
                batchWorld = domain.worldId();
                batchWorldCount = 1;
            } else if (singleWorld && batchWorld.equals(domain.worldId())) {
                batchWorldCount++;
            } else {
                if (singleWorld) {
                    worldReaderCounts.merge(batchWorld, batchWorldCount, Integer::sum);
                    readerEpochs.put(batchWorld, worldEpoch);
                    singleWorld = false;
                }
                worldReaderCounts.merge(domain.worldId(), 1, Integer::sum);
                readerEpochs.put(domain.worldId(), worldEpoch);
            }
        }
        if (singleWorld && batchWorld != null && batchWorldCount > 0) {
            worldReaderCounts.merge(batchWorld, batchWorldCount, Integer::sum);
            readerEpochs.put(batchWorld, worldEpoch);
        }
        if (useSingleFast) {
            activeSingleReadLease = lease;
            readersPresent = true;
        } else if (!readers.isEmpty()) {
            readersPresent = true;
        }
        return lease;
    }

    boolean hasReaders(OwnershipDomain domain) {
        if (!readersPresent) {
            return false;
        }
        synchronized (this) {
            ReadLease single = activeSingleReadLease;
            if (single != null) {
                if (nonObjectReaderCount == 0 && domain.level() == WriteLevel.OBJECT) {
                    return single.heldContains(domain);
                }
                for (WriteLevel level : WRITE_LEVELS) {
                    OwnershipDomain probe = level == domain.level()
                        ? domain : new OwnershipDomain(domain.worldId(), level, domain.domainId());
                    if (single.heldContains(probe)) {
                        return true;
                    }
                }
                return false;
            }
            for (WriteLevel level : WRITE_LEVELS) {
                if (readers.containsKey(new OwnershipDomain(domain.worldId(), level, domain.domainId()))) {
                    return true;
                }
            }
            return false;
        }
    }
    /** The newest retired generation of one domain: no token at or below it is installed again. */
    private final it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap<OwnershipDomain> retired =
        createRetiredMap();

    private static it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap<OwnershipDomain> createRetiredMap() {
        var map = new it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap<OwnershipDomain>(64, 0.5f);
        map.defaultReturnValue(Long.MIN_VALUE);
        return map;
    }

    /** The generation of each domain whose actual state is unknown after a partial effect. The right
     * stays installed and readers are isolated; expiry, release and a lifecycle reset leave it alone
     * until the owning holder resolves it explicitly. */
    private final Map<OwnershipDomain, Long> isolated = new ConcurrentHashMap<>();
    private volatile boolean isolatedPresent;
    private final AtomicLong isolationVersion = new AtomicLong(0L);
    private final AtomicLong lastIsolationLogNanos = new AtomicLong(0L);
    private final AtomicLong isolationLogCount = new AtomicLong(0L);
    private final AtomicLong suppressedIsolationLogs = new AtomicLong(0L);
    /** The installed generation of each domain an in-flight or publishing body still owns. Set in
     * the acquisition's critical section; expiry, reset and world change do not retire it, and only
     * the release of that generation clears it. A pin names one generation. */
    private final Map<OwnershipDomain, Long> pinned = new ConcurrentHashMap<>(64);
    private volatile Map<OwnershipDomain, OwnerToken> activeWaveTokens;
    private volatile Map<OwnershipDomain, OwnerToken> activeWavePin;
    private static final int RETIRED_COMPACT_THRESHOLD = 65_536;
    private static final int RETIRED_FALLBACK_LIMIT = 49_152;
    private static final int RETIRED_TRIM_TARGET = 32_768;
    private static final long RETIRED_SAFETY_WINDOW = 4096L;

    private final ArrayList<OwnershipDomain> fastRetiredDirtyObject = new ArrayList<>(8192);
    private final ArrayList<OwnershipDomain> fastRetiredDirtyOther = new ArrayList<>(64);
    private long maxRetiredEpoch = Long.MIN_VALUE;
    private long retiredFloorEpoch = Long.MIN_VALUE;
    private int nextRetiredCompactThreshold = RETIRED_COMPACT_THRESHOLD;

    /** Lock-free check for whether {@code domain} currently carries an active, pinned, or isolated right. */
    public boolean isHeldOrPinnedOrIsolated(OwnershipDomain domain) {
        if (domain == null) {
            return false;
        }
        Map<OwnershipDomain, OwnerToken> waveToks = activeWaveTokens;
        if (waveToks != null && waveToks.containsKey(domain)) {
            return true;
        }
        if (tokens.containsKey(domain)) {
            return true;
        }
        Map<OwnershipDomain, OwnerToken> wavePin = activeWavePin;
        if (wavePin != null && wavePin.containsKey(domain)) {
            return true;
        }
        if (pinned.containsKey(domain)) {
            return true;
        }
        return isolatedPresent && isolated.containsKey(domain);
    }

    /** Current count of retained retired-epoch entries across fast dirty lists and the retired map. */
    public synchronized int retiredEntryCount() {
        return retired.size() + fastRetiredDirtyObject.size() + fastRetiredDirtyOther.size();
    }

    private OwnerToken lookupTokenFast(OwnershipDomain domain) {
        Map<OwnershipDomain, OwnerToken> waveToks = activeWaveTokens;
        if (waveToks != null) {
            OwnerToken t = waveToks.get(domain);
            if (t != null) {
                return t;
            }
        }
        return tokens.get(domain);
    }

    private void materializeWaveTokens() {
        Map<OwnershipDomain, OwnerToken> waveToks = activeWaveTokens;
        if (waveToks != null) {
            tokens.putAll(waveToks);
            activeWaveTokens = null;
        }
    }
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
        if (activeWaveTokens != null) {
            materializeWaveTokens();
        }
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
            if (token.epoch() <= maxRetiredEpoch) {
                long retiredEpoch = retiredEpochOf(token.domain());
                if (retiredEpoch != Long.MIN_VALUE && token.epoch() <= retiredEpoch) {
                    staleAcquisitions.incrementAndGet();
                    return false;
                }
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
        Set<OwnershipDomain> seen = new HashSet<>(Math.max(16, candidates.size() * 2));
        boolean multiLevel = false;
        Map<OwnershipDomain, OwnerToken> wave = activeWaveTokens;
        if (wave != null) {
            for (int i = 0, n = candidates.size(); i < n; i++) {
                OwnerToken c = candidates.get(i);
                if (c != null && wave.get(c.domain()) != null) {
                    materializeWaveTokens();
                    wave = null;
                    break;
                }
            }
        }
        WriteLevel firstLevel = null;
        for (OwnerToken candidate : candidates) {
            if (candidate == null) {
                doubleHolder.addAndGet(candidates.size());
                return false;
            }
            if (firstLevel == null) {
                firstLevel = candidate.level();
            } else if (firstLevel != candidate.level()) {
                multiLevel = true;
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
            if (candidate.epoch() <= maxRetiredEpoch) {
                long retiredEpoch = retiredEpochOf(candidate.domain());
                if (retiredEpoch != Long.MIN_VALUE && candidate.epoch() <= retiredEpoch) {
                    staleAcquisitions.addAndGet(candidates.size());
                    return false;
                }
            }
            if (overlapsAnotherLevel(candidate)) {
                overlapRefusals.addAndGet(candidates.size());
                return false;
            }
        }
        if (multiLevel) {
            for (OwnerToken candidate : candidates) {
                if (tokens.get(candidate.domain()) == null && overlapsCandidate(candidate, candidates)) {
                    overlapRefusals.addAndGet(candidates.size());
                    return false;
                }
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
        if (activeWaveTokens != null) {
            materializeWaveTokens();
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
        if (activeWaveTokens != null) {
            materializeWaveTokens();
        }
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
            if (isolatedPresent) {
                if (isolated.remove(domain) != null) {
                    isolationVersion.incrementAndGet();
                }
                isolatedPresent = !isolated.isEmpty();
            }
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
        return Optional.ofNullable(lookupTokenFast(new OwnershipDomain(worldId, level, domainId)));
    }

    /** Reclaims every token whose expiry tick has passed, except the isolated and pinned ones: an
     * unknown effect and an in-flight publication both keep their right across the end of the hold
     * window. The hold window itself is unchanged; only the explicit obligation keeps it. */
    public synchronized int reclaimExpired(long tickIndex) {
        if (activeWaveTokens != null) {
            materializeWaveTokens();
        }
        reclaimPasses.incrementAndGet();
        int reclaimed = 0;
        for (Map.Entry<OwnershipDomain, OwnerToken> entry : tokens.entrySet()) {
            if (isolationHolds(entry.getKey(), entry.getValue())
                || pinHolds(entry.getKey(), entry.getValue())
                || !entry.getValue().expiredAt(tickIndex)) {
                continue;
            }
            if (tokens.remove(entry.getKey(), entry.getValue())) {
                if (isolatedPresent) {
                    if (isolated.remove(entry.getKey()) != null) {
                        isolationVersion.incrementAndGet();
                    }
                    isolatedPresent = !isolated.isEmpty();
                }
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
        if (activeWaveTokens != null) {
            materializeWaveTokens();
        }
        if (!readers.isEmpty() || activeSingleReadLease != null) {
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
                if (isolatedPresent) {
                    if (isolated.remove(entry.getKey()) != null) {
                        isolationVersion.incrementAndGet();
                    }
                    isolatedPresent = !isolated.isEmpty();
                }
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
        Map<OwnershipDomain, OwnerToken> waveToks = activeWaveTokens;
        return tokens.size() + (waveToks == null ? 0 : waveToks.size());
    }

    /** Records that the actual state of a domain is unknown after a partial effect. The right stays
     * installed and no sweep, release or reset can clear it. Only the holder that owns the domain
     * may raise the isolation, and the generation it names is the one installed at that moment. */
    public synchronized boolean isolate(OwnerToken expected) {
        if (activeWaveTokens != null) {
            materializeWaveTokens();
        }
        if (expected == null || !expected.equals(tokens.get(expected.domain()))) {
            return false;
        }
        Long prev = isolated.put(expected.domain(), expected.epoch());
        isolatedPresent = true;
        isolationVersion.incrementAndGet();
        if (prev == null) {
            logDomainIsolation(expected.domain(), expected);
        }
        return true;
    }

    synchronized boolean isolate(OwnershipDomain domain, String holderSiteId) {
        if (activeWaveTokens != null) {
            materializeWaveTokens();
        }
        OwnerToken current = tokens.get(domain);
        if (current == null || holderSiteId == null
            || !current.holderSiteId().equals(holderSiteId)) {
            return false;
        }
        Long prev = isolated.put(domain, current.epoch());
        isolatedPresent = true;
        isolationVersion.incrementAndGet();
        if (prev == null) {
            logDomainIsolation(domain, current);
        }
        return true;
    }

    /** Clears an isolation only for the owning holder and only for the generation it was raised
     * for, so a renewed, replaced or reincarnated right never inherits an old fault. */
    synchronized boolean resolveIsolation(OwnershipDomain domain, String holderSiteId) {
        if (activeWaveTokens != null) {
            materializeWaveTokens();
        }
        OwnerToken current = tokens.get(domain);
        Long generation = isolated.get(domain);
        if (current == null || generation == null || holderSiteId == null
            || !current.holderSiteId().equals(holderSiteId)
            || generation.longValue() != current.epoch()) {
            return false;
        }
        if (isolated.remove(domain, generation)) {
            isolationVersion.incrementAndGet();
        }
        isolatedPresent = !isolated.isEmpty();
        return true;
    }

    /** Whether any domain in this registry currently carries an isolation marker. */
    public boolean hasAnyIsolated() {
        return isolatedPresent;
    }

    /** Monotonic version incremented whenever the isolated domain set changes. */
    public long isolationVersion() {
        return isolationVersion.get();
    }

    /** Returns true when {@code worldId} carries a live isolation that cannot be guarded per block
     * section, per POI position, or per individual entity object and must disable entity batching. */
    public boolean hasEntityBatchBlockingIsolation(String worldId) {
        if (!isolatedPresent) {
            return false;
        }
        synchronized (this) {
            for (Map.Entry<OwnershipDomain, Long> entry : isolated.entrySet()) {
                OwnershipDomain domain = entry.getKey();
                OwnerToken live = lookupTokenFast(domain);
                if (live == null || entry.getValue().longValue() != live.epoch()) {
                    continue;
                }
                if (worldId != null && !worldId.equals(domain.worldId())) {
                    continue;
                }
                if (isEntityBatchBlockingDomain(domain)) {
                    return true;
                }
            }
            return false;
        }
    }

    private static boolean isEntityBatchBlockingDomain(OwnershipDomain domain) {
        WriteLevel level = domain.level();
        String id = domain.domainId();
        if (level == WriteLevel.SECTION && id.startsWith(BLOCK_SECTION_PREFIX)) {
            return false;
        }
        if (level == WriteLevel.OBJECT
            && (id.startsWith(POI_OCCUPANCY_PREFIX) || id.startsWith(ENTITY_STATE_PREFIX))) {
            return false;
        }
        return true;
    }

    /** Returns a snapshot of live isolated entity-state object domains for {@code worldId}. */
    public List<OwnershipDomain> isolatedEntityStateDomains(String worldId) {
        if (!isolatedPresent || worldId == null) {
            return List.of();
        }
        synchronized (this) {
            List<OwnershipDomain> result = null;
            for (Map.Entry<OwnershipDomain, Long> entry : isolated.entrySet()) {
                OwnershipDomain domain = entry.getKey();
                if (domain.level() != WriteLevel.OBJECT
                    || !worldId.equals(domain.worldId())
                    || !domain.domainId().startsWith(ENTITY_STATE_PREFIX)) {
                    continue;
                }
                OwnerToken live = lookupTokenFast(domain);
                if (live != null && entry.getValue().longValue() == live.epoch()) {
                    if (result == null) {
                        result = new ArrayList<>(4);
                    }
                    result.add(domain);
                }
            }
            return result == null ? List.of() : result;
        }
    }

    /** Returns the number of live isolated domains currently retained in this registry. */
    public int isolatedCount() {
        if (!isolatedPresent) {
            return 0;
        }
        synchronized (this) {
            int count = 0;
            for (Map.Entry<OwnershipDomain, Long> entry : isolated.entrySet()) {
                OwnerToken live = lookupTokenFast(entry.getKey());
                if (live != null && entry.getValue().longValue() == live.epoch()) {
                    count++;
                }
            }
            return count;
        }
    }

    /** Returns up to {@code limit} human-readable summaries of live isolated domains. */
    public List<String> isolatedSummarySamples(int limit) {
        if (!isolatedPresent || limit <= 0) {
            return List.of();
        }
        synchronized (this) {
            List<String> samples = new ArrayList<>(Math.min(limit, isolated.size()));
            for (Map.Entry<OwnershipDomain, Long> entry : isolated.entrySet()) {
                if (samples.size() >= limit) {
                    break;
                }
                OwnershipDomain domain = entry.getKey();
                OwnerToken live = lookupTokenFast(domain);
                if (live != null && entry.getValue().longValue() == live.epoch()) {
                    samples.add(domain.worldId() + "|" + domain.level() + "|" + domain.domainId());
                }
            }
            return samples;
        }
    }

    private void logDomainIsolation(OwnershipDomain domain, OwnerToken token) {
        long seen = isolationLogCount.incrementAndGet();
        long now = System.nanoTime();
        boolean emit = seen <= ISOLATION_INITIAL_BURST;
        if (!emit) {
            long prev = lastIsolationLogNanos.get();
            if (now - prev >= ISOLATION_LOG_WINDOW_NANOS
                && lastIsolationLogNanos.compareAndSet(prev, now)) {
                emit = true;
            }
        } else {
            lastIsolationLogNanos.set(now);
        }
        if (!emit) {
            suppressedIsolationLogs.incrementAndGet();
            return;
        }
        long suppressed = suppressedIsolationLogs.getAndSet(0L);
        if (suppressed > 0L) {
            LOGGER.warn(
                "Owner domain isolated: world={}, level={}, domain={}, holder={}, isolatedCount={} (suppressed={} prior logs)",
                domain.worldId(), domain.level(), domain.domainId(), token.holderSiteId(),
                isolated.size(), suppressed);
        } else {
            LOGGER.warn(
                "Owner domain isolated: world={}, level={}, domain={}, holder={}, isolatedCount={}",
                domain.worldId(), domain.level(), domain.domainId(), token.holderSiteId(),
                isolated.size());
        }
    }

    /** Whether the state of a domain is unknown because of a partial effect. Another level of the
     * same world and identity is the same affected resource, so it is isolated as well. */
    public boolean isIsolated(String worldId, String domainId) {
        if (!isolatedPresent) {
            return false;
        }
        synchronized (this) {
            for (WriteLevel level : WRITE_LEVELS) {
                OwnershipDomain key = new OwnershipDomain(worldId, level, domainId);
                Long epoch = isolated.get(key);
                OwnerToken live = lookupTokenFast(key);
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
        if (live == null) {
            return false;
        }
        Map<OwnershipDomain, OwnerToken> wavePin = activeWavePin;
        if (wavePin != null) {
            OwnerToken pinnedToken = wavePin.get(domain);
            if (pinnedToken != null && pinnedToken.epoch() == live.epoch()) {
                return true;
            }
        }
        Long generation = pinned.get(domain);
        return generation != null && generation.longValue() == live.epoch();
    }

    private void materializeWavePin() {
        Map<OwnershipDomain, OwnerToken> wavePin = activeWavePin;
        if (wavePin != null) {
            for (var entry : wavePin.entrySet()) {
                pinned.put(entry.getKey(), entry.getValue().epoch());
            }
            activeWavePin = null;
        }
    }

    private void clearPin(OwnershipDomain domain, long epoch) {
        if (activeWavePin != null && activeWavePin.containsKey(domain)) {
            materializeWavePin();
        }
        Long generation = pinned.get(domain);
        if (generation != null && generation.longValue() == epoch) {
            pinned.remove(domain, generation);
        }
    }

        private void decrementWorldReaderCount(String worldId, int delta) {
            int remaining = worldReaderCounts.getOrDefault(worldId, 0) - delta;
            if (remaining <= 0) {
                worldReaderCounts.remove(worldId);
                readerEpochs.remove(worldId);
            } else {
                worldReaderCounts.put(worldId, remaining);
            }
        }

        private synchronized boolean releaseWriteWaveBatch(Map<OwnershipDomain, OwnerToken> waveByDomain,
                                                           OwnershipDomain[] domainOrder,
                                                           OwnerToken[] tokenOrder,
                                                           Set<OwnershipDomain> releasedDomains,
                                                           Set<OwnershipDomain> isolatedDomains) {
            boolean clean = true;
            boolean hasReleased = !releasedDomains.isEmpty();
            boolean hasIsolated = !isolatedDomains.isEmpty();
            boolean registryIsolatedEmpty = !isolatedPresent;
            int len = domainOrder.length;
            if (!hasReleased && !hasIsolated && registryIsolatedEmpty
                && activeWaveTokens == waveByDomain && tokens.isEmpty()) {
                activeWaveTokens = null;
                if (activeWavePin == waveByDomain) {
                    activeWavePin = null;
                } else if (!pinned.isEmpty()) {
                    for (int i = 0; i < len; i++) {
                        pinned.remove(domainOrder[i], tokenOrder[i].epoch());
                    }
                }
                for (int i = 0; i < len; i++) {
                    retire(domainOrder[i], tokenOrder[i].epoch());
                }
                if (len > 0) {
                    releaseCalls.addAndGet(len);
                    released.addAndGet(len);
                }
                return true;
            }
            if (activeWaveTokens != null) {
                materializeWaveTokens();
            }
            if (!hasReleased && !hasIsolated && registryIsolatedEmpty
                && tokens.size() == len) {
                boolean allExact = true;
                for (int i = 0; i < len; i++) {
                    OwnerToken current = tokens.get(domainOrder[i]);
                    if (current == null || (current != tokenOrder[i] && !tokenOrder[i].equals(current))) {
                        allExact = false;
                        break;
                    }
                }
                if (allExact) {
                    tokens.clear();
                    if (activeWavePin == waveByDomain) {
                        activeWavePin = null;
                    } else if (!pinned.isEmpty()) {
                        for (int i = 0; i < len; i++) {
                            pinned.remove(domainOrder[i], tokenOrder[i].epoch());
                        }
                    }
                    for (int i = 0; i < len; i++) {
                        retire(domainOrder[i], tokenOrder[i].epoch());
                    }
                    if (len > 0) {
                        releaseCalls.addAndGet(len);
                        released.addAndGet(len);
                    }
                    return true;
                }
            }
            if (activeWavePin == waveByDomain) {
                materializeWavePin();
            }
            long callsCount = 0L;
            long releasedCount = 0L;
            long refusedCount = 0L;
            for (int i = 0; i < len; i++) {
                OwnershipDomain domain = domainOrder[i];
                OwnerToken token = tokenOrder[i];
                if ((hasReleased && releasedDomains.contains(domain))
                    || (hasIsolated && isolatedDomains.contains(domain))) {
                    continue;
                }
                callsCount++;
                OwnerToken current = tokens.get(domain);
                if (current == null || !token.equals(current)) {
                    refusedCount++;
                    clearPin(domain, token.epoch());
                    isolate(token);
                    isolatedDomains.add(domain);
                    hasIsolated = true;
                    clean = false;
                    continue;
                }
                if (!registryIsolatedEmpty && isolationHolds(domain, current)) {
                    refusedCount++;
                    isolate(token);
                    isolatedDomains.add(domain);
                    hasIsolated = true;
                    clean = false;
                    continue;
                }
                if (tokens.remove(domain, current)) {
                    if (!registryIsolatedEmpty) {
                        if (isolated.remove(domain) != null) {
                            isolationVersion.incrementAndGet();
                        }
                        isolatedPresent = !isolated.isEmpty();
                    }
                    pinned.remove(domain, current.epoch());
                    retire(domain, current.epoch());
                    releasedCount++;
                } else {
                    refusedCount++;
                    isolate(token);
                    isolatedDomains.add(domain);
                    hasIsolated = true;
                    clean = false;
                }
            }
            if (callsCount > 0L) {
                releaseCalls.addAndGet(callsCount);
            }
            if (releasedCount > 0L) {
                released.addAndGet(releasedCount);
            }
            if (refusedCount > 0L) {
                releaseRefused.addAndGet(refusedCount);
            }
            return clean;
        }

    private boolean isPinnedFast(OwnershipDomain domain, long epoch) {
        Map<OwnershipDomain, OwnerToken> wavePin = activeWavePin;
        if (wavePin != null) {
            OwnerToken pinnedToken = wavePin.get(domain);
            if (pinnedToken != null && pinnedToken.epoch() == epoch) {
                return true;
            }
        }
        Long generation = pinned.get(domain);
        return generation != null && generation.longValue() == epoch;
    }

    /** Whether the exact generation of a domain still carries an in-flight publication pin. */
    public synchronized boolean isPinned(OwnershipDomain domain, long epoch) {
        return isPinnedFast(domain, epoch);
    }

    /** Ends a registry lifecycle only while no right is active; a busy registry keeps every token
     * and generation, so a reset cannot retire a right a writer is still holding. */
    public synchronized boolean resetLifecycleIfIdle() {
        if (!tokens.isEmpty() || activeWaveTokens != null || !readers.isEmpty()
            || activeSingleReadLease != null) {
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
        Map<OwnershipDomain, OwnerToken> wave = activeWaveTokens;
        boolean tokensEmpty = tokens.isEmpty();
        if (tokensEmpty && wave == null) {
            return false;
        }
        if (wave != null) {
            if (wave instanceof SortedWaveMap swm) {
                if (swm.singleLevel != null && swm.singleLevel != candidate.level()) {
                    OwnerToken installed = swm.getByParts(
                        candidate.worldId(), swm.singleLevel, candidate.domainId());
                    if (installed != null && !sameHolderSite(installed, candidate)) {
                        return true;
                    }
                } else if (swm.singleLevel == null) {
                    for (WriteLevel level : WRITE_LEVELS) {
                        if (level == candidate.level()) {
                            continue;
                        }
                        OwnerToken installed = wave.get(
                            new OwnershipDomain(candidate.worldId(), level, candidate.domainId()));
                        if (installed != null && !sameHolderSite(installed, candidate)) {
                            return true;
                        }
                    }
                }
            } else {
                for (WriteLevel level : WRITE_LEVELS) {
                    if (level == candidate.level()) {
                        continue;
                    }
                    OwnerToken installed = wave.get(
                        new OwnershipDomain(candidate.worldId(), level, candidate.domainId()));
                    if (installed != null && !sameHolderSite(installed, candidate)) {
                        return true;
                    }
                }
            }
        }
        if (tokensEmpty) {
            return false;
        }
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
        if (activeWaveTokens != null) {
            materializeWaveTokens();
        }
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
                if (isolatedPresent) {
                    if (isolated.remove(entry.getKey()) != null) {
                        isolationVersion.incrementAndGet();
                    }
                    isolatedPresent = !isolated.isEmpty();
                }
                retire(entry.getKey(), entry.getValue().epoch());
                removed++;
            }
        }
        if (removed > 0) {
            lifecycleRetired.addAndGet(removed);
        }
    }

    private void retire(OwnershipDomain domain, long epoch) {
        OwnerRegistry owner = domain.fastRetiredRegistry;
        ArrayList<OwnershipDomain> dirtyList = domain.level == WriteLevel.OBJECT
            ? fastRetiredDirtyObject : fastRetiredDirtyOther;
        if (owner == null) {
            domain.fastRetiredRegistry = this;
            domain.fastRetiredEpoch = epoch;
            domain.fastRetiredDirty = true;
            dirtyList.add(domain);
        } else if (owner == this) {
            if (epoch <= domain.fastRetiredEpoch) {
                return;
            }
            domain.fastRetiredEpoch = epoch;
            if (!domain.fastRetiredDirty) {
                domain.fastRetiredDirty = true;
                dirtyList.add(domain);
            }
        } else {
            long prev = retired.put(domain, epoch);
            if (prev != Long.MIN_VALUE && prev > epoch) {
                retired.put(domain, prev);
                return;
            }
        }
        if (epoch > maxRetiredEpoch) {
            maxRetiredEpoch = epoch;
        }
        if (fastRetiredDirtyObject.size() + fastRetiredDirtyOther.size() + retired.size()
                > nextRetiredCompactThreshold) {
            compactRetiredLocked();
        }
    }

    private void compactRetiredLocked() {
        if (!fastRetiredDirtyObject.isEmpty()) {
            flushFastRetired(fastRetiredDirtyObject);
        }
        if (!fastRetiredDirtyOther.isEmpty()) {
            flushFastRetired(fastRetiredDirtyOther);
        }
        // Installed/pinned/isolated tokens bypass retiredEpochOf on renew/release, so long-lived
        // isolated entities must not pin the transient compaction watermark.
        long cutoff = maxRetiredEpoch - RETIRED_SAFETY_WINDOW;
        evictRetiredUpToLocked(cutoff);
        if (retired.size() > RETIRED_FALLBACK_LIMIT) {
            long fallbackCutoff = maxRetiredEpoch - 1L;
            if (fallbackCutoff > cutoff) {
                evictRetiredUpToLocked(fallbackCutoff);
            }
        }
        retired.trim(RETIRED_TRIM_TARGET);
        nextRetiredCompactThreshold = Math.max(RETIRED_COMPACT_THRESHOLD,
            retired.size() + RETIRED_TRIM_TARGET);
    }

    private void evictRetiredUpToLocked(long cutoff) {
        var it = retired.object2LongEntrySet().fastIterator();
        while (it.hasNext()) {
            var entry = it.next();
            OwnershipDomain domain = entry.getKey();
            if (domain.level != WriteLevel.OBJECT && domain.level != WriteLevel.SECTION) {
                continue;
            }
            long ep = entry.getLongValue();
            if (ep > cutoff || isHeldOrPinnedOrIsolated(domain)) {
                continue;
            }
            it.remove();
            if (ep > retiredFloorEpoch) {
                retiredFloorEpoch = ep;
            }
            if (domain.fastRetiredRegistry == this) {
                domain.fastRetiredRegistry = null;
                domain.fastRetiredEpoch = Long.MIN_VALUE;
                domain.fastRetiredDirty = false;
            }
        }
    }

    private long retiredEpochOf(OwnershipDomain domain) {
        if (maxRetiredEpoch == Long.MIN_VALUE) {
            return Long.MIN_VALUE;
        }
        ArrayList<OwnershipDomain> dirtyList = domain.level == WriteLevel.OBJECT
            ? fastRetiredDirtyObject : fastRetiredDirtyOther;
        if (!dirtyList.isEmpty()) {
            flushFastRetired(dirtyList);
        }
        long exact = retired.getLong(domain);
        return (domain.level == WriteLevel.OBJECT || domain.level == WriteLevel.SECTION)
            ? Math.max(retiredFloorEpoch, exact)
            : exact;
    }

    private void flushFastRetired(ArrayList<OwnershipDomain> dirtyList) {
        for (int i = 0, n = dirtyList.size(); i < n; i++) {
            OwnershipDomain d = dirtyList.get(i);
            long epoch = d.fastRetiredEpoch;
            d.fastRetiredDirty = false;
            long prev = retired.put(d, epoch);
            if (prev != Long.MIN_VALUE && prev > epoch) {
                retired.put(d, prev);
            }
        }
        dirtyList.clear();
    }

    private static int compareDomains(OwnershipDomain a, OwnershipDomain b) {
        int cmp = a.worldId.compareTo(b.worldId);
        if (cmp != 0) {
            return cmp;
        }
        cmp = a.level.ordinal() - b.level.ordinal();
        if (cmp != 0) {
            return cmp;
        }
        return a.domainId.compareTo(b.domainId);
    }

    private static int binarySearchDomain(OwnershipDomain[] sorted, OwnershipDomain target) {
        int lo = 0;
        int hi = sorted.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int cmp = compareDomains(sorted[mid], target);
            if (cmp < 0) {
                lo = mid + 1;
            } else if (cmp > 0) {
                hi = mid - 1;
            } else {
                return mid;
            }
        }
        return -1;
    }

    /** Immutable read-only map backed by strictly sorted domain and token arrays, avoiding hash
     * map allocation during wave retention while supporting O(log N) concurrent lookups. */
    private static final class SortedWaveMap extends java.util.AbstractMap<OwnershipDomain, OwnerToken> {

        private final String singleWorld;
        private final WriteLevel singleLevel;
        private final OwnershipDomain[] domains;
        private final OwnerToken[] tokens;

        private SortedWaveMap(String singleWorld, WriteLevel singleLevel,
                              OwnershipDomain[] domains, OwnerToken[] tokens) {
            this.singleWorld = singleWorld;
            this.singleLevel = singleLevel;
            this.domains = domains;
            this.tokens = tokens;
        }

        OwnerToken getByParts(String worldId, WriteLevel level, String domainId) {
            if (singleWorld != null) {
                if (level != singleLevel
                    || (worldId != singleWorld && !singleWorld.equals(worldId))) {
                    return null;
                }
                int lo = 0;
                int hi = domains.length - 1;
                while (lo <= hi) {
                    int mid = (lo + hi) >>> 1;
                    int cmp = domains[mid].domainId.compareTo(domainId);
                    if (cmp < 0) {
                        lo = mid + 1;
                    } else if (cmp > 0) {
                        hi = mid - 1;
                    } else {
                        return tokens[mid];
                    }
                }
                return null;
            }
            return get(new OwnershipDomain(worldId, level, domainId));
        }

        @Override
        public OwnerToken get(Object key) {
            if (!(key instanceof OwnershipDomain d)) {
                return null;
            }
            if (singleWorld != null) {
                if (d.level != singleLevel
                    || (d.worldId != singleWorld && !singleWorld.equals(d.worldId))) {
                    return null;
                }
                String target = d.domainId;
                int lo = 0;
                int hi = domains.length - 1;
                while (lo <= hi) {
                    int mid = (lo + hi) >>> 1;
                    int cmp = domains[mid].domainId.compareTo(target);
                    if (cmp < 0) {
                        lo = mid + 1;
                    } else if (cmp > 0) {
                        hi = mid - 1;
                    } else {
                        return tokens[mid];
                    }
                }
                return null;
            }
            int idx = binarySearchDomain(domains, d);
            return idx >= 0 ? tokens[idx] : null;
        }

        @Override
        public boolean containsKey(Object key) {
            return get(key) != null;
        }

        @Override
        public int size() {
            return domains.length;
        }

        @Override
        public Set<Map.Entry<OwnershipDomain, OwnerToken>> entrySet() {
            return new java.util.AbstractSet<>() {
                @Override
                public int size() {
                    return domains.length;
                }

                @Override
                public java.util.Iterator<Map.Entry<OwnershipDomain, OwnerToken>> iterator() {
                    return new java.util.Iterator<>() {
                        private int index;

                        @Override
                        public boolean hasNext() {
                            return index < domains.length;
                        }

                        @Override
                        public Map.Entry<OwnershipDomain, OwnerToken> next() {
                            if (index >= domains.length) {
                                throw new java.util.NoSuchElementException();
                            }
                            int i = index++;
                            return new SimpleImmutableEntry<>(domains[i], tokens[i]);
                        }
                    };
                }
            };
        }
    }

    private static boolean isBlankFast(String s) {
        return s == null || s.isEmpty() || (s.charAt(0) <= ' ' && s.isBlank());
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
     * token under. Precomputes its hash code so high-frequency map operations avoid rehashing. */
    public static final class OwnershipDomain {

        private final String worldId;
        private final WriteLevel level;
        private final String domainId;
        private final int hash;
        OwnerRegistry fastRetiredRegistry;
        long fastRetiredEpoch = Long.MIN_VALUE;
        boolean fastRetiredDirty;

        public OwnershipDomain(String worldId, WriteLevel level, String domainId) {
            this.worldId = worldId;
            this.level = level;
            this.domainId = domainId;
            int h = worldId == null ? 0 : worldId.hashCode();
            h = 31 * h + (level == null ? 0 : level.hashCode());
            h = 31 * h + (domainId == null ? 0 : domainId.hashCode());
            this.hash = h;
        }

        public String worldId() {
            return worldId;
        }

        public WriteLevel level() {
            return level;
        }

        public String domainId() {
            return domainId;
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
            if (!(other instanceof OwnershipDomain that) || this.hash != that.hash
                || this.level != that.level) {
                return false;
            }
            return java.util.Objects.equals(this.domainId, that.domainId)
                && java.util.Objects.equals(this.worldId, that.worldId);
        }

        @Override
        public String toString() {
            return "OwnershipDomain[worldId=" + worldId + ", level=" + level
                + ", domainId=" + domainId + "]";
        }
    }
}
