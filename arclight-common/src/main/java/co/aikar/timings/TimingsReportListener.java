/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.timings;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class TimingsReportListener implements net.kyori.adventure.audience.ForwardingAudience, org.bukkit.command.MessageCommandSender {

    public TimingsReportListener(org.bukkit.command.CommandSender arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public TimingsReportListener(org.bukkit.command.CommandSender arg0, java.lang.Runnable arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public TimingsReportListener(java.util.List<org.bukkit.command.CommandSender> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public TimingsReportListener(java.util.List<org.bukkit.command.CommandSender> arg0, java.lang.Runnable arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getTimingsURL() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void done() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void done(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void sendMessage(net.kyori.adventure.identity.Identity arg0, net.kyori.adventure.text.Component arg1, net.kyori.adventure.audience.MessageType arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.Iterable<? extends net.kyori.adventure.audience.Audience> audiences() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void sendMessage(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void addConsoleIfNeeded() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
