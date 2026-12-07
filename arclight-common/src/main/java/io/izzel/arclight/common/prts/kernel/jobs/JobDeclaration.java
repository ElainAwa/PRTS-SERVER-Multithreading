/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.jobs;

import io.izzel.arclight.common.prts.kernel.auth.HolderKind;
import io.izzel.arclight.common.prts.kernel.auth.WriteLevel;
import io.izzel.arclight.common.prts.kernel.shares.ShareClass;

import java.util.ArrayList;
import java.util.List;

/** One job as a domain declares it, before anything is frozen: its identity, the read and write
 * domains it may touch, its true predecessors, its priority, its affinity group, the scope a
 * cancellation of it reaches, the bound of its batch, the share class it is metered under and the
 * write rights it asks to hold while it runs. */
public record JobDeclaration(String key, long handle, String worldId, String domainId, int level,
                             List<String> predecessors, int priority, String affinityKey,
                             String cancelScope, List<DomainRef> readSet, List<DomainRef> writeSet,
                             ShareClass shareClass, SiteClass siteClass, int batchKind,
                             int batchBound, List<OwnerDemand> ownerDemands, WriteRange range,
                             long logicalUpdateOrdinal) {

    /** A declaration that names no logical update ordinal: the shape every job had before one
     * tick's update could be named, kept so a job that has none does not have to say so. */
    public JobDeclaration(String key, long handle, String worldId, String domainId, int level,
                          List<String> predecessors, int priority, String affinityKey,
                          String cancelScope, List<DomainRef> readSet, List<DomainRef> writeSet,
                          ShareClass shareClass, SiteClass siteClass, int batchKind, int batchBound,
                          List<OwnerDemand> ownerDemands, WriteRange range) {
        this(key, handle, worldId, domainId, level, predecessors, priority, affinityKey, cancelScope,
            readSet, writeSet, shareClass, siteClass, batchKind, batchBound, ownerDemands, range, 0L);
    }

    /** A declaration of one tick's update that declares no spatial range. */
    public JobDeclaration(String key, long handle, String worldId, String domainId, int level,
                          List<String> predecessors, int priority, String affinityKey,
                          String cancelScope, List<DomainRef> readSet, List<DomainRef> writeSet,
                          ShareClass shareClass, SiteClass siteClass, int batchKind, int batchBound,
                          List<OwnerDemand> ownerDemands, long logicalUpdateOrdinal) {
        this(key, handle, worldId, domainId, level, predecessors, priority, affinityKey, cancelScope,
            readSet, writeSet, shareClass, siteClass, batchKind, batchBound, ownerDemands, null,
            logicalUpdateOrdinal);
    }

    /** One write right a job asks for: which world and level of it, which holder should hold it, and
     * for how many ticks from the moment it is granted. The demand is what a job declares, not what it
     * is given; the planning period decides whether anything is granted for it, and a demand it
     * refuses is refused with a code and never turned into a credential. */
    public record OwnerDemand(String worldId, WriteLevel level, String domainId,
                              HolderKind holderKind, String holderSiteId, int holdTicks) {

        public OwnerDemand {
            if (worldId == null || worldId.isEmpty()) {
                throw new IllegalArgumentException("an owner demand needs a world");
            }
            if (level == null) {
                throw new IllegalArgumentException("an owner demand needs an ownership level");
            }
            if (domainId == null || domainId.isEmpty()) {
                throw new IllegalArgumentException("an owner demand needs a domain");
            }
            if (holderKind == null || holderKind == HolderKind.UNREGISTERED) {
                throw new IllegalArgumentException("an unregistered holder cannot own a domain");
            }
            if (holderSiteId == null || holderSiteId.isEmpty()) {
                throw new IllegalArgumentException("an owner demand needs the holder it is asked for");
            }
        }

        public String key() {
            return worldId + "/" + domainId + "@" + level;
        }
    }

    /** A declaration that declares no spatial range: the shape every job had before a range could be
     * declared, kept so a job that has none does not have to say so. */
    public JobDeclaration(String key, long handle, String worldId, String domainId, int level,
                          List<String> predecessors, int priority, String affinityKey,
                          String cancelScope, List<DomainRef> readSet, List<DomainRef> writeSet,
                          ShareClass shareClass, SiteClass siteClass, int batchKind, int batchBound,
                          List<OwnerDemand> ownerDemands) {
        this(key, handle, worldId, domainId, level, predecessors, priority, affinityKey, cancelScope,
            readSet, writeSet, shareClass, siteClass, batchKind, batchBound, ownerDemands, null);
    }

    /** A declaration that asks for no write right: the shape every job had before rights were
     * declared, kept so a job that needs none does not have to say so. */
    public JobDeclaration(String key, long handle, String worldId, String domainId, int level,
                          List<String> predecessors, int priority, String affinityKey,
                          String cancelScope, List<DomainRef> readSet, List<DomainRef> writeSet,
                          ShareClass shareClass, SiteClass siteClass, int batchKind, int batchBound) {
        this(key, handle, worldId, domainId, level, predecessors, priority, affinityKey, cancelScope,
            readSet, writeSet, shareClass, siteClass, batchKind, batchBound, List.of(), null);
    }

    /** One read or write domain: the world, the domain inside it and the ownership level. The world is
     * part of the identity, so a set that spans two worlds is visible as such before anything is
     * frozen. */
    public record DomainRef(String worldId, String domainId, int level) {

        public DomainRef {
            if (worldId == null) {
                throw new IllegalArgumentException("a domain reference needs a world");
            }
            if (domainId == null || domainId.isEmpty()) {
                throw new IllegalArgumentException("a domain reference needs a domain");
            }
            if (level < 0) {
                throw new IllegalArgumentException("a domain reference needs an ownership level");
            }
        }

        public String key() {
            return worldId + "/" + domainId + "@" + level;
        }
    }

    /** How a site of this job is known to the planning period. An unknown site may not be run in
     * parallel: it is forced onto the conservative mode and counted, never silently defaulted. */
    public enum SiteClass {
        PARALLEL,
        SERIAL,
        UNKNOWN
    }

    /** The cell size a declared range counts in, named here so a declaration reaches outside no package. */
    public enum RangeGranularity {
        CHUNK,
        SECTION,
        BLOCK
    }

    /** The spatial range a job declares, if it declares one: at which granularity and which cells, in
     * the order given. The array is copied in and out, so a range is deeply immutable and the frozen
     * node shares the one instance; it says what the job would write, and nothing here grants it. */
    public record WriteRange(RangeGranularity granularity, long[] cells) {

        public WriteRange {
            cells = cells == null ? new long[0] : cells.clone();
        }

        @Override
        public long[] cells() {
            return cells.clone();
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof WriteRange range && granularity == range.granularity
                && java.util.Arrays.equals(cells, range.cells);
        }

        @Override
        public int hashCode() {
            return 31 * java.util.Objects.hashCode(granularity) + java.util.Arrays.hashCode(cells);
        }

        @Override
        public String toString() {
            return "WriteRange[" + granularity + ", cells=" + java.util.Arrays.toString(cells) + "]";
        }
    }

    public JobDeclaration {
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("a job needs a key");
        }
        if (worldId == null || worldId.isEmpty()) {
            throw new IllegalArgumentException("a job needs a world");
        }
        if (domainId == null || domainId.isEmpty()) {
            throw new IllegalArgumentException("a job needs a domain");
        }
        if (level < 0) {
            throw new IllegalArgumentException("a job needs an ownership level");
        }
        if (affinityKey == null || affinityKey.isEmpty()) {
            throw new IllegalArgumentException("a job needs an affinity group");
        }
        if (cancelScope == null || cancelScope.isEmpty()) {
            throw new IllegalArgumentException("a job needs a cancellation scope");
        }
        if (shareClass == null || siteClass == null) {
            throw new IllegalArgumentException("a job needs a share class and a site class");
        }
        predecessors = List.copyOf(predecessors == null ? List.of() : predecessors);
        readSet = List.copyOf(readSet == null ? List.of() : readSet);
        writeSet = List.copyOf(writeSet == null ? List.of() : writeSet);
        ownerDemands = List.copyOf(ownerDemands == null ? List.of() : ownerDemands);
        if (logicalUpdateOrdinal < 0L) {
            throw new IllegalArgumentException("a job cannot name a negative update ordinal");
        }
    }

    /** Whether this declaration names the logical update it belongs to. */
    public boolean declaresLogicalUpdateOrdinal() {
        return logicalUpdateOrdinal > 0L;
    }

    private record CachedAffinity(String worldId, String domainId, String affinityKey, String value) {
    }

    private static volatile CachedAffinity lastAffinity;

    /** The affinity of one job: two jobs with the same affinity keep their relative order. */
    public String affinity() {
        CachedAffinity cached = lastAffinity;
        if (cached != null
            && (worldId == cached.worldId || worldId.equals(cached.worldId))
            && (domainId == cached.domainId || domainId.equals(cached.domainId))
            && (affinityKey == cached.affinityKey || affinityKey.equals(cached.affinityKey))) {
            return cached.value;
        }
        String value = worldId + "/" + domainId + "/" + affinityKey;
        lastAffinity = new CachedAffinity(worldId, domainId, affinityKey, value);
        return value;
    }

    /** The write domains this job declares, without the level and without duplicates. */
    public List<String> writeDomains() {
        int len = writeSet.size();
        if (len == 0) {
            return List.of();
        }
        if (len == 1) {
            return List.of(writeSet.get(0).domainId());
        }
        List<String> domains = new ArrayList<>(len);
        for (int i = 0; i < len; i++) {
            String id = writeSet.get(i).domainId();
            if (!domains.contains(id)) {
                domains.add(id);
            }
        }
        return domains;
    }

    /** Whether the declared write set spans more than one domain: such a job is split into an
     * in-domain job and an intent, and the planning period is where that split is decided. */
    public boolean crossesDomains() {
        int len = writeSet.size();
        if (len <= 1) {
            return false;
        }
        String first = writeSet.get(0).domainId();
        for (int i = 1; i < len; i++) {
            if (!first.equals(writeSet.get(i).domainId())) {
                return true;
            }
        }
        return false;
    }

    /** Whether any declared reference belongs to another world than the job itself. A cross-world
     * write is never split silently: the two worlds have no common order, so it is refused. */
    public boolean crossesWorlds() {
        for (int i = 0, len = writeSet.size(); i < len; i++) {
            DomainRef ref = writeSet.get(i);
            if (ref.worldId() != worldId && !ref.worldId().equals(worldId)) {
                return true;
            }
        }
        return false;
    }
}
