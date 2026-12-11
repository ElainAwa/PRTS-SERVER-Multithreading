/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.threadedregions.scheduler;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface EntityScheduler {

    public boolean execute(org.bukkit.plugin.Plugin arg0, java.lang.Runnable arg1, java.lang.Runnable arg2, long arg3);

    public io.papermc.paper.threadedregions.scheduler.ScheduledTask run(org.bukkit.plugin.Plugin arg0, java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> arg1, java.lang.Runnable arg2);

    public io.papermc.paper.threadedregions.scheduler.ScheduledTask runDelayed(org.bukkit.plugin.Plugin arg0, java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> arg1, java.lang.Runnable arg2, long arg3);

    public io.papermc.paper.threadedregions.scheduler.ScheduledTask runAtFixedRate(org.bukkit.plugin.Plugin arg0, java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> arg1, java.lang.Runnable arg2, long arg3, long arg4);
}
