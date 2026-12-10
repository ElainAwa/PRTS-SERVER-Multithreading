/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.util;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class Tick implements java.time.temporal.TemporalUnit {

    public static io.papermc.paper.util.Tick tick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private Tick(long arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static java.time.Duration of(long arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int fromDuration(java.time.Duration arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.time.Duration getDuration() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isDurationEstimated() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isDateBased() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isTimeBased() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public <R extends java.time.temporal.Temporal> R addTo(R arg0, long arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public long between(java.time.temporal.Temporal arg0, java.time.temporal.Temporal arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
