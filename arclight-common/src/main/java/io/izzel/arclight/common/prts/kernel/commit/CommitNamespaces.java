/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.commit;

import java.util.concurrent.atomic.AtomicLong;

/** The runtime namespace a producer or a controller runs under: written so a record of an earlier
 * lifecycle is refused. Staleness and collisions are decided on {@link Namespace#lifecycleKey()}
 * alone; the thread column is a diagnostic and is never read. */
public final class CommitNamespaces {

    public static final long NO_LIFETIME = 0L;

    public static final long NO_THREAD = -1L;

    public static final class Namespace {

        public static final Namespace NONE = new Namespace("", NO_LIFETIME, 0L, NO_THREAD);

        private final String ownerId;
        private final long lifetime;
        private final long resetEpoch;
        private final long threadId;
        private String cachedLifecycleKey;

        public Namespace(String ownerId, long lifetime, long resetEpoch, long threadId) {
            this.ownerId = ownerId == null ? "" : ownerId;
            this.lifetime = lifetime;
            this.resetEpoch = resetEpoch;
            this.threadId = threadId;
        }

        public String ownerId() {
            return ownerId;
        }

        public long lifetime() {
            return lifetime;
        }

        public long resetEpoch() {
            return resetEpoch;
        }

        public long threadId() {
            return threadId;
        }

        public boolean declared() {
            return !ownerId.isEmpty() && lifetime != NO_LIFETIME;
        }

        public boolean staleAgainst(Namespace current) {
            if (current == null) {
                return true;
            }
            return lifetime != current.lifetime || resetEpoch != current.resetEpoch;
        }

        /** The lifecycle this namespace belongs to: owner, lifetime and reset generation. */
        public String lifecycleKey() {
            String key = cachedLifecycleKey;
            if (key == null) {
                key = ownerId + "/" + lifetime + "/" + resetEpoch;
                cachedLifecycleKey = key;
            }
            return key;
        }

        public String text() {
            return lifecycleKey() + "/" + threadId;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            return other instanceof Namespace that
                && lifetime == that.lifetime
                && resetEpoch == that.resetEpoch
                && threadId == that.threadId
                && ownerId.equals(that.ownerId);
        }

        @Override
        public int hashCode() {
            int result = ownerId.hashCode();
            result = 31 * result + Long.hashCode(lifetime);
            result = 31 * result + Long.hashCode(resetEpoch);
            result = 31 * result + Long.hashCode(threadId);
            return result;
        }

        @Override
        public String toString() {
            return "Namespace[ownerId=" + ownerId + ", lifetime=" + lifetime
                + ", resetEpoch=" + resetEpoch + ", threadId=" + threadId + "]";
        }
    }

    /** Whether a minted lifetime survives a restart unchanged is not tested here. */
    public static final class Lifetimes {

        private static final long SEED = System.nanoTime() & 0x0000ffffffffffffL;
        private static final AtomicLong NEXT = new AtomicLong(1L);

        private Lifetimes() {
        }

        public static long mint() {
            return SEED + NEXT.getAndIncrement();
        }

        /** Reserves a contiguous range of {@code count} unique lifetimes in one atomic step. */
        public static long mintRange(int count) {
            return SEED + NEXT.getAndAdd(Math.max(1, count));
        }
    }

    /** Owns the reset generation of one lifecycle and is the single point that enters the next one. */
    public static final class ResetEpochs {

        private final AtomicLong epoch = new AtomicLong();

        public long current() {
            return epoch.get();
        }

        public long advance() {
            return epoch.incrementAndGet();
        }
    }

    private CommitNamespaces() {
    }
}
