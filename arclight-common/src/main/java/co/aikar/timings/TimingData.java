/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.timings;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
class TimingData {

    TimingData(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private TimingData(co.aikar.timings.TimingData arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    void add(long arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    void processTick(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    void reset() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected co.aikar.timings.TimingData clone() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    java.util.List<java.lang.Object> export() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    boolean hasData() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    long getTotalTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    int getCurTickCount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    void setCurTickCount(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    long getCurTickTotal() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    void setCurTickTotal(long arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
