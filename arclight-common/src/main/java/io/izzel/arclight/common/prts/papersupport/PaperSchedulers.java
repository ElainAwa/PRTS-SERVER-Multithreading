/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.threadedregions.scheduler.AsyncScheduler;
import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.RegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Bukkit-backed stand-ins for the Folia scheduler interfaces on this single-thread server.
 */
public final class PaperSchedulers {

    private static final PaperAsyncScheduler ASYNC = new PaperAsyncScheduler();
    private static final PaperGlobalRegionScheduler GLOBAL = new PaperGlobalRegionScheduler();
    private static final PaperRegionScheduler REGION = new PaperRegionScheduler();

    private PaperSchedulers() {
    }

    public static AsyncScheduler async() {
        return ASYNC;
    }

    public static GlobalRegionScheduler global() {
        return GLOBAL;
    }

    public static RegionScheduler region() {
        return REGION;
    }

    public static EntityScheduler entity(CraftEntity entity) {
        return new PaperEntityScheduler(entity);
    }

    private static void requirePlugin(Plugin plugin) {
        if (plugin == null) {
            throw new NullPointerException("Plugin may not be null");
        }
        if (!plugin.isEnabled()) {
            throw new IllegalPluginAccessException("Plugin attempted to register task while disabled");
        }
    }

    private static final class PaperScheduledTask implements ScheduledTask {
        private final Plugin plugin;
        private final boolean repeating;
        private BukkitTask task;
        private ScheduledTask.ExecutionState state = ScheduledTask.ExecutionState.IDLE;
        private boolean cancelled;

        private PaperScheduledTask(Plugin plugin, boolean repeating) {
            this.plugin = plugin;
            this.repeating = repeating;
        }

        private void bind(BukkitTask task) {
            this.task = task;
        }

        private void run(Consumer<ScheduledTask> consumer) {
            if (this.cancelled) {
                return;
            }
            this.state = ScheduledTask.ExecutionState.RUNNING;
            try {
                consumer.accept(this);
            } finally {
                this.state = this.repeating && !this.cancelled
                    ? ScheduledTask.ExecutionState.IDLE
                    : (this.cancelled ? ScheduledTask.ExecutionState.CANCELLED : ScheduledTask.ExecutionState.FINISHED);
            }
        }

        @Override
        public Plugin getOwningPlugin() {
            return this.plugin;
        }

        @Override
        public boolean isRepeatingTask() {
            return this.repeating;
        }

        @Override
        public ScheduledTask.CancelledState cancel() {
            if (this.cancelled) {
                return this.repeating
                    ? ScheduledTask.CancelledState.NEXT_RUNS_CANCELLED_ALREADY
                    : ScheduledTask.CancelledState.CANCELLED_ALREADY;
            }
            this.cancelled = true;
            if (this.task != null) {
                this.task.cancel();
            }
            if (this.state == ScheduledTask.ExecutionState.RUNNING) {
                this.state = ScheduledTask.ExecutionState.CANCELLED_RUNNING;
                return this.repeating
                    ? ScheduledTask.CancelledState.NEXT_RUNS_CANCELLED
                    : ScheduledTask.CancelledState.RUNNING;
            }
            this.state = ScheduledTask.ExecutionState.CANCELLED;
            return ScheduledTask.CancelledState.CANCELLED_BY_CALLER;
        }

        @Override
        public ScheduledTask.ExecutionState getExecutionState() {
            return this.state;
        }
    }

    private static final class PaperAsyncScheduler implements AsyncScheduler {
        private final Map<Plugin, Set<PaperScheduledTask>> tasks = new ConcurrentHashMap<>();

        @Override
        public ScheduledTask runNow(Plugin plugin, Consumer<ScheduledTask> task) {
            return this.schedule(plugin, task, 0L, 0L, TimeUnit.MILLISECONDS, false);
        }

        @Override
        public ScheduledTask runDelayed(Plugin plugin, Consumer<ScheduledTask> task, long delay, TimeUnit unit) {
            return this.schedule(plugin, task, delay, 0L, unit, false);
        }

        @Override
        public ScheduledTask runAtFixedRate(
            Plugin plugin,
            Consumer<ScheduledTask> task,
            long initialDelay,
            long period,
            TimeUnit unit
        ) {
            return this.schedule(plugin, task, initialDelay, period, unit, true);
        }

        @Override
        public void cancelTasks(Plugin plugin) {
            Set<PaperScheduledTask> owned = this.tasks.remove(plugin);
            if (owned == null) {
                return;
            }
            for (PaperScheduledTask task : owned) {
                task.cancel();
            }
        }

        private ScheduledTask schedule(
            Plugin plugin,
            Consumer<ScheduledTask> consumer,
            long delay,
            long period,
            TimeUnit unit,
            boolean repeating
        ) {
            requirePlugin(plugin);
            if (consumer == null) {
                throw new NullPointerException("Task may not be null");
            }
            PaperScheduledTask scheduled = new PaperScheduledTask(plugin, repeating);
            this.tasks.computeIfAbsent(plugin, key -> ConcurrentHashMap.newKeySet()).add(scheduled);
            Runnable run = () -> scheduled.run(consumer);
            BukkitTask bukkit;
            if (repeating) {
                bukkit = Bukkit.getScheduler().runTaskTimerAsynchronously(
                    plugin, run, toTicks(delay, unit), Math.max(1L, toTicks(period, unit)));
            } else if (delay <= 0L) {
                bukkit = Bukkit.getScheduler().runTaskAsynchronously(plugin, run);
            } else {
                bukkit = Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, run, toTicks(delay, unit));
            }
            scheduled.bind(bukkit);
            return scheduled;
        }

        private static long toTicks(long delay, TimeUnit unit) {
            return Math.max(0L, unit.toMillis(delay) / 50L);
        }
    }

    private static final class PaperGlobalRegionScheduler implements GlobalRegionScheduler {
        private final Map<Plugin, Set<PaperScheduledTask>> tasks = new ConcurrentHashMap<>();

        @Override
        public void execute(Plugin plugin, Runnable run) {
            this.run(plugin, task -> run.run());
        }

        @Override
        public ScheduledTask run(Plugin plugin, Consumer<ScheduledTask> task) {
            return this.schedule(plugin, task, 1L, 0L, false);
        }

        @Override
        public ScheduledTask runDelayed(Plugin plugin, Consumer<ScheduledTask> task, long delayTicks) {
            if (delayTicks <= 0L) {
                throw new IllegalArgumentException("Delay ticks may not be <= 0");
            }
            return this.schedule(plugin, task, delayTicks, 0L, false);
        }

        @Override
        public ScheduledTask runAtFixedRate(
            Plugin plugin,
            Consumer<ScheduledTask> task,
            long initialDelayTicks,
            long periodTicks
        ) {
            if (initialDelayTicks <= 0L || periodTicks <= 0L) {
                throw new IllegalArgumentException("Delay and period ticks may not be <= 0");
            }
            return this.schedule(plugin, task, initialDelayTicks, periodTicks, true);
        }

        @Override
        public void cancelTasks(Plugin plugin) {
            Set<PaperScheduledTask> owned = this.tasks.remove(plugin);
            if (owned == null) {
                return;
            }
            for (PaperScheduledTask task : owned) {
                task.cancel();
            }
        }

        private ScheduledTask schedule(
            Plugin plugin,
            Consumer<ScheduledTask> consumer,
            long delay,
            long period,
            boolean repeating
        ) {
            requirePlugin(plugin);
            if (consumer == null) {
                throw new NullPointerException("Task may not be null");
            }
            PaperScheduledTask scheduled = new PaperScheduledTask(plugin, repeating);
            this.tasks.computeIfAbsent(plugin, key -> ConcurrentHashMap.newKeySet()).add(scheduled);
            Runnable run = () -> scheduled.run(consumer);
            BukkitTask bukkit = repeating
                ? Bukkit.getScheduler().runTaskTimer(plugin, run, delay, period)
                : Bukkit.getScheduler().runTaskLater(plugin, run, delay);
            scheduled.bind(bukkit);
            return scheduled;
        }
    }

    private static final class PaperRegionScheduler implements RegionScheduler {
        @Override
        public void execute(Plugin plugin, World world, int chunkX, int chunkZ, Runnable run) {
            GLOBAL.execute(plugin, run);
        }

        @Override
        public ScheduledTask run(Plugin plugin, World world, int chunkX, int chunkZ, Consumer<ScheduledTask> task) {
            return GLOBAL.run(plugin, task);
        }

        @Override
        public ScheduledTask runDelayed(
            Plugin plugin,
            World world,
            int chunkX,
            int chunkZ,
            Consumer<ScheduledTask> task,
            long delayTicks
        ) {
            return GLOBAL.runDelayed(plugin, task, delayTicks);
        }

        @Override
        public ScheduledTask runAtFixedRate(
            Plugin plugin,
            World world,
            int chunkX,
            int chunkZ,
            Consumer<ScheduledTask> task,
            long initialDelayTicks,
            long periodTicks
        ) {
            return GLOBAL.runAtFixedRate(plugin, task, initialDelayTicks, periodTicks);
        }
    }

    private static final class PaperEntityScheduler implements EntityScheduler {
        private final CraftEntity entity;

        private PaperEntityScheduler(CraftEntity entity) {
            this.entity = entity;
        }

        @Override
        public boolean execute(Plugin plugin, Runnable run, Runnable retired, long delay) {
            requirePlugin(plugin);
            if (run == null) {
                throw new NullPointerException("Task may not be null");
            }
            if (this.entity.isDead() || !this.entity.isValid()) {
                if (retired != null) {
                    Bukkit.getScheduler().runTask(plugin, retired);
                }
                return false;
            }
            Runnable body = () -> {
                if (this.entity.isDead() || !this.entity.isValid()) {
                    if (retired != null) {
                        retired.run();
                    }
                    return;
                }
                run.run();
            };
            if (delay <= 0L && Bukkit.isPrimaryThread()) {
                body.run();
            } else {
                Bukkit.getScheduler().runTaskLater(plugin, body, Math.max(1L, delay));
            }
            return true;
        }

        @Override
        public ScheduledTask run(Plugin plugin, Consumer<ScheduledTask> task, Runnable retired) {
            return this.runDelayed(plugin, task, retired, 1L);
        }

        @Override
        public ScheduledTask runDelayed(
            Plugin plugin,
            Consumer<ScheduledTask> task,
            Runnable retired,
            long delayTicks
        ) {
            if (delayTicks <= 0L) {
                throw new IllegalArgumentException("Delay ticks may not be <= 0");
            }
            requirePlugin(plugin);
            PaperScheduledTask scheduled = new PaperScheduledTask(plugin, false);
            BukkitTask bukkit = Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (this.entity.isDead() || !this.entity.isValid()) {
                    if (retired != null) {
                        retired.run();
                    }
                    scheduled.cancel();
                    return;
                }
                scheduled.run(task);
            }, delayTicks);
            scheduled.bind(bukkit);
            return scheduled;
        }

        @Override
        public ScheduledTask runAtFixedRate(
            Plugin plugin,
            Consumer<ScheduledTask> task,
            Runnable retired,
            long initialDelayTicks,
            long periodTicks
        ) {
            if (initialDelayTicks <= 0L || periodTicks <= 0L) {
                throw new IllegalArgumentException("Delay and period ticks may not be <= 0");
            }
            requirePlugin(plugin);
            PaperScheduledTask scheduled = new PaperScheduledTask(plugin, true);
            BukkitTask bukkit = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                if (this.entity.isDead() || !this.entity.isValid()) {
                    if (retired != null) {
                        retired.run();
                    }
                    scheduled.cancel();
                    return;
                }
                scheduled.run(task);
            }, initialDelayTicks, periodTicks);
            scheduled.bind(bukkit);
            return scheduled;
        }
    }
}
