/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.timings;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class FullServerTickHandler extends co.aikar.timings.TimingHandler {
    final co.aikar.timings.TimingData minuteData = null;
    double avgFreeMemory;
    double avgUsedMemory;

    FullServerTickHandler() {
        super((co.aikar.timings.TimingIdentifier) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public co.aikar.timings.Timing startTiming() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void stopTiming() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    boolean isViolated() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
