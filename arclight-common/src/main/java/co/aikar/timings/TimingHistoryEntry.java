/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.timings;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
class TimingHistoryEntry {
    final co.aikar.timings.TimingData data = null;

    TimingHistoryEntry(co.aikar.timings.TimingHandler arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    java.util.List<java.lang.Object> export() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
