/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.sites;

import io.izzel.arclight.common.prts.kernel.auth.HolderKind;
import io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry;
import io.izzel.arclight.common.prts.kernel.auth.OwnerToken;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.auth.WriteAttempt;
import io.izzel.arclight.common.prts.kernel.auth.WriteAuthority;
import io.izzel.arclight.common.prts.kernel.auth.WriteLedger;
import io.izzel.arclight.common.prts.kernel.auth.WriteLevel;
import io.izzel.arclight.common.prts.kernel.auth.WriteVerdict;
import io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots;
import io.izzel.arclight.common.prts.kernel.codes.RejectCode;
import io.izzel.arclight.common.prts.kernel.codes.WriteDisposition;
import io.izzel.arclight.common.prts.kernel.commit.CommitNamespaces;
import io.izzel.arclight.common.prts.kernel.intent.IntentPayload;
import io.izzel.arclight.common.prts.kernel.intent.IntentQueue;
import io.izzel.arclight.common.prts.kernel.intent.WriteIntent;
import io.izzel.arclight.common.bridge.core.world.level.chunk.LevelChunkSectionBridge;
import io.izzel.arclight.common.prts.support.PrtsWorldWriteTaps;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/** The host thread writing its own world takes the short path: one volatile read, one identity
 * compare and two counter cells, with nothing allocated and no record built. */
public final class WorldWriteGuard implements PrtsWorldWriteTaps.BlockWriteTap, IntentPayload {

    private final WritePathCounters counters;
    private final WriteAuthority authority;
    private final IntentQueue intents;
    private final IntentPayloadDirectory payloads;
    private final WriteLedger ledger;
    private final WorldEpochs epochs = new WorldEpochs();
    private final AtomicLong nextAttemptId = new AtomicLong(1L);
    private final Map<Thread, HolderIdentity> declared = new ConcurrentHashMap<>();
    private final LongAdder undeclaredThreads = new LongAdder();
    private final LongAdder foreignCommits = new LongAdder();
    private final LongAdder staleWorldRefusals = new LongAdder();
    private final ThreadLocal<HolderIdentity> undeclared = ThreadLocal.withInitial(() -> {
        undeclaredThreads.increment();
        return HolderIdentity.unregistered("UNREGISTERED:" + Thread.currentThread().getName() + ":0");
    });

    private volatile boolean active;
    private volatile boolean enforce;
    private volatile boolean routing;
    private volatile Thread serverThread;
    private volatile HolderIdentity serverHolder = HolderIdentity.unregistered("server-thread-unbound");
    private volatile long tickIndex;
    private volatile WriteDecision lastDecision;
    private volatile ArrivalWriteTap arrivalTap;
    private volatile WriteVersionSlots versions = WriteVersionSlots.NOTHING;
    private volatile WriteControlledSlots controlled = WriteControlledSlots.NOTHING;
    private volatile ClaimLandedTap claimLanded;
    /** Reusable per-thread holder avoiding ThreadLocalMap entry churn across block writes. */
    private static final class PendingWrite {
        WriteControlledSlots.Slot claim;
        WriteControlledSlots.WritePosition position;
        RejectCode claimRefusal;
        WriteControlledSlots.SlotKey claimUse;
        ResourceAdmission resource;
    }

    private final ThreadLocal<PendingWrite> pending = ThreadLocal.withInitial(PendingWrite::new);
    /** Admissions whose actual write result is not reported yet: a landing is counted by
     * {@link #completeBlockWrite}, not by the admission that preceded it. */
    private final ThreadLocal<java.util.Deque<PendingLanding>> pendingLandings =
        ThreadLocal.withInitial(java.util.ArrayDeque::new);
    /** Server-thread direct-mapped cache for block-section ownership domains. */
    private static final int SECTION_CACHE_MASK = 1023;
    private final long[] cachedSectionKeys = new long[SECTION_CACHE_MASK + 1];
    private final String[] cachedSectionWorlds = new String[SECTION_CACHE_MASK + 1];
    private final OwnerRegistry.OwnershipDomain[] cachedSectionDomains =
        new OwnerRegistry.OwnershipDomain[SECTION_CACHE_MASK + 1];
    /** The block-section rights this thread holds, refcounted by the live admitted frames on that
     * section. A nested write inside the same section renews the depth instead of installing a
     * second token, so the outer write keeps its right when the inner one completes. */
    private final ThreadLocal<Map<OwnerRegistry.OwnershipDomain, SectionHold>> sectionHolds =
        ThreadLocal.withInitial(HashMap::new);
    private static final class PendingLanding {
        private final WriteControlledSlots.Slot claim;
        private final OwnerToken resource;
        private final OwnerRegistry.OwnershipDomain resourceDomain;
        private final String worldId;
        private final WriteControlledSlots.WritePosition position;
        private final long tickIndex;
        private final boolean countLanding;
        private final boolean sectionMutation;
        private boolean settledByInner;

        private PendingLanding(WriteControlledSlots.Slot claim, OwnerToken resource,
                               OwnerRegistry.OwnershipDomain resourceDomain, String worldId,
                               WriteControlledSlots.WritePosition position, long tickIndex,
                               boolean countLanding, boolean sectionMutation) {
            this.claim = claim;
            this.resource = resource;
            this.resourceDomain = resourceDomain;
            this.worldId = worldId;
            this.position = position;
            this.tickIndex = tickIndex;
            this.countLanding = countLanding;
            this.sectionMutation = sectionMutation;
        }

        WriteControlledSlots.Slot claim() {
            return claim;
        }

        OwnerToken resource() {
            return resource;
        }

        OwnerRegistry.OwnershipDomain resourceDomain() {
            return resourceDomain;
        }

        String worldId() {
            return worldId;
        }

        WriteControlledSlots.WritePosition position() {
            return position;
        }

        long tickIndex() {
            return tickIndex;
        }

        boolean countLanding() {
            return countLanding;
        }

        boolean sectionMutation() {
            return sectionMutation;
        }

        /** The nested chunk mutation of the same coordinate and token counts the single landing. */
        void settleByInner() {
            settledByInner = true;
        }

        boolean settledByInner() {
            return settledByInner;
        }
    }
    private record ResourceAdmission(OwnerToken token, OwnerRegistry.OwnershipDomain domain,
                                     RejectCode refusal, String worldId,
                                     WriteControlledSlots.WritePosition position, boolean reentrant,
                                     boolean claimOwned, boolean sectionMutation, Object levelRef) {
    }
    /** One live section reading: object identity and real revision, source-only, maybe saturated. */
    record SectionSnapshot(Object sectionRef, long revision) {

        boolean revisionUsable() {
            return sectionRef != null && revision != Long.MAX_VALUE
                && revision != NO_SECTION_REVISION;
        }
    }
    /** Reads one section; the default is the live level and a test may name another. */
    interface SectionSource {

        SectionSnapshot read(Object levelRef, int x, int y, int z);
    }
    /** One thread's right on one block section plus the mutable witness, kept apart from the token's
     * authorization generation; a Level frame stays unbound until the chunk entry binds it. */
    private static final class SectionHold {
        private final OwnerToken token;
        private final OwnerRegistry.OwnershipDomain domain;
        private final long worldEpoch;
        private boolean bound;
        private Object sectionRef;
        private boolean revisionUsable;
        private long expectedRevision = NO_SECTION_REVISION;
        private int depth = 1;

        private SectionHold(OwnerToken token, OwnerRegistry.OwnershipDomain domain,
                            SectionSnapshot required, long worldEpoch) {
            this.token = token;
            this.domain = domain;
            this.worldEpoch = worldEpoch;
            if (required != null && required.revisionUsable()) {
                bind(required);
            }
        }

        private void bind(SectionSnapshot witness) {
            this.bound = true;
            this.sectionRef = witness.sectionRef();
            this.revisionUsable = witness.revisionUsable();
            this.expectedRevision = witness.revision();
        }

        /** Version-requiring chunk entry: an unreadable or saturated reading is refused, never
         * degraded. Only a Level frame before chunk load may stay unbound. */
        private RejectCode bindRequiredOrCheck(SectionSnapshot now) {
            if (!bound) {
                if (now == null || !now.revisionUsable()) {
                    return RejectCode.VERSION_MISMATCH;
                }
                bind(now);
                return null;
            }
            return check(now);
        }

        /** Requires the exact section object and confirmed revision; a larger admission read is
         * never accepted in its place. */
        private RejectCode check(SectionSnapshot now) {
            if (!bound) {
                return null;
            }
            if (now == null || now.sectionRef() == null || now.sectionRef() != sectionRef) {
                return RejectCode.VERSION_MISMATCH;
            }
            if (revisionUsable && (!now.revisionUsable() || now.revision() != expectedRevision)) {
                return RejectCode.VERSION_MISMATCH;
            }
            return null;
        }

        /** Advances by one corroborated replacement only: the live counter must name the held
         * revision or the next, so an unknown bypass delta is never adopted. False when unconfirmed. */
        private boolean advance(SectionSnapshot completed) {
            if (!bound || !revisionUsable) {
                return true;
            }
            if (!confirmed(completed)) {
                return false;
            }
            long next = completed.revision();
            if (next == expectedRevision) {
                return true;
            }
            if (next == expectedRevision + 1L) {
                expectedRevision = next;
                return true;
            }
            return false;
        }

        /** Whether a reported no-change still reads as the held revision; a move is not a no-effect. */
        private boolean stillUnchanged(SectionSnapshot now) {
            if (!bound) {
                return true;
            }
            return confirmed(now) && now.revision() == expectedRevision;
        }

        private boolean confirmed(SectionSnapshot now) {
            return now != null && now.sectionRef() != null && now.sectionRef() == sectionRef
                && now.revisionUsable();
        }
    }
    /** The test provider of live section readings; null reads the live level. */
    private volatile SectionSource sectionSource;
    /** The name of the block-section resource one coordinate belongs to: the game's own section
     * packing, never a write-path key. A block write of one coordinate touches the block contents of
     * exactly one 16-cube, and a neighbour update it triggers is its own write on its own section.
     * Package-private: it is an internal resource identity, not a readout key or a public seam. */
    static final String BLOCK_SECTION_PREFIX = "block-section:";
    /** A section reading that carries no usable revision: absent, unreadable or saturated. */
    private static final long NO_SECTION_REVISION = Long.MIN_VALUE;
    private final LongAdder claimedWrites = new LongAdder();
    private final LongAdder landedWrites = new LongAdder();
    private final LongAdder unlandedWrites = new LongAdder();
    private final LongAdder ownedWrites = new LongAdder();
    private final LongAdder releasedSections = new LongAdder();
    private final LongAdder isolatedSections = new LongAdder();
    private final LongAdder resourceRefusals = new LongAdder();
    private final LongAdder resourceReleaseFailures = new LongAdder();
    private volatile OwnerRegistry owners;

    /** Creates the guard. */
    public WorldWriteGuard(WritePathCounters counters, WriteAuthority authority, IntentQueue intents,
                           IntentPayloadDirectory payloads, WriteLedger ledger) {
        this.counters = counters;
        this.authority = authority;
        this.intents = intents;
        this.payloads = payloads;
        this.ledger = ledger;
    }

    /** Remembers the arrival face the write attempts are counted into; none unless one is armed.
     * It is one volatile read on the short path and nothing else while no window is declared. */
    public void arrivalWriteTap(ArrivalWriteTap tap) {
        this.arrivalTap = tap;
    }

    /** Names the version slots the judged path asks for the version a write has to name. Nothing
     * is asked while no source is wired in, and a slot that was never granted answers the absence. */
    public void versionSlots(WriteVersionSlots slots) {
        this.versions = slots == null ? WriteVersionSlots.NOTHING : slots;
    }

    /** Names the claim table the short path asks which writes a declared slot covers. While no
     * table is wired in, no write is covered and every write keeps the path it had. */
    public void controlledSlots(WriteControlledSlots slots) {
        this.controlled = slots == null ? WriteControlledSlots.NOTHING : slots;
    }

    /** Names the registry an uncovered host block write acquires its block-section right from.
     * Nothing is acquired while no registry is wired in, so the host path keeps its old shape. */
    public void ownerRegistry(OwnerRegistry registry) {
        this.owners = registry;
    }

    /** Names the test provider of live section readings. Package-private internal helper, not a
     * public seam: production reads the real section from the live level. */
    void sectionSource(SectionSource source) {
        this.sectionSource = source;
    }

    /** The identity one claimed write landed with: the seat the claim named, the block position the
     * caller handed to the fast question and the tick the write landed on. The row a settlement
     * publishes is built from this alone, so a write whose caller named no position has none. */
    public record LandedRow(String worldId, String domainId, String nodeKey, long planSequence,
                            int position, long expectedVersion, long worldEpoch, long tickIndex,
                            int x, int y, int z) {

        private static final String[] COLUMNS = {"world=", "domain=", "node=", "plan=", "seat=",
            "version=", "epoch=", "tick=", "cell=", "task=", "pos=", "source="};

        /** The one text this write is named by: the columns that identify the landing, never a fold
         * of them. The cell and the task ordinal come from the window the write was attributed to. */
        public String text(long cell, long taskOrdinal) {
            return "write world=" + worldId + " domain=" + domainId + " node=" + nodeKey
                + " plan=" + planSequence + " seat=" + position + " version=" + expectedVersion
                + " epoch=" + worldEpoch + " tick=" + tickIndex + " cell=" + cell
                + " task=" + taskOrdinal + " pos=" + x + "," + y + "," + z + " source=judged-claim";
        }

        /** Whether one row text is a row identity of this write path: the fixed opening and every
         * column it names, each with a value. A digest, a summary or an empty row is not one. */
        public static boolean rowIdentity(String text) {
            if (text == null || !text.startsWith("write ")) {
                return false;
            }
            for (String column : COLUMNS) {
                int at = text.indexOf(" " + column);
                if (at < 0) {
                    return false;
                }
                int value = at + 1 + column.length();
                if (value >= text.length() || text.charAt(value) == ' ') {
                    return false;
                }
            }
            return text.endsWith("source=judged-claim");
        }
    }

    /** One write a claim captured and the judged path took: it landed in the world, and the batch
     * it belongs to is what a commit log orders. Only a write that proceeded is reported, and the
     * row identity is null when the caller named no position for the write. */
    public interface ClaimLandedTap {

        void landed(WriteControlledSlots.Slot claim, String worldId, long tickIndex, LandedRow row);
    }

    /** Names the entry a landed claim is reported to. A null tap keeps the write path as it was. */
    public void claimLandedTap(ClaimLandedTap tap) {
        this.claimLanded = tap;
    }

    /** Whether the calling thread is the one the short path judges writes on. A claim is only seated
     * for that thread, because a write of any other thread never reaches the claim table. */
    public boolean onServerThread() {
        return Thread.currentThread() == serverThread;
    }

    /** The per tick write face: one call per write attempt, from the thread about to write. */
    public interface ArrivalWriteTap {

        /** One attempt on the short path, addressed by the level it was made against. */
        void writeAtLevel(Object levelRef);

        /** One attempt on the judged path, which already carries the world id. */
        void writeAtWorld(String worldId);
    }

    /** Routing is read here on its own: a routed write is frozen into the intent channel whether
     * or not the segment is walking, so the two switches answer different questions - which writes
     * are deferred, and when a deferred write lands. */
    public void refresh(boolean active, boolean enforce, boolean routeIntents, long tickIndex) {
        // A write that reached the judged path and never returned leaves its captured use behind;
        // the tick boundary is the point after which such a use can no longer belong to a live write.
        closePendingUse();
        PendingWrite pw = pending.get();
        pw.claim = null;
        pw.position = null;
        pw.claimRefusal = null;
        pw.resource = null;
        drainLeakedSections();
        this.active = active;
        this.enforce = enforce;
        this.routing = routeIntents;
        this.tickIndex = tickIndex;
    }

    /** Records the worlds the platform reports as live, so a deferred write can be checked against
     * the world it was frozen for. */
    public void noteLiveWorlds(List<String> worldIds) {
        epochs.observe(worldIds);
    }

    public WorldEpochs worldEpochs() {
        return epochs;
    }

    public boolean active() {
        return active;
    }

    public boolean enforcing() {
        return enforce;
    }

    public boolean routing() {
        return routing;
    }

    /** Names the thread the host ticks the server on. */
    public void bindServerThread(Thread thread, String siteId) {
        this.serverHolder = HolderIdentity.registered(siteId);
        this.serverThread = thread;
    }

    public boolean serverThreadBound() {
        return serverThread != null;
    }

    /** The registered site the server thread was bound as: the owner of the commit chain is read
     * here by the identity it was bound with, never by the name of a thread. */
    public String serverSiteId() {
        return serverThread == null ? "" : serverHolder.siteId();
    }

    /** The thread id of the bound server thread, derived on every read from the same reference the
     * judged path compares against, so no stored number can drift from it. While nothing is bound
     * the sentinel of an unbound thread is answered, and it is never read as a thread id. */
    public long serverThreadId() {
        Thread bound = serverThread;
        return bound == null ? CommitNamespaces.NO_THREAD : bound.threadId();
    }

    /** Declares a thread as a registered site. */
    public void registerHolder(Thread thread, HolderKind kind, String siteId) {
        declared.put(thread, new HolderIdentity(kind, siteId));
    }

    /** Forgets every declared thread. */
    public void clearDeclaredHolders() {
        declared.clear();
    }

    @Override
    public int classifyBlockWrite(Object levelRef) {
        return classifyBlockWrite(levelRef, WriteControlledSlots.WritePosition.NONE);
    }

    @Override
    public int classifyBlockWrite(Object levelRef, int x, int y, int z) {
        return classifyBlockWrite(levelRef, WriteControlledSlots.WritePosition.at(x, y, z));
    }

    @Override
    public int classifySectionMutation(Object levelRef, int x, int y, int z) {
        if (!active && !rightsActive()) {
            return PASS;
        }
        if (Thread.currentThread() != serverThread && OwnerUnitPermit.allowsBlockWrite(levelRef)) {
            return PASS;
        }
        if (Thread.currentThread() != serverThread || !serverHolder.registered()) {
            return JUDGE;
        }
        WriteControlledSlots.WritePosition position = WriteControlledSlots.WritePosition.at(x, y, z);
        // A claim covering this exact coordinate is owned by the Level frame, so this frame never
        // re-judges it. It still takes the block-section read/write right: a claim is a different
        // resource identity, and skipping the section right here would let readers see the mutation.
        boolean claimOwned = claimedByAnOpenFrame(levelRef, position);
        ResourceAdmission admission = acquireBlockSection(levelRef, position, claimOwned, true);
        if (admission == null) {
            return PASS;
        }
        pending.get().resource = admission;
        return JUDGE;
    }

    private int classifyBlockWrite(Object levelRef, WriteControlledSlots.WritePosition position) {
        if (!active && !rightsActive()) {
            return PASS;
        }
        if (Thread.currentThread() != serverThread && OwnerUnitPermit.allowsBlockWrite(levelRef)) {
            counters.noteAttempt(WritePath.BLOCK_WRITE, ThreadOrigin.WORKER, HolderKind.KERNEL);
            counters.noteVerdict(WritePath.BLOCK_WRITE, ThreadOrigin.WORKER, HolderKind.KERNEL,
                WriteDisposition.GRANT);
            ArrivalWriteTap arrival = arrivalTap;
            if (arrival != null) {
                arrival.writeAtLevel(levelRef);
            }
            return PASS;
        }
        if (Thread.currentThread() == serverThread && serverHolder.registered()) {
            // A write a declared slot covers does not take the short path: it is handed to the judged
            // path below, which is where a claim is decided and where a refused claim is refused. A
            // write no slot covers is not a domain write and keeps the short path unchanged.
            //
            // The judged path takes the position when a write can name one; a write that cannot keeps
            // the three argument call it had, so its answer is the one it already was.
            WriteControlledSlots.Decision decision = position.readable()
                ? controlled.judge(levelRef, WritePath.BLOCK_WRITE.key(), position, tickIndex)
                : controlled.judge(levelRef, WritePath.BLOCK_WRITE.key(), tickIndex);
            if (decision.verdict() != WriteControlledSlots.Verdict.DEFAULT_PATH) {
                // A captured claim is handed to the judged path on this thread, so the attempt that
                // follows is built from the claim and not from the write path it arrived on. A claim
                // that was refused is handed over as a refusal: the write it covered may not fall
                // back to the default path.
                PendingWrite pw = pending.get();
                pw.claim = null;
                pw.position = null;
                pw.claimRefusal = null;
                closePendingUse();
                if (decision.verdict() == WriteControlledSlots.Verdict.CAPTURED) {
                    WriteControlledSlots.Slot claim = controlled.lastCoveredSlot();
                    pw.claim = claim;
                    pw.position = position;
                    claimedWrites.increment();
                    if (claim != null) {
                        controlled.beginUse(claim.key());
                        pw.claimUse = claim.key();
                    }
                } else {
                    pw.claimRefusal = refusalCode(controlled.lastRefusal());
                }
                return JUDGE;
            }
            if (shouldOwnBlockSection(position)) {
                // No declared slot covers this host write, so it is an owner write of the actual
                // block-section it lands in: the right is acquired before the first effect and the
                // judged path that follows reports the real result. A bounded, coordinate-scoped
                // acquisition, never one world-wide block lock.
                ResourceAdmission admission = acquireBlockSection(levelRef, position, false, false);
                if (admission != null) {
                    pending.get().resource = admission;
                    return JUDGE;
                }
            }
            counters.noteAttempt(WritePath.BLOCK_WRITE, ThreadOrigin.MAIN, serverHolder.kind());
            counters.noteVerdict(WritePath.BLOCK_WRITE, ThreadOrigin.MAIN, serverHolder.kind(),
                WriteDisposition.GRANT);
            ArrivalWriteTap arrival = arrivalTap;
            if (arrival != null) {
                arrival.writeAtLevel(levelRef);
            }
            return PASS;
        }
        return JUDGE;
    }

    @Override
    public boolean admitBlockWrite(Object levelRef, String worldId,
                                   PrtsWorldWriteTaps.DeferredWrite deferred) {
        return admitBlockWriteLazy(levelRef, worldId, deferred == null ? null : () -> deferred);
    }

    @Override
    public boolean admitBlockWriteLazy(Object levelRef, String worldId,
                                       Supplier<PrtsWorldWriteTaps.DeferredWrite> deferredSupplier) {
        if (!active && !rightsActive()) {
            return true;
        }
        if (Thread.currentThread() != serverThread && OwnerUnitPermit.allowsBlockWrite(levelRef)) {
            counters.noteAttempt(WritePath.BLOCK_WRITE, ThreadOrigin.WORKER, HolderKind.KERNEL);
            counters.noteVerdict(WritePath.BLOCK_WRITE, ThreadOrigin.WORKER, HolderKind.KERNEL,
                WriteDisposition.GRANT);
            return true;
        }
        PendingWrite pw = pending.get();
        WriteControlledSlots.SlotKey useKey = pw.claimUse;
        pw.claimUse = null;
        RejectCode claimRefusal = pw.claimRefusal;
        pw.claimRefusal = null;
        try {
            return admitJudged(levelRef, worldId, deferredSupplier, claimRefusal);
        } finally {
            if (useKey != null) {
                controlled.endUse(useKey);
            }
        }
    }

    private boolean admitJudged(Object levelRef, String worldId,
                                Supplier<PrtsWorldWriteTaps.DeferredWrite> deferredSupplier,
                                RejectCode claimRefusal) {
        Thread thread = Thread.currentThread();
        ThreadOrigin origin = thread == serverThread ? ThreadOrigin.MAIN : ThreadOrigin.WORKER;
        HolderIdentity holder = holderOf(thread);
        WritePath path = WritePath.BLOCK_WRITE;
        PendingWrite pw = pending.get();
        ResourceAdmission resource = pw.resource;
        if (resource != null) {
            pw.resource = null;
            return admitBlockSection(resource, origin, holder);
        }
        WriteControlledSlots.Slot claim = pw.claim;
        if (claim != null && claim.levelRef() != levelRef) {
            claim = null;
        }
        pw.claim = null;
        WriteControlledSlots.WritePosition position = pw.position;
        pw.position = null;
        counters.noteAttempt(path, origin, holder.kind());
        ArrivalWriteTap arrival = arrivalTap;
        if (arrival != null) {
            arrival.writeAtWorld(worldId);
        }
        WriteDisposition disposition;
        RejectCode code = null;
        boolean handedOver = false;
        boolean lifecycleDenied = false;
        if (claimRefusal != null) {
            // The claim face already refused the write this attempt would have covered.
            disposition = WriteDisposition.DENY;
            code = claimRefusal;
        } else if (!holder.registered()) {
            if (enforce) {
                disposition = WriteDisposition.DENY;
                code = RejectCode.WRITE_DENIED_NOT_OWNER;
            } else if (routing && deferredSupplier != null) {
                PrtsWorldWriteTaps.DeferredWrite deferred = deferredSupplier.get();
                if (intents.worldClosed(worldId)) {
                    // A closed world may not take a new intent, so the write is refused here
                    // instead of being handed over and refused later at the queue.
                    disposition = WriteDisposition.DENY;
                    code = RejectCode.WORLD_LIFECYCLE_DENIED;
                    lifecycleDenied = true;
                } else if (deferred != null) {
                    disposition = WriteDisposition.INTENT;
                    code = handOver(path, origin, holder, worldId, deferred);
                    handedOver = code == null;
                    if (!handedOver) {
                        disposition = WriteDisposition.DENY;
                        lifecycleDenied = code == RejectCode.WORLD_LIFECYCLE_DENIED;
                    }
                } else {
                    disposition = WriteDisposition.INTENT;
                    code = RejectCode.WRITE_DENIED_NOT_OWNER;
                }
            } else {
                disposition = WriteDisposition.INTENT;
                code = RejectCode.WRITE_DENIED_NOT_OWNER;
            }
        } else {
            WriteVerdict verdict;
            try {
                verdict = authority.authorize(claim == null
                    ? attemptOf(path, origin, holder, worldId)
                    : claimAttemptOf(path, claim, worldId));
            } catch (Throwable thrown) {
                // The decision point left the attempt without a verdict; the pair has to say so.
                counters.noteUnjudged(path, origin, holder.kind());
                throw thrown;
            }
            disposition = verdict.disposition();
            code = verdict.code();
        }
        counters.noteVerdict(path, origin, holder.kind(), disposition);
        if (code != null) {
            ledger.noteCode(code);
        }
        HolderKind decidedHolder = claim == null ? holder.kind() : claim.holderKind();
        String decidedSite = claim == null ? holder.siteId() : claim.holderSiteId();
        if (claim != null && !handedOver && disposition == WriteDisposition.GRANT) {
            // Admission only: the landing is counted when the real call reports what it did, so a
            // capture that writes nothing and a failed call are not read as a published write.
            pendingLandings.get().push(new PendingLanding(claim, null, null, worldId, position,
                tickIndex, true, false));
        }
        lastDecision = new WriteDecision(path, origin, decidedHolder, disposition, code, decidedSite,
            thread.getName(), worldId, tickIndex);
        boolean rights = rightsActive();
        boolean blocked = handedOver
            || lifecycleDenied
            || claimRefusal != null
            || (disposition == WriteDisposition.DENY && (enforce || rights))
            || (rights && disposition == WriteDisposition.INTENT);
        return !blocked;
    }

    @Override
    public void completeBlockWrite(Object levelRef, int x, int y, int z, Object stateAfter,
                                   boolean applied) {
        java.util.Deque<PendingLanding> pending = pendingLandings.get();
        // This call owns the frame at the top; it is finalized in the finally whether the report
        // succeeds or throws, so no frame is ever left for another call's abort to consume.
        PendingLanding landing = pending.peek();
        if (landing == null) {
            return;
        }
        try {
            if (landing.resource() != null) {
                // A block-section write: released here and nowhere earlier. It is not a landing when
                // the same-coordinate nested frame or the enclosing claim already owns that landing.
                boolean counted = landing.countLanding() && !landing.settledByInner();
                // Every section-resource frame confirms its completion against the live section: a
                // chunk frame adopts only a corroborated one-state move (and a no-change must still
                // read as the held revision), while a Level frame only requires the witness to still
                // match. A lost credential, a moved incarnation or an unknown delta is an unknown
                // effect, so the right is retained rather than released as if the frame were clean.
                boolean clean = confirmSectionCompletion(landing.resourceDomain(), levelRef,
                    landing.position(), applied, landing.sectionMutation());
                releaseSection(landing.resourceDomain(), !clean);
                if (!clean) {
                    // PARTIAL: the effect is unknown. The right is retained/isolated and the frame is
                    // surfaced with the existing wiring exception, so the native return value is not
                    // read as a published success and an enclosing frame cannot publish or re-run a
                    // prefix whose extent is unconfirmed.
                    throw new IllegalStateException(
                        "a block-section mutation result could not be confirmed");
                }
                if (!counted) {
                    return;
                }
                if (applied) {
                    landedWrites.increment();
                } else {
                    unlandedWrites.increment();
                }
                return;
            }
            if (!applied) {
                unlandedWrites.increment();
                return;
            }
            WriteControlledSlots.Slot claim = landing.claim();
            if (claim == null || claim.levelRef() != levelRef) {
                unlandedWrites.increment();
                return;
            }
            ClaimLandedTap tap = claimLanded;
            if (tap != null) {
                // A throwing callback is counted as not published and its failure is surfaced.
                tap.landed(claim, landing.worldId(), landing.tickIndex(),
                    rowOf(claim, landing.worldId(), landing.position()));
            }
            landedWrites.increment();
        } finally {
            pending.poll();
        }
    }

    @Override
    public void abortBlockWrite(Object levelRef) {
        abortBlockWrite(levelRef, null);
    }

    @Override
    public void abortBlockWrite(Object levelRef, Throwable cause) {
        java.util.Deque<PendingLanding> pending = pendingLandings.get();
        PendingLanding landing = pending.peek();
        if (landing == null) {
            return;
        }
        try {
            if (landing.resource() != null) {
                if (PrtsWorldWriteTaps.isControlledSignal(cause)) {
                    boolean clean = confirmSectionCompletion(landing.resourceDomain(), levelRef,
                        landing.position(), false, landing.sectionMutation());
                    releaseSection(landing.resourceDomain(), !clean);
                    if (clean) {
                        unlandedWrites.increment();
                    }
                    return;
                }
                // The native body left by an exception: its effect is unknown, so the section right
                // is isolated and retained instead of released as if nothing had been written.
                releaseSection(landing.resourceDomain(), true);
                return;
            }
            unlandedWrites.increment();
        } finally {
            pending.poll();
        }
    }

    @Override
    public void noteDirectSectionMutation(Object sectionRef, long newRevision) {
        if (sectionRef == null || newRevision == Long.MAX_VALUE || newRevision == NO_SECTION_REVISION) {
            return;
        }
        Map<OwnerRegistry.OwnershipDomain, SectionHold> holds = sectionHolds.get();
        if (holds.isEmpty()) {
            return;
        }
        PendingLanding top = pendingLandings.get().peek();
        if (top != null && top.sectionMutation()) {
            // An active section-mutation frame validates its own +1 delta in completeBlockWrite.
            return;
        }
        OwnerRegistry registry = owners;
        if (registry == null) {
            return;
        }
        for (SectionHold hold : holds.values()) {
            if (hold.bound && hold.revisionUsable && hold.sectionRef == sectionRef
                && hold.expectedRevision + 1L == newRevision) {
                String world = hold.domain.worldId();
                if (!registry.isIsolated(world, hold.domain.domainId())
                    && checkIncarnation(world, hold.worldEpoch) == null
                    && hold.token.equals(registry.lookup(world, WriteLevel.SECTION, hold.domain.domainId()).orElse(null))) {
                    hold.expectedRevision = newRevision;
                }
                return;
            }
        }
    }

    @Override
    public Outcome apply(WriteIntent intent) {
        Thread thread = Thread.currentThread();
        ThreadOrigin origin = thread == serverThread ? ThreadOrigin.MAIN : ThreadOrigin.WORKER;
        counters.noteAttempt(WritePath.KERNEL_COMMIT, origin, HolderKind.KERNEL);
        Outcome outcome;
        Thread owner = serverThread;
        if (owner != null && thread != owner) {
            foreignCommits.increment();
            outcome = Outcome.retryable(RejectCode.WRITE_DENIED_NOT_OWNER);
        } else if (intent.worldEpoch() <= 0L
            || epochs.epochOf(intent.dstWorldId()) != intent.worldEpoch()) {
            // The refusal happens before the payload is entered, so the channel may release the
            // handle once; releasing it here as well would be a second release.
            staleWorldRefusals.increment();
            outcome = Outcome.rejected(RejectCode.WORLD_LIFECYCLE_DENIED);
        } else {
            outcome = payloads.apply(intent);
        }
        RejectCode code = outcome.code();
        counters.noteVerdict(WritePath.KERNEL_COMMIT, origin, HolderKind.KERNEL,
            code == null ? WriteDisposition.GRANT : WriteDisposition.DENY);
        if (code != null) {
            ledger.noteCode(code);
        }
        lastDecision = new WriteDecision(WritePath.KERNEL_COMMIT, origin, HolderKind.KERNEL,
            code == null ? WriteDisposition.GRANT : WriteDisposition.DENY, code, intent.siteId(),
            thread.getName(), intent.dstWorldId(), tickIndex);
        return outcome;
    }

    @Override
    public void release(WriteIntent intent) {
        payloads.release(intent);
    }

    public WritePathCounters counters() {
        return counters;
    }

    public IntentPayloadDirectory payloads() {
        return payloads;
    }

    public WriteDecision lastDecision() {
        return lastDecision;
    }

    public long undeclaredThreads() {
        return undeclaredThreads.sum();
    }

    public int declaredHolders() {
        return declared.size();
    }

    public long foreignCommits() {
        return foreignCommits.sum();
    }

    /** The writes a claim captured and the short path handed to the judged path. */
    public long claimedWrites() {
        return claimedWrites.sum();
    }

    /** The captured writes the judged path let through, so they landed in the world. */
    /** Writes the real call reported as applied, counted after the call and not at admission. */
    public long landedWrites() {
        return landedWrites.sum();
    }

    /** Admitted writes whose real call reported no world change. */
    public long unlandedWrites() {
        return unlandedWrites.sum();
    }

    /** Uncovered host writes that took the real block-section right before their first effect. */
    public long ownedWrites() {
        return ownedWrites.sum();
    }

    /** Block-section rights released after the real call returned. */
    public long releasedSections() {
        return releasedSections.sum();
    }

    /** Block-section rights isolated and retained because the native body left by an exception. */
    public long isolatedSections() {
        return isolatedSections.sum();
    }

    /** Block-section acquisitions refused because another holder or a reader still held the section. */
    public long resourceRefusals() {
        return resourceRefusals.sum();
    }

    /** Releases that could not name the exact live credential: a real anomaly a reader must see. */
    public long resourceReleaseFailures() {
        return resourceReleaseFailures.sum();
    }

    /** The block-section rights this thread still holds; zero at rest. */
    public int heldSections() {
        return sectionHolds.get().size();
    }

    public long staleWorldRefusals() {
        return staleWorldRefusals.sum();
    }

    /** Clears the live counters. */
    public void resetReadings() {
        counters.reset();
        nextAttemptId.set(1L);
        lastDecision = null;
        PendingWrite pw = pending.get();
        pw.claim = null;
        pw.position = null;
        pw.claimRefusal = null;
        pw.resource = null;
        drainLeakedSections();
        closePendingUse();
        claimedWrites.reset();
        landedWrites.reset();
        unlandedWrites.reset();
        ownedWrites.reset();
        releasedSections.reset();
        isolatedSections.reset();
        resourceRefusals.reset();
        resourceReleaseFailures.reset();
    }

    // Whether either existing write-right switch is on: under active rights the guard judges the
    // host thread too and a denial or an intent may not let the original write through.
    private boolean rightsActive() {
        return versions.enabled() || controlled.enabled();
    }

    private void closePendingUse() {
        PendingWrite pw = pending.get();
        WriteControlledSlots.SlotKey key = pw.claimUse;
        pw.claimUse = null;
        if (key != null) {
            controlled.endUse(key);
        }
    }

    /** Whether an uncovered active host write names a position and has a registry to own it from. */
    private boolean shouldOwnBlockSection(WriteControlledSlots.WritePosition position) {
        return active && owners != null && position.readable();
    }

    /** Acquires one coordinate's block-section right pre-effect; a nested same-section frame renews
     * by depth, and another holder's right is refused into a no-write admission. */
    private ResourceAdmission acquireBlockSection(Object levelRef,
                                                  WriteControlledSlots.WritePosition position,
                                                  boolean claimOwned, boolean sectionMutation) {
        String world = controlled.worldOf(levelRef);
        if (world == null || world.isEmpty()) {
            return null;
        }
        OwnerRegistry.OwnershipDomain domain = blockSection(world, position);
        OwnerRegistry registry = owners;
        if (registry == null) {
            return null;
        }
        long worldEpoch = epochs.epochOf(world);
        Map<OwnerRegistry.OwnershipDomain, SectionHold> holds = sectionHolds.get();
        SectionHold held = holds.get(domain);
        if (held != null) {
            // A reentrant frame is valid only while the registry still holds that exact generation.
            OwnerToken live = registry.lookup(world, WriteLevel.SECTION, domain.domainId())
                .orElse(null);
            if (!held.token.equals(live)) {
                resourceRefusals.increment();
                return refusedSection(domain, RejectCode.WRITE_DENIED_NOT_OWNER, world, position,
                    claimOwned, sectionMutation, levelRef);
            }
            if (registry.isIsolated(world, domain.domainId())) {
                resourceRefusals.increment();
                return refusedSection(domain, RejectCode.VERSION_MISMATCH, world, position,
                    claimOwned, sectionMutation, levelRef);
            }
            // The chunk entry binds the actual section; from then on the exact object and revision
            // are required. A Level frame that only took permission still checks the incarnation.
            RejectCode stale = checkIncarnation(world, held.worldEpoch);
            if (stale == null && sectionMutation) {
                stale = held.bindRequiredOrCheck(sectionSnapshot(levelRef, position));
            }
            if (stale != null) {
                resourceRefusals.increment();
                return refusedSection(domain, stale, world, position, claimOwned, sectionMutation,
                    levelRef);
            }
            held.depth++;
            return new ResourceAdmission(held.token, domain, null, world, position, true, claimOwned,
                sectionMutation, levelRef);
        }
        if (registry.isIsolated(world, domain.domainId())) {
            // An earlier abort left this section's effect unknown: no new frame may write it.
            resourceRefusals.increment();
            return refusedSection(domain, RejectCode.VERSION_MISMATCH, world, position, claimOwned,
                sectionMutation, levelRef);
        }
        RejectCode incarnation = checkIncarnation(world, worldEpoch);
        if (incarnation != null) {
            resourceRefusals.increment();
            return refusedSection(domain, incarnation, world, position, claimOwned, sectionMutation,
                levelRef);
        }
        // The chunk entry carries an actual section, so an unusable reading is refused, not degraded.
        SectionSnapshot required = null;
        if (sectionMutation) {
            required = sectionSnapshot(levelRef, position);
            if (required == null || !required.revisionUsable()) {
                resourceRefusals.increment();
                return refusedSection(domain, RejectCode.VERSION_MISMATCH, world, position,
                    claimOwned, sectionMutation, levelRef);
            }
        }
        // The token carries authorization and incarnation, never the mutable revision, so a prefix
        // advance never rewrites it and the release names the exact credential acquired.
        long expireTick = tickIndex <= 0L ? 0L : tickIndex + 1L;
        OwnerToken token = new OwnerToken(world, WriteLevel.SECTION, domain.domainId(),
            registry.mintEpoch(), WriteVersionSlots.NOT_CARRIED, tickIndex, expireTick,
            HolderKind.REGISTERED, serverHolder.siteId(), 0L, worldEpoch);
        // Pinned so a tick/expiry/lifecycle sweep cannot retire it while the call is on the stack.
        if (registry.acquirePinned(token)) {
            SectionHold hold = new SectionHold(token, domain, required, worldEpoch);
            if (sectionMutation) {
                // Re-read after the right is installed and before the first effect: the state must be
                // the one the pre-read named. A moved revision or a replaced section is refused and
                // the acquired right is released exactly, never left as a leaked depth.
                SectionSnapshot after = sectionSnapshot(levelRef, position);
                RejectCode stale = hold.bindRequiredOrCheck(after);
                if (stale == null && checkIncarnation(world, worldEpoch) != null) {
                    stale = RejectCode.WORLD_LIFECYCLE_DENIED;
                }
                if (stale != null) {
                    if (!registry.release(token)) {
                        resourceReleaseFailures.increment();
                        throw new IllegalStateException(
                            "a block-section right could not be released after a stale acquisition");
                    }
                    resourceRefusals.increment();
                    return refusedSection(domain, stale, world, position, claimOwned, sectionMutation,
                        levelRef);
                }
            }
            holds.put(domain, hold);
            return new ResourceAdmission(token, domain, null, world, position, false, claimOwned,
                sectionMutation, levelRef);
        }
        resourceRefusals.increment();
        return refusedSection(domain, RejectCode.WRITE_DENIED_NOT_OWNER, world, position, claimOwned,
            sectionMutation, levelRef);
    }

    private static ResourceAdmission refusedSection(OwnerRegistry.OwnershipDomain domain,
                                                    RejectCode code, String world,
                                                    WriteControlledSlots.WritePosition position,
                                                    boolean claimOwned, boolean sectionMutation,
                                                    Object levelRef) {
        return new ResourceAdmission(null, domain, code, world, position, false, claimOwned,
            sectionMutation, levelRef);
    }

    /** The two incarnation sources must agree and name the held epoch; a live disagreement is
     * refused, never resolved by preferring one. An untracked registry (zero) is not a conflict. */
    private RejectCode checkIncarnation(String world, long heldEpoch) {
        long epochSource = epochs.epochOf(world);
        OwnerRegistry registry = owners;
        long registryEpoch = registry == null ? 0L : registry.worldEpochOf(world);
        if (epochSource > 0L && registryEpoch > 0L && epochSource != registryEpoch) {
            return RejectCode.WORLD_LIFECYCLE_DENIED;
        }
        if (heldEpoch > 0L) {
            if (epochSource != heldEpoch) {
                return RejectCode.WORLD_LIFECYCLE_DENIED;
            }
            if (registryEpoch > 0L && registryEpoch != heldEpoch) {
                return RejectCode.WORLD_LIFECYCLE_DENIED;
            }
        }
        return null;
    }

    /** Re-reads the live section before an admission acts; an unbound Level hold passes. */
    private RejectCode recheckHeldSection(ResourceAdmission resource) {
        SectionHold hold = sectionHolds.get().get(resource.domain());
        if (hold == null) {
            return RejectCode.WRITE_DENIED_NOT_OWNER;
        }
        RejectCode epoch = checkIncarnation(resource.worldId(), hold.worldEpoch);
        if (epoch != null || !hold.bound) {
            return epoch;
        }
        return hold.check(sectionSnapshot(resource.levelRef(), resource.position()));
    }

    /** Confirms one completion against the live section; a lost credential or incarnation, an
     * unconfirmed delta or a hidden change is false (fail closed), never a clean success. */
    private boolean confirmSectionCompletion(OwnerRegistry.OwnershipDomain domain, Object levelRef,
                                             WriteControlledSlots.WritePosition position,
                                             boolean applied, boolean sectionMutation) {
        SectionHold hold = sectionHolds.get().get(domain);
        if (hold == null || checkIncarnation(domain.worldId(), hold.worldEpoch) != null) {
            return false;
        }
        SectionSnapshot now = sectionSnapshot(levelRef, position);
        if (!sectionMutation) {
            return hold.check(now) == null;
        }
        return applied ? hold.advance(now) : hold.stillUnchanged(now);
    }

    private SectionSnapshot sectionSnapshot(Object levelRef,
                                            WriteControlledSlots.WritePosition position) {
        if (position == null || !position.readable()) {
            return null;
        }
        SectionSource source = this.sectionSource;
        if (source != null) {
            return source.read(levelRef, position.x(), position.y(), position.z());
        }
        return liveSection(levelRef, position);
    }

    /** The real section and its live counter; a missing chunk yields no snapshot and no force-load. */
    private SectionSnapshot liveSection(Object levelRef, WriteControlledSlots.WritePosition position) {
        if (!(levelRef instanceof Level level)) {
            return null;
        }
        try {
            LevelChunk chunk = level.getChunkSource().getChunkNow(
                SectionPos.blockToSectionCoord(position.x()),
                SectionPos.blockToSectionCoord(position.z()));
            if (chunk == null) {
                return null;
            }
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(position.y()));
            return section == null ? null
                : new SectionSnapshot(section,
                    ((LevelChunkSectionBridge) section).bridge$stateRevision());
        } catch (Throwable unavailable) {
            return null;
        }
    }

    /** Whether an open claim frame on this thread covers the exact coordinate, so the chunk frame
     * must not re-judge the claim (but still takes the block-section right for reader exclusion). */
    private boolean claimedByAnOpenFrame(Object levelRef, WriteControlledSlots.WritePosition position) {
        if (position == null || !position.readable()) {
            return false;
        }
        for (PendingLanding landing : pendingLandings.get()) {
            WriteControlledSlots.Slot claim = landing.claim();
            if (claim != null && claim.levelRef() == levelRef && claim.covers(position)) {
                return true;
            }
        }
        return false;
    }

    /** Admits the write an acquisition was made for: a refused acquisition performs no write, and
     * an acquired one is recorded as a landing owed to the real call's result report. */
    private boolean admitBlockSection(ResourceAdmission resource, ThreadOrigin origin,
                                      HolderIdentity holder) {
        counters.noteAttempt(WritePath.BLOCK_WRITE, origin, holder.kind());
        ArrivalWriteTap arrival = arrivalTap;
        if (arrival != null) {
            arrival.writeAtWorld(resource.worldId());
        }
        boolean refused = resource.refusal() != null;
        RejectCode code = resource.refusal();
        if (!refused) {
            // Re-read immediately before the action: a state that moved or a section that was
            // replaced after the right was taken is refused here, before the first effect, and the
            // right is dropped exactly (a nested frame only loses its own depth).
            RejectCode stale = recheckHeldSection(resource);
            if (stale != null) {
                releaseSection(resource.domain(), false);
                refused = true;
                code = stale;
                resourceRefusals.increment();
            }
        }
        WriteDisposition disposition = refused ? WriteDisposition.DENY : WriteDisposition.GRANT;
        counters.noteVerdict(WritePath.BLOCK_WRITE, origin, holder.kind(), disposition);
        if (code != null) {
            ledger.noteCode(code);
        }
        if (!refused) {
            // Only an admitted same-coordinate section frame settles its enclosing Level business
            // frame. A refused or throwing inner frame never reaches this point, so the outer keeps
            // its own landing; a recursive Level write at the same position is a distinct business
            // frame and is never settled by the outer's reentrant acquisition.
            if (resource.sectionMutation()) {
                PendingLanding parent = pendingLandings.get().peek();
                if (parent != null && !parent.sectionMutation() && parent.claim() == null
                    && parent.resourceDomain() != null
                    && parent.resourceDomain().equals(resource.domain())
                    && parent.position().equals(resource.position())) {
                    parent.settleByInner();
                }
            }
            if (!resource.reentrant()) {
                ownedWrites.increment();
            }
            pendingLandings.get().push(new PendingLanding(null, resource.token(), resource.domain(),
                resource.worldId(), resource.position(), tickIndex, !resource.claimOwned(),
                resource.sectionMutation()));
        }
        lastDecision = new WriteDecision(WritePath.BLOCK_WRITE, origin, holder.kind(), disposition,
            code, holder.siteId(), Thread.currentThread().getName(), resource.worldId(), tickIndex);
        return !refused;
    }

    /** Ends one live block-section frame: a normal result drops the depth and releases the right at
     * zero; an aborted result isolates the right and retains it, because the effect is unknown. */
    private void releaseSection(OwnerRegistry.OwnershipDomain domain, boolean isolate) {
        if (domain == null) {
            return;
        }
        Map<OwnerRegistry.OwnershipDomain, SectionHold> holds = sectionHolds.get();
        SectionHold hold = holds.get(domain);
        if (hold == null) {
            return;
        }
        if (isolate) {
            OwnerRegistry registry = owners;
            if (registry == null || !registry.isolate(hold.token)) {
                // Keep the exact credential referenced so the drain can retry retaining it.
                resourceReleaseFailures.increment();
                throw new IllegalStateException(
                    "a block-section right could not be retained after an unknown effect");
            }
            holds.remove(domain);
            isolatedSections.increment();
            return;
        }
        if (hold.depth > 0) {
            hold.depth--;
        }
        if (hold.depth > 0) {
            return;
        }
        OwnerRegistry registry = owners;
        if (registry == null || !registry.release(hold.token)) {
            // Retain the credential and surface the failure; depth stays live for abort/drain.
            hold.depth = 1;
            resourceReleaseFailures.increment();
            throw new IllegalStateException("a block-section right could not be released");
        }
        holds.remove(domain);
        releasedSections.increment();
    }

    /** Retains (isolates) every section still held at a tick boundary; a failed retain is kept and
     * surfaced instead of dropped. */
    private void drainLeakedSections() {
        Map<OwnerRegistry.OwnershipDomain, SectionHold> holds = sectionHolds.get();
        if (holds.isEmpty()) {
            return;
        }
        OwnerRegistry registry = owners;
        IllegalStateException failure = null;
        java.util.Iterator<Map.Entry<OwnerRegistry.OwnershipDomain, SectionHold>> it =
            holds.entrySet().iterator();
        while (it.hasNext()) {
            SectionHold hold = it.next().getValue();
            if (registry != null && registry.isolate(hold.token)) {
                isolatedSections.increment();
                it.remove();
            } else if (failure == null) {
                failure = new IllegalStateException(
                    "a leaked block-section right could not be retained");
            }
        }
        if (failure != null) {
            resourceReleaseFailures.increment();
            throw failure;
        }
    }

    /** The block-section resource one block coordinate belongs to, named by the game's own section
     * packing. The block coordinate is folded to its section first, the same way the claim table
     * folds a write position at SECTION granularity. */
    private OwnerRegistry.OwnershipDomain blockSection(
        String worldId, WriteControlledSlots.WritePosition position) {
        long section = SectionPos.asLong(SectionPos.blockToSectionCoord(position.x()),
            SectionPos.blockToSectionCoord(position.y()),
            SectionPos.blockToSectionCoord(position.z()));
        if (Thread.currentThread() == serverThread) {
            int slot = (int) ((section ^ (section >>> 32) ^ (section >>> 16)) * 0x9E3779B9L)
                & SECTION_CACHE_MASK;
            OwnerRegistry.OwnershipDomain cached = cachedSectionDomains[slot];
            if (cached != null && cachedSectionKeys[slot] == section
                && worldId.equals(cachedSectionWorlds[slot])) {
                return cached;
            }
            OwnerRegistry.OwnershipDomain created = new OwnerRegistry.OwnershipDomain(
                worldId, WriteLevel.SECTION,
                BLOCK_SECTION_PREFIX + Long.toUnsignedString(section, 16));
            cachedSectionKeys[slot] = section;
            cachedSectionWorlds[slot] = worldId;
            cachedSectionDomains[slot] = created;
            return created;
        }
        return new OwnerRegistry.OwnershipDomain(worldId, WriteLevel.SECTION,
            BLOCK_SECTION_PREFIX + Long.toUnsignedString(section, 16));
    }

    private static RejectCode refusalCode(WriteControlledSlots.WriteRefusal refusal) {
        if (refusal == null) {
            return RejectCode.WRITE_DENIED_NOT_OWNER;
        }
        return switch (refusal.reason()) {
            case "version", "expiry", "generation", "plan", "plan_sequence" ->
                RejectCode.VERSION_MISMATCH;
            case "world", "world_epoch" -> RejectCode.WORLD_LIFECYCLE_DENIED;
            default -> RejectCode.WRITE_DENIED_NOT_OWNER;
        };
    }

    private HolderIdentity holderOf(Thread thread) {
        if (thread == serverThread) {
            return serverHolder;
        }
        HolderIdentity holder = declared.get(thread);
        return holder == null ? undeclared.get() : holder;
    }

    private RejectCode handOver(WritePath path, ThreadOrigin origin, HolderIdentity holder,
                                String worldId, PrtsWorldWriteTaps.DeferredWrite deferred) {
        long epoch = epochs.epochOf(worldId);
        if (epoch <= 0L || intents.worldClosed(worldId)) {
            // A world that is absent or closing has no order to freeze for this write, so no
            // payload is bound that no intent could ever name.
            return RejectCode.WORLD_LIFECYCLE_DENIED;
        }
        String handle = payloads.bind(path.key(), deferred);
        WriteIntent draft = WriteIntent.draft(intents.nextIntentId(), worldId, worldId, path.key(),
            0L, epoch, handle, "xdomain", holder.siteId());
        IntentQueue.EnqueueResult result = intents.enqueue(draft);
        if (result.accepted()) {
            return null;
        }
        payloads.drop(handle);
        return result.code() == null ? RejectCode.QUEUE_CAP_EXCEEDED : result.code();
    }

    /** The row identity of one landing, or null when the caller named no block position for it: a
     * write of unknown place cannot be named in a record of what was published. */
    private LandedRow rowOf(WriteControlledSlots.Slot claim, String worldId,
                            WriteControlledSlots.WritePosition position) {
        if (claim == null || position == null || !position.readable()) {
            return null;
        }
        return new LandedRow(worldId, claim.key().domainId(), claim.planNodeKey(),
            claim.key().planSequence(), claim.position(), claim.expectedVersion(), claim.worldEpoch(),
            tickIndex, position.x(), position.y(), position.z());
    }

    /** The attempt of a write a claim covers: the write is made under the identity of the job that
     * claimed it, for the domain and level that job declared, against the version its slot carries
     * and for the write set its declaration froze. */
    private WriteAttempt claimAttemptOf(WritePath path, WriteControlledSlots.Slot claim,
                                        String worldId) {
        Set<String> writeSet = claim.writeSet();
        return WriteAttempt.builder(nextAttemptId.getAndIncrement(), worldId, claim.holderSiteId())
            .holder(claim.holderKind(), claim.holderSiteId(), Thread.currentThread().getName())
            .target(claim.key().level(), claim.key().domainId())
            .domains(writeSet, writeSet)
            .version(claim.expectedVersion(), tickIndex, claim.key().planSequence())
            .worldEpoch(claim.worldEpoch())
            .declaredWorld(claim.key().worldId())
            .declaredOwner(controlled.declarationOwnerOf(claim.key()))
            .admitted(true)
            .build();
    }

    private WriteAttempt attemptOf(WritePath path, ThreadOrigin origin, HolderIdentity holder,
                                   String worldId) {
        Set<String> domains = Set.of(path.key());
        return WriteAttempt.builder(nextAttemptId.getAndIncrement(), worldId, holder.siteId())
            .holder(holder.kind(), holder.siteId(), Thread.currentThread().getName())
            .target(WriteLevel.REGION, path.key())
            .domains(domains, domains)
            .version(versions.carried(worldId, WriteLevel.REGION, path.key()), tickIndex, 0L)
            .worldEpoch(epochs.epochOf(worldId))
            .admitted(true)
            .build();
    }

    /** Who is writing, as the write paths see them. A holder is a registered site, the kernel itself,
     * or a thread nobody ever declared. */
    public record HolderIdentity(HolderKind kind, String siteId) {

        public HolderIdentity {
            if (kind == null || siteId == null) {
                throw new IllegalArgumentException("a holder needs a kind and a site identity");
            }
        }

        public static HolderIdentity registered(String siteId) {
            return new HolderIdentity(HolderKind.REGISTERED, siteId);
        }

        public static HolderIdentity unregistered(String siteId) {
            return new HolderIdentity(HolderKind.UNREGISTERED, siteId);
        }

        public static HolderIdentity kernel(String siteId) {
            return new HolderIdentity(HolderKind.KERNEL, siteId);
        }

        public boolean registered() {
            return kind == HolderKind.REGISTERED || kind == HolderKind.KERNEL;
        }
    }

    /** The last decision a write path took, kept for a reader of the readout. The five elements a
     * diagnosis needs are here: the code, the site, the thread, the world and the tick. */
    public record WriteDecision(WritePath path, ThreadOrigin origin, HolderKind holder,
                                WriteDisposition disposition, RejectCode code, String siteId,
                                String threadRef, String worldId, long tickIndex) {
    }
}
