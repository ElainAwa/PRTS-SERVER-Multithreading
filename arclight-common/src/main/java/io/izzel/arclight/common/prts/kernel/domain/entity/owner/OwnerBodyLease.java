/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.auth.HolderKind;
import io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry;
import io.izzel.arclight.common.prts.kernel.auth.OwnerToken;
import io.izzel.arclight.common.prts.kernel.auth.WriteAttempt;
import io.izzel.arclight.common.prts.kernel.auth.WriteLevel;
import io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots;
import io.izzel.arclight.common.prts.kernel.auth.WriteWaveBorrow;
import io.izzel.arclight.common.prts.kernel.auth.WriteVerdict;
import io.izzel.arclight.common.prts.kernel.domain.entity.LiveEntityAccess;
import io.izzel.arclight.common.prts.kernel.codes.WriteDisposition;
import io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations;
import io.izzel.arclight.common.prts.kernel.domain.entity.OwnerContext;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/** The real registry lease one deferred walk body runs under: the row's object domain is acquired
 * from the process owner registry before the worker body and released after it, so two bodies of one
 * row can never run under one domain. The lease is a diagnostic contract until the batch is wired to
 * the plan's commit chain; a refusal is terminal and never falls back to the host tick. */
public final class OwnerBodyLease {

    /** The diagnostic switch; off in every shipped build. */
    public static final String PROPERTY = "arclight.prts.ownerBatchLease";
    /** The diagnostic switch for the write-authority decision on the same row; off by default. */
    public static final String AUTHORITY_PROPERTY = "arclight.prts.ownerBatchAuthority";

    private static final String ENTITY_STATE_PREFIX = "entity-state:";
    /** The lease one body holds on the thread that runs it; a native setter borrows it there. */
    private static final ThreadLocal<OwnerBodyLease> CURRENT = new ThreadLocal<>();
    /** The exact credential an owner thread binds while it replays the host Post of a published
     * row after the worker thread already detached. Native setters then borrow the same token
     * instead of minting a second host credential for the same object. */
    private static final ThreadLocal<ReplayBinding> REPLAY = new ThreadLocal<>();

    private record ReplayBinding(OwnerBodyLease lease, ReplayBinding previous) {
    }
    /** The host-position credential this thread acquired for one actor while no body lease exists. */
    private static final ThreadLocal<HostCredential> HOST = new ThreadLocal<>();

    private record HostCredential(OwnerRegistry registry, WriteVersionSlots versions,
                                  OwnerToken token, HostCredential previous) {
    }

    private final OwnerRegistry registry;
    private final OwnerToken token;
    private final WriteVersionSlots versions;
    /** The wave retention this lease borrows from, or null when it owns its own token. Captured at
     * construction so a fault isolated after the borrow scope ended still marks the wave. */
    private final OwnerRegistry.WriteWaveRetention borrowedRetention;
    /** The lease the thread held before this one, restored when this body ends. */
    private OwnerBodyLease previous;

    OwnerBodyLease(OwnerRegistry registry, OwnerToken token) {
        this(registry, token, WriteVersionSlots.NOTHING, null);
    }

    OwnerBodyLease(OwnerRegistry registry, OwnerToken token, WriteVersionSlots versions) {
        this(registry, token, versions, null);
    }

    OwnerBodyLease(OwnerRegistry registry, OwnerToken token, WriteVersionSlots versions,
                   OwnerRegistry.WriteWaveRetention borrowedRetention) {
        this.registry = registry;
        this.token = token;
        this.versions = versions;
        this.borrowedRetention = borrowedRetention;
    }

    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }

    /** Builds one actor's real write candidate before the body from the live version grant, keeping
     * the expected version, authorization epoch, plan and world incarnation. */
    public static OwnerToken candidate(OwnerRegistry registry, OwnerContext context, String worldId,
                                       String domainId, long tick, long planSequence) {
        if (registry == null || context == null || worldId == null || domainId == null
            || domainId.isBlank() || tick < 0L || planSequence <= 0L) {
            throw new IllegalArgumentException("an actor candidate needs a real world, domain and plan");
        }
        context.versions().refresh(true);
        long expectedVersion = context.versions().grant(worldId, WriteLevel.OBJECT, domainId);
        long worldEpoch = registry.worldEpochOf(worldId);
        if (expectedVersion <= 0L || worldEpoch <= 0L) {
            throw new IllegalStateException(
                "an actor candidate needs a positive version and world incarnation");
        }
        return new OwnerToken(worldId, WriteLevel.OBJECT, domainId, registry.mintEpoch(),
            expectedVersion, tick, tick + 2L, HolderKind.REGISTERED,
            context.primarySite().siteId(), planSequence, worldEpoch);
    }

    /** Acquires the real object-domain lease for one row; a refusal is terminal. */
    public static OwnerBodyLease acquire(ServerLevel level, Entity entity, long tick,
                                         long planOrder) {
        return acquire(level, entity, tick, planOrder, null);
    }

    /** The same, borrowing the frozen actor domain instead of re-deriving one from the live
     * generation; the caller has already checked that the frozen identity still names this object. */
    public static OwnerBodyLease acquire(ServerLevel level, Entity entity, long tick,
                                         long planOrder, String frozenDomainId) {
        StageCounters.note("ownerBatchLeaseAcquire");
        if (!enabled()) {
            return null;
        }
        OwnerContext context = KernelModule.instance().ownerContext();
        OwnerRegistry registry = context.registry();
        String worldId = level.dimension().location().toString();
        long uuidHigh = entity.getUUID().getMostSignificantBits();
        long uuidLow = entity.getUUID().getLeastSignificantBits();
        long generation = EntityObjectGenerations.shared()
            .generationOf(worldId, uuidHigh, uuidLow);
        String domainId = frozenDomainId != null ? frozenDomainId
            : ENTITY_STATE_PREFIX + uuidHigh + ":" + uuidLow + ":" + generation;
        if (WriteWaveBorrow.present()) {
            if (WriteWaveBorrow.registry() != registry || !WriteWaveBorrow.active()) {
                // A borrow scope of another registry or an already-settled retention must never
                // fall back to a fresh mint: it is an explicit misuse.
                throw new IllegalStateException("a write wave borrow does not belong to this registry");
            }
            OwnerToken borrowedToken = WriteWaveBorrow.borrow(
                new OwnerRegistry.OwnershipDomain(worldId, WriteLevel.OBJECT, domainId));
            if (borrowedToken == null) {
                // An active write wave that does not declare this actor domain must refuse before
                // the effect, never mint a fresh right outside the declared set.
                throw new IllegalStateException("a write wave does not declare this actor domain");
            }
            OwnerBodyLease lease = new OwnerBodyLease(registry, borrowedToken, context.versions(),
                WriteWaveBorrow.retention());
            lease.previous = CURRENT.get();
            CURRENT.set(lease);
            io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit.bindLease(domainId);
            return lease;
        }
        // The kernel's planning period is off in this diagnostic window, so the slot would answer
        // NOT_CARRIED; the opt-in lease grants it locally instead of inventing a version.
        context.versions().refresh(true);
        long expectedVersion = context.versions().grant(worldId, WriteLevel.OBJECT, domainId);
        long epoch = registry.mintEpoch();
        OwnerToken token = new OwnerToken(worldId, WriteLevel.OBJECT, domainId, epoch,
            expectedVersion, tick, tick + 2L, HolderKind.REGISTERED,
            context.primarySite().siteId(), 0L, registry.worldEpochOf(worldId));
        // Pin in the same critical section as the install: a sweep, reset or world incarnation
        // change between the acquire and the first body step must not retire a right the body is
        // about to publish.
        if (!registry.acquirePinned(token)) {
            StageCounters.note("ownerBatchLeaseRefusal");
            throw new IllegalStateException("owner batch lease refused");
        }
        StageCounters.note("ownerBatchLeaseHeld");
        io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit.bindLease(domainId);
        OwnerBodyLease lease = new OwnerBodyLease(registry, token, context.versions());
        lease.previous = CURRENT.get();
        CURRENT.set(lease);
        if (Boolean.getBoolean(AUTHORITY_PROPERTY)) {
            WriteAttempt attempt = WriteAttempt
                .builder(KernelModule.instance().authority().nextAttemptId(), worldId,
                    context.primarySite().siteId())
                .holder(HolderKind.REGISTERED, context.primarySite().siteId(),
                    Thread.currentThread().getName())
                .target(WriteLevel.OBJECT, domainId)
                .domains(java.util.Set.of(domainId), java.util.Set.of())
                .version(expectedVersion, tick, planOrder)
                .worldEpoch(registry.worldEpochOf(worldId))
                .admitted(true)
                .declaredOwner(token)
                .build();
            WriteVerdict verdict = KernelModule.instance().authority().authorize(attempt);
            if (verdict.disposition() != WriteDisposition.GRANT) {
                StageCounters.note("ownerBatchAuthorityDeny");
                lease.release();
                throw new IllegalStateException("owner batch authority refused: "
                    + verdict.disposition() + " " + verdict.reason());
            }
            StageCounters.note("ownerBatchAuthorityGrant");
        }
        return lease;
    }

    void isolate() {
        try {
            // A borrowed lease owns no token of its own: mark the captured retention so a clean
            // finish still retains this unknown prefix, even when the borrow scope already ended.
            if (borrowedRetention != null) {
                borrowedRetention.markFault();
            } else if (!registry.isolate(token)) {
                throw new IllegalStateException("owner batch fault could not retain its domain");
            }
        } finally {
            clearCurrent(this);
            clearReplay(this);
        }
    }

    /** Detaches this lease from the calling thread's scope without touching the installed right.
     * The owning record keeps the exact credential across the owner terminal and host replay; the
     * release that clears the pin happens only after the effect is archived. */
    void detach() {
        clearCurrent(this);
    }

    /** Binds this exact retained credential to the current (host) thread while it replays the
     * row's host Post. A native setter then borrows the same token instead of minting a host
     * credential for an object a publishing body still owns. */
    void bindForReplay() {
        REPLAY.set(new ReplayBinding(this, REPLAY.get()));
    }

    void unbindForReplay() {
        clearReplay(this);
    }

    /** Releases the lease; a refusal here is terminal because the domain must not stay installed.
     * A successful release also clears the publication pin of this exact generation. */
    public void release() {
        try {
            // A borrowed lease returns only the borrow; the wave retention owns the token.
            if (borrowedRetention == null && !registry.release(token)) {
                StageCounters.note("ownerBatchLeaseReleaseRefusal");
                throw new IllegalStateException("owner batch lease release refused");
            }
        } finally {
            clearCurrent(this);
            clearReplay(this);
        }
        if (borrowedRetention == null) {
            StageCounters.note("ownerBatchLeaseReleased");
        }
    }

    private static void clearCurrent(OwnerBodyLease lease) {
        if (CURRENT.get() == lease) {
            if (lease.previous != null) {
                CURRENT.set(lease.previous);
            } else {
                CURRENT.remove();
            }
        }
    }

    private static void clearReplay(OwnerBodyLease lease) {
        ReplayBinding binding = REPLAY.get();
        if (binding != null && binding.lease() == lease) {
            if (binding.previous() == null) REPLAY.remove();
            else REPLAY.set(binding.previous());
        }
    }

    /** The lease of this thread when it covers exactly this entity's object domain, else null. A
     * replay binding counts as held: it is the exact credential the owner retained through the
     * host Post and must not be replaced by a freshly minted host credential. */
    private static OwnerBodyLease currentMatching(Entity entity) {
        for (OwnerBodyLease held = CURRENT.get(); held != null; held = held.previous) {
            if (credentialCovers(held.token, entity)) {
                return held;
            }
        }
        for (ReplayBinding replay = REPLAY.get(); replay != null; replay = replay.previous()) {
            if (credentialCovers(replay.lease().token, entity)) return replay.lease();
        }
        return null;
    }

    /** The host-position credential of this thread for exactly this actor, else null. */
    private static HostCredential currentHostMatching(Entity entity) {
        for (HostCredential held = HOST.get(); held != null; held = held.previous()) {
            if (credentialCovers(held.token(), entity)) {
                return held;
            }
        }
        return null;
    }

    /** Whether a credential names the object lifecycle of exactly this entity. */
    private static boolean credentialCovers(OwnerToken token, Entity entity) {
        if (token.level() != WriteLevel.OBJECT
            || !(entity.level() instanceof ServerLevel level)) {
            return false;
        }
        String worldId = level.dimension().location().toString();
        long uuidHigh = entity.getUUID().getMostSignificantBits();
        long uuidLow = entity.getUUID().getLeastSignificantBits();
        long generation = EntityObjectGenerations.shared()
            .generationOf(worldId, uuidHigh, uuidLow);
        return token.worldId().equals(worldId)
            && token.domainId().equals(ENTITY_STATE_PREFIX + uuidHigh + ":" + uuidLow + ":"
                + generation);
    }

    /**
     * Admits one native position write before the setter performs it. Ordinary host calls remain
     * inline; an owner unit must hold this exact actor and acquire membership and directory rights.
     */
    public static boolean admitNativeSetPos(Entity entity, double x, double y, double z,
                                            Runnable write) {
        OwnerBodyLease lease = currentMatching(entity);
        if (lease == null) {
            if (CURRENT.get() != null || REPLAY.get() != null
                || io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit.active()) {
                return false;
            }
            if (io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeEntityPhase.enabled()
                && entity.level() instanceof ServerLevel level) {
                String world = level.dimension().location().toString();
                var uuid = entity.getUUID();
                long generation = EntityObjectGenerations.shared().generationOf(world,
                    uuid.getMostSignificantBits(), uuid.getLeastSignificantBits());
                if (generation > 0L) {
                    HostCredential lender = currentHostMatching(entity);
                    if (lender != null) {
                        return LiveEntityAccess.admitNativeSetPos(entity, x, y, z, write,
                            lender.registry(), lender.versions(), lender.token());
                    }
                    var context = KernelModule.instance().ownerContext();
                    String domain = ENTITY_STATE_PREFIX + uuid.getMostSignificantBits() + ":"
                        + uuid.getLeastSignificantBits() + ":" + generation;
                    context.versions().refresh(true);
                    long version = context.versions().grant(world, WriteLevel.OBJECT, domain);
                    long tick = level.getServer().getTickCount();
                    var token = new OwnerToken(world, WriteLevel.OBJECT, domain,
                        context.registry().mintEpoch(), version, tick, tick + 1L,
                        HolderKind.REGISTERED, context.primarySite().siteId(), 0L,
                        context.registry().worldEpochOf(world));
                    if (!context.registry().acquire(token)) return false;
                    HostCredential credential = new HostCredential(context.registry(),
                        context.versions(), token, HOST.get());
                    HOST.set(credential);
                    boolean completed = false;
                    try {
                        boolean admitted = LiveEntityAccess.admitNativeSetPos(entity, x, y, z, write,
                            context.registry(), context.versions(), token);
                        completed = true;
                        return admitted;
                    } finally {
                        if (HOST.get() == credential) {
                            if (credential.previous() != null) {
                                HOST.set(credential.previous());
                            } else {
                                HOST.remove();
                            }
                        }
                        if (completed) {
                            if (!context.registry().release(token)) {
                                throw new IllegalStateException("host position credential was not released");
                            }
                        } else {
                            context.registry().isolate(token);
                        }
                    }
                }
            }
            write.run();
            return true;
        }
        return LiveEntityAccess.admitNativeSetPos(entity, x, y, z, write, lease.registry,
            lease.versions, lease.token);
    }
}