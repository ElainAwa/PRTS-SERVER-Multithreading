/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.timings;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface Timing extends java.lang.AutoCloseable {

    public co.aikar.timings.Timing startTiming();

    public void stopTiming();

    public co.aikar.timings.Timing startTimingIfSync();

    public void stopTimingIfSync();

    public void abort();

    public co.aikar.timings.TimingHandler getTimingHandler();

    public void close();
}
