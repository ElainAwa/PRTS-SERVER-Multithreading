/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.timings;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
class UnsafeTimingHandler extends co.aikar.timings.TimingHandler {

    UnsafeTimingHandler(co.aikar.timings.TimingIdentifier arg0) {
        super((co.aikar.timings.TimingIdentifier) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public co.aikar.timings.Timing startTiming() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void stopTiming() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
