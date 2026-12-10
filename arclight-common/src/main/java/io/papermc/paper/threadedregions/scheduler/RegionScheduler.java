/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.threadedregions.scheduler;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface RegionScheduler {

    public void execute(org.bukkit.plugin.Plugin arg0, org.bukkit.World arg1, int arg2, int arg3, java.lang.Runnable arg4);

    public default void execute(org.bukkit.plugin.Plugin arg0, org.bukkit.Location arg1, java.lang.Runnable arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.threadedregions.scheduler.ScheduledTask run(org.bukkit.plugin.Plugin arg0, org.bukkit.World arg1, int arg2, int arg3, java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> arg4);

    public default io.papermc.paper.threadedregions.scheduler.ScheduledTask run(org.bukkit.plugin.Plugin arg0, org.bukkit.Location arg1, java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.threadedregions.scheduler.ScheduledTask runDelayed(org.bukkit.plugin.Plugin arg0, org.bukkit.World arg1, int arg2, int arg3, java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> arg4, long arg5);

    public default io.papermc.paper.threadedregions.scheduler.ScheduledTask runDelayed(org.bukkit.plugin.Plugin arg0, org.bukkit.Location arg1, java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> arg2, long arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.threadedregions.scheduler.ScheduledTask runAtFixedRate(org.bukkit.plugin.Plugin arg0, org.bukkit.World arg1, int arg2, int arg3, java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> arg4, long arg5, long arg6);

    public default io.papermc.paper.threadedregions.scheduler.ScheduledTask runAtFixedRate(org.bukkit.plugin.Plugin arg0, org.bukkit.Location arg1, java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> arg2, long arg3, long arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
