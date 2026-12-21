/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.observe;

import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.commit.CommitController;
import io.izzel.arclight.common.prts.kernel.commit.CommitLog;
import io.izzel.arclight.common.prts.kernel.commit.CommitReservation;
import io.izzel.arclight.common.prts.kernel.commit.EffectStore;
import io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.plan.TickPlan;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Commit chain, controller disposition, world unload, and reset composition formatters for KernelReadings. */
final class KernelCommitReadings {

    private KernelCommitReadings() {
    }

    static void versionedFace(List<String> lines, CommitLog commits) {
        KernelSettings.ProductCommit declared = KernelSettings.productCommit();
        EffectStore effects = commits.effects();
        KernelReadings.add(lines, "product.commit.observation_only", 1);
        KernelReadings.add(lines, "product.commit.enabled", declared.enabled() ? 1 : 0);
        KernelReadings.add(lines, "product.commit.executable", declared.executable() ? 1 : 0);
        KernelReadings.add(lines, "product.commit.schema_version", declared.schemaVersion());
        KernelReadings.add(lines, "product.commit.effect_capacity_bytes", declared.effectCapacityBytes());
        KernelReadings.add(lines, "product.commit.effect_capacity_records", declared.effectCapacityRecords());
        KernelReadings.add(lines, "product.commit.effect_records", effects == null ? 0 : effects.records());
        KernelReadings.add(lines, "product.commit.effect_bytes", effects == null ? 0 : effects.bytes());
        KernelReadings.add(lines, "product.commit.effect_reserved_bytes", effects == null ? 0 : effects.reservedBytes());
        KernelReadings.add(lines, "product.commit.effect_pins", effects == null ? 0 : effects.pins());
        KernelReadings.add(lines, "product.commit.effect_evicted", effects == null ? 0L : effects.evicted());
        KernelReadings.add(lines, "product.commit.effect_missing", effects == null ? 0L : effects.missing());
        KernelReadings.add(lines, "product.commit.typed_stored", commits.typedStored());
        KernelReadings.add(lines, "product.commit.typed_refused", commits.typedRefused());
        KernelReadings.add(lines, "product.commit.identity_collisions", commits.identityCollisions());
        KernelReadings.add(lines, "product.commit.effect_missing_steps", commits.effectMissingSteps());
        KernelReadings.add(lines, "product.commit.reserved_slots", commits.reservedSlots());
        KernelReadings.add(lines, "product.commit.reservation_refusals", commits.reservationRefusals());
        KernelReadings.add(lines, "product.commit.refusal", declared.refusal().isEmpty() ? "-" : declared.refusal());
        KernelReadings.add(lines, "product.commit.store_wiring", effects == null ? "NOT_WIRED" : "BOUND");
        KernelReadings.add(lines, "product.commit.effect_capacity_reserved_bytes",
            effects == null ? 0 : effects.capacityReservedBytes());
        KernelReadings.add(lines, "product.commit.effect_capacity_reserved_records",
            effects == null ? 0 : effects.capacityReservedRecords());
        KernelReadings.add(lines, "product.commit.effect_capacity_slots", effects == null ? 0 : effects.capacitySlots());
        KernelReadings.add(lines, "product.commit.effect_foreign_handles", effects == null ? 0L : effects.foreignHandles());
        KernelReadings.add(lines, "product.commit.effect_integrity_faults", effects == null ? 0L : effects.integrityFaults());
        KernelReadings.add(lines, "product.commit.effect_state",
            effects == null ? "NOT_WIRED" : (effects.halted() ? "HALTED" : "OK"));
    }

    /** The face of the commit controller. With none bound every key of it reads zero, a dash or
     * NOT_WIRED, and the publish action column says what the controller would run. Being bound and
     * being able to run are two columns: a bound controller with no action reads executable zero. */
    static void controllerFace(List<String> lines, KernelModule module, CommitLog commits,
                                       EffectStore effects) {
        CommitController controller = module.commitController();
        CommitReservation reservations = controller == null ? null : controller.reservations();
        KernelReadings.add(lines, "product.commit.controller_wiring", module.commitControllerWiring());
        KernelReadings.add(lines, "product.commit.controller_publisher",
            controller == null ? "NONE" : controller.publisherWiring());
        KernelReadings.add(lines, "product.commit.controller_executable",
            controller != null && controller.executable() ? 1 : 0);
        KernelReadings.add(lines, "product.commit.controller_owner",
            reservations == null ? "-" : reservations.controller().ownerId());
        // Where the owner of a chain is read: the thread the host bound, by the site it was bound
        // with and never by the name of a thread. Both columns read while nothing is bound.
        KernelReadings.add(lines, "product.commit.owner_thread_bound", module.commitOwnerThreadBound() ? 1 : 0);
        KernelReadings.add(lines, "product.commit.owner_thread",
            module.commitOwnerThreadBound() ? module.commitOwnerSite() : "-");
        // Where that identity is read from, and what the host answered when it was asked: the thread
        // it names is the owner, and a tick that arrives on another thread is counted, not accepted.
        KernelReadings.add(lines, "product.commit.owner_thread_source", KernelModule.HOST_OWNER_THREAD_SOURCE);
        KernelReadings.add(lines, "product.commit.owner_thread_id", module.commitOwnerThreadId());
        KernelReadings.add(lines, "product.commit.owner_thread_named", module.commitOwnerThreadNamed());
        KernelReadings.add(lines, "product.commit.owner_thread_mismatches",
            module.commitOwnerThreadMismatches());
        // What one install did: the piece that refused it, the identity of the chain it took, and how
        // often the host asked. A chain is taken at most once, so the calls answer for the retries.
        KernelReadings.add(lines, "product.commit.adoption_calls", module.commitAdoptionCalls());
        KernelReadings.add(lines, "product.commit.binding_refusal",
            module.commitBindingRefusal().isEmpty() ? "-" : module.commitBindingRefusal());
        KernelReadings.add(lines, "product.commit.binding_log_lifetime", module.commitBindingLogLifetime());
        KernelReadings.add(lines, "product.commit.binding_store_id", module.commitBindingStoreId());
        KernelReadings.add(lines, "product.commit.binding_chain_log", module.commitChainIsTheOneLog() ? 1 : 0);
        KernelReadings.add(lines, "product.commit.binding_order_source",
            module.commitOrderSourceBound() ? 1 : 0);
        KernelReadings.add(lines, "product.commit.controller_reset_epoch", controller == null ? 0L : controller.epoch());
        // The freeze the module sealed: its own plan sequence, how many places it accepted, and the
        // named state of a producer that never sealed one. A table that is not wired reads its state
        // and not a zero entry count that could be mistaken for a verified freeze.
        FrozenDeclarations declarations = module.declarations();
        KernelReadings.add(lines, "product.commit.declaration_state", declarations.state());
        KernelReadings.add(lines, "product.commit.declaration_plan", declarations.planSequence());
        KernelReadings.add(lines, "product.commit.declaration_entries", declarations.size());
        KernelReadings.add(lines, "product.commit.declaration_digest", Long.toHexString(declarations.digest()));
        KernelReadings.add(lines, "product.commit.declaration_refusal",
            module.declarationRefusal().isEmpty() ? "-" : module.declarationRefusal());
        KernelReadings.add(lines, "product.commit.declarations_sealed", module.declarationsSealed());
        KernelReadings.add(lines, "product.commit.declaration_refusals", module.declarationRefusals());
        // The freeze the table belongs to: its lifecycle key and its own generation, which is not
        // the plan counter, plus what the bounded retention kept and had to give up.
        KernelReadings.add(lines, "product.commit.declaration_freeze", module.declarationFreeze());
        KernelReadings.add(lines, "product.commit.declaration_generation", module.declarationGeneration());
        KernelReadings.add(lines, "product.commit.declaration_snapshots", module.declarationSnapshotsRetained());
        KernelReadings.add(lines, "product.commit.declaration_snapshots_retired", module.declarationSnapshotsRetired());
        KernelReadings.add(lines, "product.commit.declaration_snapshots_evicted", module.declarationSnapshotsEvicted());
        KernelReadings.add(lines, "product.commit.declaration_snapshots_withheld", module.declarationSnapshotsWithheld());
        KernelReadings.add(lines, "product.commit.witness_refusals",
            reservations == null ? 0L : reservations.witnessRefusals());
        KernelReadings.add(lines, "product.commit.drift_refusals",
            reservations == null ? 0L : reservations.driftRefusals());
        KernelReadings.add(lines, "product.commit.controller_reset_pending", module.commitResetPending() ? 1 : 0);
        KernelReadings.add(lines, "product.commit.submits", controller == null ? 0L : controller.submits());
        KernelReadings.add(lines, "product.commit.not_wired_refusals",
            controller == null ? 0L : controller.notWiredRefusals());
        KernelReadings.add(lines, "product.commit.supplier_calls", controller == null ? 0L : controller.supplierCalls());
        KernelReadings.add(lines, "product.commit.reserve_success",
            reservations == null ? 0L : reservations.reserveSuccess());
        KernelReadings.add(lines, "product.commit.finalized", reservations == null ? 0L : reservations.finalized());
        KernelReadings.add(lines, "product.commit.released_total",
            reservations == null ? 0L : reservations.releasedCount());
        KernelReadings.add(lines, "product.commit.outstanding", reservations == null ? 0 : reservations.outstanding());
        KernelReadings.add(lines, "product.commit.publishing", reservations == null ? 0 : reservations.publishing());
        KernelReadings.add(lines, "product.commit.pending_dispositions",
            reservations == null ? "-" : pendingDispositions(reservations));
        KernelReadings.add(lines, "product.commit.pending", reservations == null ? 0 : reservations.pendingCount());
        KernelReadings.add(lines, "product.commit.attention",
            reservations != null && reservations.pendingCount() > 0 ? 1 : 0);
        // What the adopted chain holds, column by column: the reservations it took, the lines it
        // ended, the ones it gave back and the ones still in flight, next to the room and the ring
        // slots of the same chain. The boolean at the end is derived from those columns and is never
        // read instead of them, and it reads a dash while no chain is adopted: there is nothing whose
        // balance could hold.
        KernelReadings.add(lines, "product.commit.chain_reserved",
            reservations == null ? 0L : reservations.reserveSuccess());
        KernelReadings.add(lines, "product.commit.chain_finalized",
            reservations == null ? 0L : reservations.finalized());
        KernelReadings.add(lines, "product.commit.chain_released",
            reservations == null ? 0L : reservations.releasedCount());
        KernelReadings.add(lines, "product.commit.chain_in_flight",
            reservations == null ? 0 : reservations.outstanding());
        KernelReadings.add(lines, "product.commit.chain_capacity_reserved",
            effects == null ? 0L : effects.capacityReserved());
        KernelReadings.add(lines, "product.commit.chain_capacity_finalized",
            effects == null ? 0L : effects.capacityFinalized());
        KernelReadings.add(lines, "product.commit.chain_capacity_released",
            effects == null ? 0L : effects.capacityReleased());
        KernelReadings.add(lines, "product.commit.chain_log_taken", commits.reservationsTaken());
        KernelReadings.add(lines, "product.commit.chain_log_consumed", commits.reservationsConsumed());
        KernelReadings.add(lines, "product.commit.chain_log_released", commits.reservationsReleased());
        KernelReadings.add(lines, "product.commit.chain_conservation",
            chainConservation(commits, reservations, effects));
        KernelReadings.add(lines, "product.commit.ledger_evicted",
            reservations == null ? 0L : reservations.ledgerEvicted());
        KernelReadings.add(lines, "product.commit.state_entries", reservations == null ? 0 : reservations.stateEntries());
        KernelReadings.add(lines, "product.commit.finished_entries",
            reservations == null ? 0 : reservations.finishedEntries());
        KernelReadings.add(lines, "product.commit.closed", reservations == null || !reservations.closed() ? 0 : 1);
        // What the newest close of the chain did. A second close gives back nothing and leaves the
        // items that may have run, with their room, exactly where they were.
        KernelReadings.add(lines, "product.commit.close_calls", module.commitCloseCalls());
        KernelReadings.add(lines, "product.commit.close_given_back", module.commitCloseGivenBack());
        KernelReadings.add(lines, "product.commit.close_unrecorded", module.commitCloseUnrecorded());
        KernelReadings.add(lines, "product.commit.close_publishing", module.commitClosePublishing());
        KernelReadings.add(lines, "product.commit.publish_refusals",
            reservations == null ? 0L : reservations.publishRefusals());
        KernelReadings.add(lines, "product.commit.refused_starts", controller == null ? 0L : controller.refusedStarts());
        KernelReadings.add(lines, "product.commit.module_reset_pending", module.commitResetPending() ? 1 : 0);
        KernelReadings.add(lines, "product.commit.published_total",
            reservations == null ? 0L : reservations.publishedTotal());
        KernelReadings.add(lines, "product.commit.partial_total", reservations == null ? 0L : reservations.partialTotal());
        KernelReadings.add(lines, "product.commit.failed_total", reservations == null ? 0L : reservations.failedTotal());
        KernelReadings.add(lines, "product.commit.published_units", reservations == null ? 0L : reservations.unitTotal());
        KernelReadings.add(lines, "product.commit.partial_units", reservations == null ? 0L : reservations.partialUnits());
        KernelReadings.add(lines, "product.commit.failed_units", reservations == null ? 0L : reservations.failedUnits());
        KernelReadings.add(lines, "product.commit.conservation",
            reservations == null || reservations.conservationHolds() ? 1 : 0);
        KernelReadings.add(lines, "product.commit.double_finalize",
            reservations == null ? 0L : reservations.doubleFinalize());
        KernelReadings.add(lines, "product.commit.unknown_ticket",
            reservations == null ? 0L : reservations.unknownTicket());
        KernelReadings.add(lines, "product.commit.stale_refusals", reservations == null ? 0L : reservations.staleRefusals());
        KernelReadings.add(lines, "product.commit.cross_log_refusals",
            reservations == null ? 0L : reservations.crossLogRefusals());
        KernelReadings.add(lines, "product.commit.off_thread_refusals", reservations == null ? 0L
            : reservations.offThreadRefusals() + (controller == null ? 0L : controller.resetOffThread()));
        KernelReadings.add(lines, "product.commit.reserve_refusals",
            reservations == null ? 0L : reservations.reservationRefusals());
        KernelReadings.add(lines, "product.commit.request_refusals",
            reservations == null ? 0L : reservations.requestRefusals());
        KernelReadings.add(lines, "product.commit.reset_voided", reservations == null ? 0L : reservations.resetVoided());
        KernelReadings.add(lines, "product.commit.reset_during_publish",
            controller == null ? 0L : controller.resetWhilePublishing());
        KernelReadings.add(lines, "product.commit.reset_reentrant_refusals",
            controller == null ? 0L : controller.resetReentrantRefusals());
        KernelReadings.add(lines, "product.commit.reset_pending_dispositions",
            controller == null ? 0L : controller.resetPendingDispositions());
        KernelReadings.add(lines, "product.commit.reset_handoffs", controller == null ? 0L : controller.resetHandOffs());
        // The requests that came in through the one request entry of the module, where the newest one
        // came from, and how many of them had to be handed to the owner safe point first. Whether the
        // host drives them at all is its own column, and in this build it says NOT_WIRED.
        KernelReadings.add(lines, "product.commit.reset_requests", module.commitResetRequests());
        KernelReadings.add(lines, "product.commit.reset_hand_offs", module.commitResetHandOffs());
        KernelReadings.add(lines, "product.commit.reset_source",
            module.commitResetSource().isEmpty() ? "-" : module.commitResetSource());
        // One closed refusal is counted where it happened: by the controller when it was asked at a
        // safe point, and by the mailbox when a request arrived after the close was already visible.
        KernelReadings.add(lines, "product.commit.reset_closed_refusals",
            (controller == null ? 0L : controller.resetClosedRefusals())
                + module.commitResetClosedRefusals());
        KernelReadings.add(lines, "product.commit.host_drive_wiring", module.commitHostDriveWiring());
        KernelReadings.add(lines, "product.commit.resets", controller == null ? 0L : controller.resets());
        KernelReadings.add(lines, "product.commit.resets_deferred",
            controller == null ? 0L : controller.deferredResets());
        // What a request from another thread is: one entry in a bounded queue the owner answers at a
        // safe point, the bound that queue refuses over, and the fact that the host calls none of it.
        // The depth and the sources of one row come out of the same read of the queue: a safe point
        // running between two reads would otherwise print a depth its own list does not account for.
        List<String> queued = module.resetQueueSources();
        KernelReadings.add(lines, "product.commit.reset_queued", queued.size());
        KernelReadings.add(lines, "product.commit.reset_queue_capacity", KernelModule.resetQueueCapacity());
        KernelReadings.add(lines, "product.commit.reset_queue_refusals", module.commitResetQueueRefusals());
        KernelReadings.add(lines, "product.commit.reset_queue_sources",
            queued.isEmpty() ? "-" : String.join(",", queued));
        KernelReadings.add(lines, "product.commit.safe_point_wiring", module.commitHostDriveWiring());
        KernelReadings.add(lines, "product.commit.safe_point_entry", KernelModule.HOST_SAFE_POINT_ENTRY);
        KernelReadings.add(lines, "product.commit.safe_point_calls", module.commitSafePointCalls());
        // The two sessions a whole reset can be asked for on a real path, each named by its own entry,
        // and what the newest request reads back as: source, the thread it was made on, the thread the
        // safe point answered it on, the generation that carried it, and the result.
        KernelReadings.add(lines, "product.commit.reset_entry_command", KernelModule.HOST_COMMAND_RESET_SOURCE);
        KernelReadings.add(lines, "product.commit.reset_entry_reload", KernelModule.HOST_RELOAD_RESET_SOURCE);
        KernelReadings.add(lines, "product.commit.reset_trace", module.commitResetTrace());
        KernelReadings.add(lines, "product.commit.reset_trace_cross_thread",
            module.commitResetCrossedThreads() ? 1 : 0);
        // What a close sealed: an item whose side effect ran and whose line is not written is not a
        // cleanup at exit - it keeps its room and its identity, and the owner disposes of it or it
        // stays readable. The gate columns say whether new work is taken while one is owed.
        KernelReadings.add(lines, "product.commit.chain_sealed", module.commitChainSealed() ? 1 : 0);
        KernelReadings.add(lines, "product.commit.chain_sealed_count", module.commitSealedCount());
        KernelReadings.add(lines, "product.commit.chain_sealed_turn", module.commitSealedTurn());
        KernelReadings.add(lines, "product.commit.chain_sealed_identities", sealedIdentities(module));
        KernelReadings.add(lines, "product.commit.chain_dispositions", chainDispositions(module));
        KernelReadings.add(lines, "product.commit.seal_discards", module.commitSealDiscards());
        KernelReadings.add(lines, "product.commit.disposition_count",
            controller == null ? 0 : controller.dispositionCount());
        KernelReadings.add(lines, "product.commit.disposition_gate_refusals",
            controller == null ? 0L : controller.dispositionGateRefusals());
        KernelReadings.add(lines, "product.commit.disposition_gate_reason",
            controller == null ? "not-wired" : (controller.acceptingNewWork() ? "accepting"
                : controller.dispositionGateReason()));
        KernelReadings.add(lines, "product.commit.disposition_gate", controller != null && !controller
            .acceptingNewWork() ? 1 : 0);
        KernelReadings.add(lines, "product.commit.accepting_new_work",
            controller != null && controller.acceptingNewWork() ? 1 : 0);
        KernelReadings.add(lines, "product.commit.reset_composition", resetComposition(module));
        KernelReadings.add(lines, "product.commit.close_entry", KernelModule.HOST_CLOSE_ENTRY);
        // What the stopping path flushed per world through the four step set, in the order the host
        // carried the worlds, and which of the two stop entries came first in this run.
        KernelReadings.add(lines, "product.commit.stop_flush_sessions", module.commitStopFlushSessions());
        KernelReadings.add(lines, "product.commit.stop_flush_worlds", stopFlushWorlds(module));
        KernelReadings.add(lines, "product.commit.stop_flush_rows", stopFlushRows(module));
        KernelReadings.add(lines, "product.commit.stop_flush_steps", stopFlushSteps(module));
        KernelReadings.add(lines, "product.commit.stop_flush_ordered", module.commitStopFlushOrdered());
        KernelReadings.add(lines, "product.commit.stop_flush_refusals", module.commitStopFlushRefusals());
        KernelReadings.add(lines, "product.commit.stop_flush_refusal",
            module.commitStopFlushRefusal().isEmpty() ? "-" : module.commitStopFlushRefusal());
        KernelReadings.add(lines, "product.commit.stop_flush_order", module.commitStopFlushOrder());
        // What the host delivered when it unloaded a world: the wiring that records the deliveries, the
        // sources that actually appeared (the path that raised each one, never a constant), the two
        // paths counted apart, one cell per world of the stop, and what the delivery took back. The
        // close record carries no delivery bit; this is the family that does, and a world nothing
        // reached reads NEVER_RUN rather than a zero.
        KernelReadings.add(lines, "product.unload.wiring", module.unloadWiring());
        KernelReadings.add(lines, "product.unload.source", unloadSources(module));
        KernelReadings.add(lines, "product.unload.posts.platform", module.unloadPlatformPosts());
        KernelReadings.add(lines, "product.unload.posts.host_remove", module.unloadHostRemovePosts());
        KernelReadings.add(lines, "product.unload.walk_calls", "NOT_EXECUTABLE");
        KernelReadings.add(lines, "product.unload.stop_entry", module.unloadStopEntry() == 0L ? "NEVER_RUN"
            : Long.toString(module.unloadStopEntry()));
        KernelReadings.add(lines, "product.unload.deliveries", module.unloadDeliveries().size());
        KernelReadings.add(lines, "product.unload.duplicates", module.unloadDuplicates());
        KernelReadings.add(lines, "product.unload.epoch_advances", module.unloadEpochAdvances());
        KernelReadings.add(lines, "product.unload.token_reclaims", module.unloadTokenReclaims());
        KernelReadings.add(lines, "product.unload.max_per_world", unloadMaxPerWorld(module));
        KernelReadings.add(lines, "product.unload.counts", unloadCounts(module));
        KernelReadings.add(lines, "product.unload.rows", unloadWorldCells(module));
        KernelReadings.add(lines, "product.commit.terminal_ledger_entries",
            reservations == null ? 0 : reservations.terminalLedger().size());
        KernelReadings.add(lines, "product.commit.terminal_ledger", terminalLedger(reservations));
        KernelReadings.add(lines, "product.commit.effect_unresolved_terminals",
            effects == null ? 0 : effects.unresolvedTerminals().size());
    }

    /** Whether the three balances of one adopted chain hold at once: every reservation taken is
     * finalized, given back or still in flight; every room slot handed out is finalized, given back
     * or still held; and every ring slot taken is consumed, released or still reserved. A dash means
     * no chain is adopted, so there is no balance to read. */
    private static String chainConservation(CommitLog commits, CommitReservation reservations,
                                            EffectStore effects) {
        if (reservations == null) {
            return "-";
        }
        boolean linesHold = reservations.reserveSuccess()
            == reservations.finalized() + reservations.releasedCount() + reservations.outstanding();
        boolean roomHolds = effects == null || (long) effects.capacitySlots()
            == effects.capacityReserved() - effects.capacityFinalized() - effects.capacityReleased();
        boolean slotsHold = commits.reservedSlots()
            == commits.reservationsTaken() - commits.reservationsConsumed()
            - commits.reservationsReleased();
        return linesHold && roomHolds && slotsHold ? "1" : "0";
    }

    /** The items whose side effect has run and whose terminal line is not written: the ticket, the
     * refusal it waits on and how often it was tried. A dash means nothing waits. */
    private static String pendingDispositions(CommitReservation reservations) {
        if (reservations.pendingDispositions().isEmpty()) {
            return "-";
        }
        StringBuilder builder = new StringBuilder();
        for (CommitReservation.Pending pending : reservations.pendingDispositions()) {
            if (builder.length() > 0) {
                builder.append(",");
            }
            builder.append(pending.ticketId()).append(':').append(pending.code()).append(':')
                .append(pending.diagnostic()).append(':').append(pending.attempts());
        }
        return builder.toString();
    }

    /** The identity a diagnostic reads a sealed item back by: the ticket it must hand a line to, why
     * the line is not written, and how many items are still owed under the seal. */
    private static String stopFlushWorlds(KernelModule module) {
        List<String> worlds = module.commitStopFlushWorlds();
        return worlds.isEmpty() ? "-" : String.join(",", worlds);
    }

    /** One cell per world the stopping path carried: the row of a world a delivery reached, and
     * NEVER_RUN for a world of that set nothing reached. Every world the stopping entry walked has a
     * flush row, the refused ones included, so this set is the set the entry named. */
    private static String unloadWorldCells(KernelModule module) {
        List<KernelModule.WorldUnloadDelivery> rows = module.unloadDeliveries();
        List<String> cells = new ArrayList<>();
        List<String> named = new ArrayList<>();
        for (KernelModule.WorldUnloadDelivery row : rows) {
            named.add(row.worldId());
            cells.add(row.row());
        }
        for (KernelModule.WorldStopFlush flush : module.commitStopFlushRows()) {
            if (!named.contains(flush.worldId())) {
                named.add(flush.worldId());
                cells.add("world=" + flush.worldId() + "|delivery=NEVER_RUN");
            }
        }
        return cells.isEmpty() ? "-" : String.join(";", cells);
    }

    /** How many deliveries each world of the stop took. A world that took none is carried with a zero
     * count of deliveries: that is the count of an event, which the criterion asks for, and not one of
     * the cells that must be named when they cannot be filled. */
    private static String unloadCounts(KernelModule module) {
        List<KernelModule.WorldUnloadDelivery> rows = module.unloadDeliveries();
        List<String> counted = new ArrayList<>();
        List<String> parts = new ArrayList<>();
        for (KernelModule.WorldUnloadDelivery row : rows) {
            if (!counted.contains(row.worldId())) {
                counted.add(row.worldId());
                parts.add(row.worldId() + '=' + deliveriesOf(rows, row.worldId()));
            }
        }
        for (KernelModule.WorldStopFlush flush : module.commitStopFlushRows()) {
            if (!counted.contains(flush.worldId())) {
                counted.add(flush.worldId());
                parts.add(flush.worldId() + "=0");
            }
        }
        return parts.isEmpty() ? "-" : String.join(",", parts);
    }

    private static int deliveriesOf(List<KernelModule.WorldUnloadDelivery> rows, String worldId) {
        int count = 0;
        for (KernelModule.WorldUnloadDelivery row : rows) {
            if (row.worldId().equals(worldId)) {
                count++;
            }
        }
        return count;
    }

    /** The most rows one world carries in one stop entry: at most one is the criterion, so a repeat
     * moves this column and the run that produced it is the run that failed. */
    /** The sources of the deliveries recorded so far: the closed set that appeared, in the order the
     * rows name them, or NEVER_RUN while no delivery named any. */
    private static String unloadSources(KernelModule module) {
        List<String> seen = new ArrayList<>();
        for (KernelModule.WorldUnloadDelivery row : module.unloadDeliveries()) {
            if (!seen.contains(row.source())) {
                seen.add(row.source());
            }
        }
        return seen.isEmpty() ? "NEVER_RUN" : String.join(",", seen);
    }

    private static String unloadMaxPerWorld(KernelModule module) {
        return module.unloadDeliveries().isEmpty() ? "-" : Long.toString(module.unloadMaxPerWorld());
    }

    /** One row per world the stopping path flushed: the world, the generation it held when its
     * dispatch stopped, what the flush landed and what the reclaim took back, and the four step
     * stamps of that session. */
    private static String stopFlushRows(KernelModule module) {
        List<KernelModule.WorldStopFlush> rows = module.commitStopFlushRows();
        if (rows.isEmpty()) {
            return "-";
        }
        StringBuilder builder = new StringBuilder();
        for (KernelModule.WorldStopFlush row : rows) {
            if (builder.length() > 0) {
                builder.append(",");
            }
            builder.append(row.worldId()).append(':').append(row.worldEpoch()).append(':')
                .append(row.flushed()).append(':').append(row.reclaimed()).append(':')
                .append(row.steps());
        }
        return builder.toString();
    }

    private static String stopFlushSteps(KernelModule module) {
        List<KernelModule.WorldStopFlush> rows = module.commitStopFlushRows();
        return rows.isEmpty() ? "-" : rows.get(rows.size() - 1).steps();
    }

    private static String sealedIdentities(KernelModule module) {
        List<KernelModule.Disposition> items = module.commitSealedIdentities();
        if (items.isEmpty()) {
            return "-";
        }
        StringBuilder builder = new StringBuilder();
        for (KernelModule.Disposition item : items) {
            if (builder.length() > 0) {
                builder.append(",");
            }
            builder.append(item.ticketId()).append(':').append(item.step()).append(':')
                .append(item.code() == null ? "-" : item.code()).append(':')
                .append(item.diagnostic()).append(':').append(item.stillOwed());
        }
        return builder.toString();
    }

    /** What the chain holds for a disposition right now, sealed or not: the same identity, read from
     * the holder that carries the item rather than from the close that sealed it. */
    private static String chainDispositions(KernelModule module) {
        List<KernelModule.Disposition> items = module.commitChainDispositions();
        if (items.isEmpty()) {
            return "-";
        }
        StringBuilder builder = new StringBuilder();
        for (KernelModule.Disposition item : items) {
            if (builder.length() > 0) {
                builder.append(",");
            }
            builder.append(item.ticketId()).append(':')
                .append(item.code() == null ? "-" : item.code()).append(':')
                .append(item.diagnostic());
        }
        return builder.toString();
    }

    /** What a reset does inside the chain of this module: open, closed with nothing owed, or closed
     * with an item still waiting for its line. */
    private static String resetComposition(KernelModule module) {
        KernelModule.ResetComposition composition = module.describeResetComposition();
        return composition.blockedBy() + ":owe=" + composition.dispositionOwed() + ":clear="
            + (composition.clearAllowed() ? 1 : 0) + ":accepting="
            + (composition.acceptsWork() ? 1 : 0) + ":owedAtSafePoint="
            + (composition.owedAtSafePoint() ? 1 : 0);
    }

    private static String terminalLedger(CommitReservation reservations) {
        if (reservations == null || reservations.terminalLedger().isEmpty()) {
            return "-";
        }
        StringBuilder builder = new StringBuilder();
        for (CommitReservation.TerminalEntry entry : reservations.terminalLedger()) {
            if (builder.length() > 0) {
                builder.append(",");
            }
            builder.append(entry.ticketId()).append(':').append(entry.state()).append(':')
                .append(entry.unitCount());
        }
        return builder.toString();
    }

    static String joinIds(List<Long> ids) {
        if (ids.isEmpty()) {
            return "-";
        }
        StringBuilder builder = new StringBuilder();
        for (Long id : ids) {
            if (builder.length() > 0) {
                builder.append(",");
            }
            builder.append(id);
        }
        return builder.toString();
    }

    static String commitOrderText(TickPlan plan) {
        if (plan.commitOrder().isEmpty()) {
            return "-";
        }
        StringBuilder builder = new StringBuilder();
        for (TickPlan.CommitStep step : plan.commitOrder()) {
            if (builder.length() > 0) {
                builder.append(",");
            }
            builder.append(step.position()).append(":").append(KernelReadings.safe(step.worldId())).append("/")
                .append(KernelReadings.safe(step.domainId())).append(step.intent() ? "#intent" : "");
        }
        return builder.toString();
    }

    static String modesText(TickPlan plan) {
        if (plan.domainModes().isEmpty()) {
            return "-";
        }
        StringBuilder builder = new StringBuilder();
        for (TickPlan.DomainMode mode : plan.domainModes()) {
            if (builder.length() > 0) {
                builder.append(",");
            }
            builder.append(KernelReadings.safe(mode.worldId())).append("/").append(KernelReadings.safe(mode.domainId()))
                .append("=").append(mode.mode().name().toLowerCase(Locale.ROOT))
                .append(":").append(mode.reason().name().toLowerCase(Locale.ROOT));
        }
        return builder.toString();
    }

    /** The two states of the budget and the four conditions the control plane judges them by. */
}
