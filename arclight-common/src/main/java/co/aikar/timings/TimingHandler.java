/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.timings;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
class TimingHandler implements co.aikar.timings.Timing {
    final int id = 0;
    final co.aikar.timings.TimingIdentifier identifier = null;
    final co.aikar.timings.TimingData record = null;

    TimingHandler(co.aikar.timings.TimingIdentifier arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    final void checkEnabled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    void processTick(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public co.aikar.timings.Timing startTimingIfSync() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void stopTimingIfSync() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public co.aikar.timings.Timing startTiming() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void stopTiming() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final void abort() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    void addDiff(long arg0, co.aikar.timings.TimingHandler arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    void reset(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public co.aikar.timings.TimingHandler getTimingHandler() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean equals(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int hashCode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void close() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isSpecial() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    boolean isTimed() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isEnabled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    co.aikar.timings.TimingData[] cloneChildren() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
