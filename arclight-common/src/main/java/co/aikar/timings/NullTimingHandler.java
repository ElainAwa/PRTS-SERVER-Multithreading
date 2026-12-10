/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.timings;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class NullTimingHandler implements co.aikar.timings.Timing {
    public static final co.aikar.timings.Timing NULL = null;

    public NullTimingHandler() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public co.aikar.timings.Timing startTiming() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void stopTiming() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public co.aikar.timings.Timing startTimingIfSync() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void stopTimingIfSync() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void abort() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public co.aikar.timings.TimingHandler getTimingHandler() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void close() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
