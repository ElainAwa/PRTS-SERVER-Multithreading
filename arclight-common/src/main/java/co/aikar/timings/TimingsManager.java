/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.timings;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class TimingsManager {
    static final java.util.Map<co.aikar.timings.TimingIdentifier, co.aikar.timings.TimingHandler> TIMING_MAP = null;
    public static final co.aikar.timings.FullServerTickHandler FULL_SERVER_TICK = null;
    public static final co.aikar.timings.TimingHandler TIMINGS_TICK = null;
    public static final co.aikar.timings.Timing PLUGIN_GROUP_HANDLER = null;
    public static java.lang.String url = null;
    public static java.util.List<java.lang.String> hiddenConfigs = null;
    public static boolean privacy = false;
    static final java.util.List<co.aikar.timings.TimingHandler> HANDLERS = null;
    static final java.util.List<co.aikar.timings.TimingHistory.MinuteReport> MINUTE_REPORTS = null;
    static com.google.common.collect.EvictingQueue<co.aikar.timings.TimingHistory> HISTORY = null;
    static long timingStart = 0;
    static long historyStart = 0;
    static boolean needsFullReset = false;
    static boolean needsRecheckEnabled = false;

    private TimingsManager() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static void reset() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static void tick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static void stopServer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static void recheckEnabled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static void resetTimings() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static co.aikar.timings.TimingHandler getHandler(java.lang.String arg0, java.lang.String arg1, co.aikar.timings.Timing arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static co.aikar.timings.Timing getCommandTiming(java.lang.String arg0, org.bukkit.command.Command arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static org.bukkit.plugin.Plugin getPluginByClassloader(java.lang.Class<?> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
