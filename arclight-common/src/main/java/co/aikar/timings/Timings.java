/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.timings;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class Timings {
    static final java.util.List<org.bukkit.command.CommandSender> requestingReport = null;
    public static final co.aikar.timings.Timing NULL_HANDLER = null;
    static boolean timingsEnabled = false;
    static boolean verboseEnabled = false;

    private Timings() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static co.aikar.timings.Timing of(org.bukkit.plugin.Plugin arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static co.aikar.timings.Timing of(org.bukkit.plugin.Plugin arg0, java.lang.String arg1, co.aikar.timings.Timing arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static co.aikar.timings.Timing ofStart(org.bukkit.plugin.Plugin arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static co.aikar.timings.Timing ofStart(org.bukkit.plugin.Plugin arg0, java.lang.String arg1, co.aikar.timings.Timing arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static boolean isTimingsEnabled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static void setTimingsEnabled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static net.kyori.adventure.text.Component deprecationMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static boolean isVerboseTimingsEnabled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static void setVerboseTimingsEnabled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static int getHistoryInterval() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static void setHistoryInterval(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static int getHistoryLength() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static void setHistoryLength(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static void reset() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static void generateReport(org.bukkit.command.CommandSender arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static void generateReport(co.aikar.timings.TimingsReportListener arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static co.aikar.timings.TimingHandler ofSafe(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static co.aikar.timings.Timing ofSafe(org.bukkit.plugin.Plugin arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static co.aikar.timings.TimingHandler ofSafe(java.lang.String arg0, co.aikar.timings.Timing arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static co.aikar.timings.TimingHandler ofSafe(java.lang.String arg0, java.lang.String arg1, co.aikar.timings.Timing arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
