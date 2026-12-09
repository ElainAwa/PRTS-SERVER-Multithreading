/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.auth;

/**
 * The server thread's active write-wave borrow scope. While a native write wave runs, one of its
 * declared write domains may be borrowed instead of fresh-minted, so an in-wave write does not
 * compete with the right the wave already holds. A domain the retention does not cover has no
 * borrow, and a caller must treat that as a pre-effect refusal. The scope is thread-local and
 * nested-scope safe; it never installs or releases a right by itself.
 */
public final class WriteWaveBorrow {

    private static final ThreadLocal<WriteWaveBorrow> ACTIVE = new ThreadLocal<>();

    private final OwnerRegistry.WriteWaveRetention retention;
    private final WriteWaveBorrow previous;

    private WriteWaveBorrow(OwnerRegistry.WriteWaveRetention retention, WriteWaveBorrow previous) {
        this.retention = retention;
        this.previous = previous;
    }

    /** Opens a borrow scope over one active retention; null or already-settled is refused. */
    public static WriteWaveBorrow begin(OwnerRegistry.WriteWaveRetention retention) {
        if (retention == null || retention.finished()) {
            throw new IllegalStateException("a write wave needs an active retention");
        }
        WriteWaveBorrow scope = new WriteWaveBorrow(retention, ACTIVE.get());
        ACTIVE.set(scope);
        return scope;
    }

    /** Closes exactly this scope; a scope that is not the current one is a real misuse. */
    public static void end(WriteWaveBorrow scope) {
        if (scope == null || ACTIVE.get() != scope) {
            throw new IllegalStateException("a write wave closed a scope it does not own");
        }
        if (scope.previous == null) {
            ACTIVE.remove();
        } else {
            ACTIVE.set(scope.previous);
        }
    }

    /** Whether a borrow scope is open on this thread, even if its retention already settled. */
    public static boolean present() {
        return ACTIVE.get() != null;
    }

    /** Whether a write wave is currently running on this thread with an active retention. */
    public static boolean active() {
        WriteWaveBorrow scope = ACTIVE.get();
        return scope != null && !scope.retention.finished();
    }

    /** The registry the active retention belongs to, or null when no wave is running. */
    public static OwnerRegistry registry() {
        WriteWaveBorrow scope = ACTIVE.get();
        return scope == null ? null : scope.retention.registry();
    }

    /** The retained token for one declared write domain, or null when this wave does not cover it
     * or the exact token is no longer live. */
    public static OwnerToken borrow(OwnerRegistry.OwnershipDomain domain) {
        OwnerRegistry.WriteWaveRetention retention = retention();
        return retention == null ? null : retention.tokenFor(domain);
    }

    /** Marks the active wave's retention as having observed a partial effect. */
    public static void markFault() {
        OwnerRegistry.WriteWaveRetention retention = retention();
        if (retention != null) {
            retention.markFault();
        }
    }

    /** The exact retention bound to this thread's current scope, or null when none is open. */
    public static OwnerRegistry.WriteWaveRetention retention() {
        WriteWaveBorrow scope = ACTIVE.get();
        return scope == null ? null : scope.retention;
    }
}
