/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.threadedregions.scheduler;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface ScheduledTask {

    public org.bukkit.plugin.Plugin getOwningPlugin();

    public boolean isRepeatingTask();

    public io.papermc.paper.threadedregions.scheduler.ScheduledTask.CancelledState cancel();

    public io.papermc.paper.threadedregions.scheduler.ScheduledTask.ExecutionState getExecutionState();

    public default boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public enum ExecutionState {
        IDLE,
        RUNNING,
        FINISHED,
        CANCELLED,
        CANCELLED_RUNNING;

    }

    public enum CancelledState {
        CANCELLED_BY_CALLER,
        CANCELLED_ALREADY,
        RUNNING,
        ALREADY_EXECUTED,
        NEXT_RUNS_CANCELLED,
        NEXT_RUNS_CANCELLED_ALREADY;

    }
}
