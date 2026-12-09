/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.player;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** Production coordinator wiring {@link CommandExecutionContract} and {@link ReloadVersionCoordinator}
 * into server command execution and datapack/resource reloads. Tracks real command outcomes,
 * pins command flights to the active reload epoch, and switches reload bundles atomically at
 * safe points without mixing pre-reload and post-reload rules. */
public final class PlayerCommandReloadRuntime {

    /** Active command execution pinned to a reload bundle epoch. */
    public record CommandFlight(String commandId, long reloadEpoch, boolean permissionGranted) {
    }

    private static final ReloadVersionCoordinator RELOAD_COORDINATOR =
        new ReloadVersionCoordinator(new ReloadVersionCoordinator.Bundle(1L, 1L, 1L, 1L));
    private static final CommandExecutionContract COMMAND_CONTRACT = new CommandExecutionContract();

    private static final AtomicLong COMMAND_SEQ = new AtomicLong();
    private static final AtomicLong RELOAD_ATTEMPTS = new AtomicLong();
    private static final AtomicLong RELOAD_COMMITTED = new AtomicLong();
    private static final AtomicLong RELOAD_FAILED = new AtomicLong();
    private static final AtomicLong STALE_COMMAND_COMPLETIONS = new AtomicLong();

    private PlayerCommandReloadRuntime() {
    }

    /** Pins a command dispatch to the current reload bundle epoch. */
    public static CommandFlight beginCommand(String rawCommand, boolean permissionGranted) {
        if (!KernelSettings.entityParallel()) {
            return null;
        }
        long epoch = RELOAD_COORDINATOR.beginFlight();
        String id = "cmd-" + COMMAND_SEQ.incrementAndGet();
        return new CommandFlight(id, epoch, permissionGranted);
    }

    /** Completes a command flight with its honest execution outcome and releases its reload pin. */
    public static CommandExecutionContract.State endCommand(CommandFlight flight, boolean succeeded) {
        if (flight == null) {
            return null;
        }
        boolean currentEpoch = RELOAD_COORDINATOR.completeFlight(flight.reloadEpoch());
        if (!currentEpoch) {
            STALE_COMMAND_COMPLETIONS.incrementAndGet();
        }
        CommandExecutionContract.Command cmd = new CommandExecutionContract.Command(
            flight.commandId(), "command.execute", List.of("exec"));
        if (!flight.permissionGranted()) {
            return COMMAND_CONTRACT.execute(cmd, false);
        }
        if (succeeded) {
            return COMMAND_CONTRACT.execute(cmd, true);
        }
        CommandExecutionContract.Ticket ticket = COMMAND_CONTRACT.submitAsync(cmd);
        return COMMAND_CONTRACT.complete(ticket, false);
    }

    /** Records start of a server reloadResources operation. */
    public static long noteReloadBegin() {
        RELOAD_ATTEMPTS.incrementAndGet();
        return RELOAD_COORDINATOR.bundleEpoch();
    }

    /** Publishes the next reload bundle atomically at the safe point when reload succeeds; preserves
     * the prior bundle intact when reload fails. */
    public static ReloadVersionCoordinator.SwitchResult finishReloadSafePoint(boolean succeeded) {
        if (!succeeded) {
            RELOAD_FAILED.incrementAndGet();
            return new ReloadVersionCoordinator.SwitchResult(false,
                RELOAD_COORDINATOR.bundleEpoch(), "reload-failed");
        }
        ReloadVersionCoordinator.Bundle cur = RELOAD_COORDINATOR.bundle();
        ReloadVersionCoordinator.Bundle next = new ReloadVersionCoordinator.Bundle(
            cur.registryEpoch() + 1L, cur.datapackVersion() + 1L,
            cur.capabilityEpoch() + 1L, cur.planEpoch() + 1L);
        ReloadVersionCoordinator.SwitchResult result = RELOAD_COORDINATOR.switchAtSafePoint(next);
        if (result.switched()) {
            RELOAD_COMMITTED.incrementAndGet();
            io.izzel.arclight.common.prts.kernel.domain.tick.NaturalSpawnerParallelRuntime
                .invalidateSpawnCostCache();
        }
        return result;
    }

    public static ReloadVersionCoordinator reloadCoordinator() {
        return RELOAD_COORDINATOR;
    }

    public static CommandExecutionContract commandContract() {
        return COMMAND_CONTRACT;
    }

    public static long reloadAttempts() {
        return RELOAD_ATTEMPTS.get();
    }

    public static long reloadCommitted() {
        return RELOAD_COMMITTED.get();
    }

    public static long reloadFailed() {
        return RELOAD_FAILED.get();
    }

    public static long staleCommandCompletions() {
        return STALE_COMMAND_COMPLETIONS.get();
    }
}
