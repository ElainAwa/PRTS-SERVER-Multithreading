/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.timings;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class TimedEventExecutor implements org.bukkit.plugin.EventExecutor {

    public TimedEventExecutor(org.bukkit.plugin.EventExecutor arg0, org.bukkit.plugin.Plugin arg1, java.lang.reflect.Method arg2, java.lang.Class<? extends org.bukkit.event.Event> arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void execute(org.bukkit.event.Listener arg0, org.bukkit.event.Event arg1) throws org.bukkit.event.EventException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
