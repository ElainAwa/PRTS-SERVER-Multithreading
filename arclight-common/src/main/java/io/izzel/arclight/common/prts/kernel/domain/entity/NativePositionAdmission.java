/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity;

import io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry;
import io.izzel.arclight.common.prts.kernel.auth.OwnerToken;
import io.izzel.arclight.common.prts.kernel.auth.WriteLevel;
import io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The pre-write admission of one native position write. The writing body already holds the actor's
 * object-domain credential through its body lease; that credential is borrowed and renewed by the
 * write, never minted again and never released here. The section memberships the move leaves and
 * enters, and the directory key an absent or emptied section needs, are acquired with a fresh
 * generation and released after the action. A write is refused before it runs when the borrowed
 * credential is no longer the installed one, when a version slot moved between build and write, or
 * when a reader or another writer holds any requested resource.
 *
 * <p>A setter may re-enter while its own original write runs. Only the same thread's admission for
 * the same installed actor may lend its already-held membership and directory rights to that nested
 * write; another execution of the same site, or another actor, must acquire its own rights and is
 * refused when they overlap. The lending scope releases nothing it borrowed, so the original
 * admission still owns and releases exactly what it acquired.
 */
final class NativePositionAdmission {

    /** The admission chain of one thread; a nested setter borrows from the scope it runs inside. */
    private static final ThreadLocal<Scope> SCOPES = new ThreadLocal<>();

    private static final class Scope {

        private final OwnerRegistry registry;
        private final WriteVersionSlots versions;
        private final OwnerToken actor;
        private final Scope parent;
        private final Map<OwnerRegistry.OwnershipDomain, OwnerToken> held;

        private Scope(OwnerRegistry registry, WriteVersionSlots versions, OwnerToken actor,
                      Scope parent, Map<OwnerRegistry.OwnershipDomain, OwnerToken> held) {
            this.registry = registry;
            this.versions = versions;
            this.actor = actor;
            this.parent = parent;
            this.held = held;
        }

        /** The same registry, version source and installed actor as the one that opened this scope. */
        private boolean covers(OwnerRegistry registry, WriteVersionSlots versions, OwnerToken actor) {
            return this.registry == registry && this.versions == versions
                && this.actor.equals(actor);
        }
    }

    private NativePositionAdmission() {
    }

    static boolean admit(OwnerRegistry registry, WriteVersionSlots versions, OwnerToken actor,
                         EntityMoveResources.Move move, long holdStartTick, long expireTick,
                         Runnable write) {
        return admit(registry, versions, actor, move, holdStartTick, expireTick, () -> true, write);
    }

    static boolean admit(OwnerRegistry registry, WriteVersionSlots versions, OwnerToken actor,
                         EntityMoveResources.Move move, long holdStartTick, long expireTick,
                         java.util.function.BooleanSupplier ready, Runnable write) {
        boolean admitted = admit0(registry, versions, actor, move, holdStartTick, expireTick,
            ready, write);
        if (io.izzel.arclight.common.prts.kernel.commit.UpdateIdentityTrace.on()) {
            String uuid = new java.util.UUID(move.identity().uuidHigh(),
                move.identity().uuidLow()).toString();
            String updateId = move.identity().worldId() + "|" + uuid + "|"
                + move.objectGeneration() + "|" + move.identity().tickCount();
            io.izzel.arclight.common.prts.kernel.commit.UpdateIdentityTrace.line("move", updateId,
                "source=" + move.sourceSectionKey(), "target=" + move.targetSectionKey(),
                "cross=" + (move.sourceSectionKey() != move.targetSectionKey() ? 1 : 0),
                "admitted=" + (admitted ? 1 : 0));
        }
        return admitted;
    }

    private static boolean admit0(OwnerRegistry registry, WriteVersionSlots versions,
                                  OwnerToken actor, EntityMoveResources.Move move,
                                  long holdStartTick, long expireTick,
                                  java.util.function.BooleanSupplier ready, Runnable write) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(versions, "versions");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(move, "move");
        Objects.requireNonNull(write, "write");
        // The body's lease already granted the actor slot; the membership slots are asked the same
        // way the production move gate asks them, so the write point re-reads a carried version.
        versions.refresh(true);
        OwnerRegistry.OwnershipDomain actorKey = EntityMoveResources.entityState(move);
        if (!actor.domain().equals(actorKey) || actor.level() != WriteLevel.OBJECT) {
            return false;
        }
        Optional<OwnerToken> installed = registry.lookup(actor.worldId(), actor.level(),
            actor.domainId());
        if (installed.isEmpty()) {
            return false;
        }
        OwnerToken live = installed.get();
        if (!live.equals(actor) || holdStartTick < actor.holdStartTick()
            || actor.expiredAt(holdStartTick)) {
            return false;
        }
        Scope previous = SCOPES.get();
        Map<OwnerRegistry.OwnershipDomain, OwnerToken> held = new LinkedHashMap<>(5);
        Set<OwnerRegistry.OwnershipDomain> retained = new HashSet<>(5);
        held.put(actorKey, live);
        retained.add(actorKey);
        long freshEpoch = 0L;
        for (OwnerRegistry.OwnershipDomain key : EntityMoveResources.keys(move)) {
            if (key.equals(actorKey)) {
                continue;
            }
            OwnerToken lent = null;
            for (Scope scope = previous; scope != null; scope = scope.parent) {
                if (scope.covers(registry, versions, live)) {
                    lent = scope.held.get(key);
                    if (lent != null) break;
                }
            }
            if (lent != null) {
                // This thread's enclosing admission for the same actor already holds the resource.
                held.put(key, lent);
                retained.add(key);
                continue;
            }
            if (freshEpoch == 0L) {
                freshEpoch = registry.mintEpoch();
            }
            long version = versions.grant(key.worldId(), key.level(), key.domainId());
            held.put(key, new OwnerToken(key.worldId(), key.level(), key.domainId(), freshEpoch,
                version, holdStartTick, expireTick, live.holderKind(), live.holderSiteId(),
                live.planSequence(), live.worldEpoch()));
        }
        Scope scope = new Scope(registry, versions, live, previous, held);
        SCOPES.set(scope);
        try {
            EntityMoveAuthority authority = new EntityMoveAuthority(registry, versions,
                new EntityMoveAuthority.Binding(live.holderSiteId(), live.holderKind(),
                    live.epoch(), live.planSequence(), live.worldEpoch(), holdStartTick,
                    expireTick));
            return authority.admit(new ArrayList<>(held.values()), retained, ready, write)
                == EntityMoveAuthority.Verdict.ADMITTED;
        } finally {
            if (SCOPES.get() == scope) {
                if (previous != null) {
                    SCOPES.set(previous);
                } else {
                    SCOPES.remove();
                }
            }
        }
    }
}
