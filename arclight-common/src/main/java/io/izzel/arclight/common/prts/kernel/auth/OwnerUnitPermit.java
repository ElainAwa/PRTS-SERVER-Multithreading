/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.auth;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.EnumSet;
import java.util.Set;

/** What one owner unit may do on the thread that runs its body: the world it was admitted for and
 * the native surfaces its admitted resources cover. The host is not told the thread is its main
 * thread; each guarded surface asks this permit for the capability it needs and a unit without the
 * capability is refused. */
public final class OwnerUnitPermit {

    public enum Capability {
        ENTITY_STATE,
        CHUNK_DEMAND,
        EVENT_HOST
    }

    private static final EnumSet<Capability> DEFAULT_CAPABILITIES = EnumSet.of(
        Capability.ENTITY_STATE, Capability.CHUNK_DEMAND, Capability.EVENT_HOST);

    private record Unit(String worldId, EnumSet<Capability> capabilities, boolean authorized,
                        String leasedDomain, Unit parent) {
    }

    private static final class Slot {
        Unit unit;
    }

    private static final ThreadLocal<Slot> CURRENT = ThreadLocal.withInitial(Slot::new);

    /** The guarded native surfaces an entity-state ownership covers in this build. Block mutations
     * and GUI opens are deliberately absent: an object-domain unit is not a section right. */
    private static final Set<String> ENTITY_REASONS = Set.of(
        "entity add", "chunk entity get", "entity register", "entity unregister",
        "player tracker clear", "player tracker update", "effect add", "entity track",
        "entity untrack", "loot generate");

    private OwnerUnitPermit() {
    }

    private static Unit currentUnit() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            return (Unit) wt.ownerUnitPermit;
        }
        return CURRENT.get().unit;
    }

    /** Binds the calling thread as one owner unit without any right: nothing passes until a real
     * lease receipt is bound by {@link #bindLease(String)}. Nested scopes push onto the prior
     * frame so inner wave exits never erase an outer multi-world lease. */
    public static void enter(String worldId) {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            Unit prior = (Unit) wt.ownerUnitPermit;
            wt.ownerUnitPermit = new Unit(worldId, DEFAULT_CAPABILITIES, false, "", prior);
        } else {
            Slot slot = CURRENT.get();
            slot.unit = new Unit(worldId, DEFAULT_CAPABILITIES, false, "", slot.unit);
        }
    }

    public static void exit() {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            Unit current = (Unit) wt.ownerUnitPermit;
            wt.ownerUnitPermit = current != null ? current.parent() : null;
        } else {
            Slot slot = CURRENT.get();
            Unit current = slot.unit;
            slot.unit = current != null ? current.parent() : null;
        }
    }

    public static boolean active() {
        return currentUnit() != null;
    }

    /** Binds the admitted object domain after the registry lease and the authority decision were
     * granted; a unit without a bound domain cannot pass a guarded surface. */
    public static void bindLease(String domainId) {
        if (Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt) {
            Unit unit = (Unit) wt.ownerUnitPermit;
            if (unit != null) {
                wt.ownerUnitPermit = new Unit(unit.worldId(), unit.capabilities(), true,
                    domainId == null ? "" : domainId, unit.parent());
            }
            return;
        }
        Slot slot = CURRENT.get();
        Unit unit = slot.unit;
        if (unit != null) {
            slot.unit = new Unit(unit.worldId(), unit.capabilities(), true,
                domainId == null ? "" : domainId, unit.parent());
        }
    }

    public static boolean authorized() {
        Unit unit = currentUnit();
        return unit != null && unit.authorized();
    }

    public static String worldId() {
        Unit unit = currentUnit();
        return unit == null ? "" : unit.worldId();
    }

    /** Returns the bound lease domain of the active owner unit, or empty string if unbound. */
    public static String leasedDomain() {
        Unit unit = currentUnit();
        return unit == null ? "" : unit.leasedDomain();
    }

    /** Whether the calling thread holds an exclusive dimension world-tick lease for {@code level}. */
    public static boolean hasWorldTickLease(Object level) {
        Unit unit = currentUnit();
        return unit != null && unit.authorized()
            && unit.leasedDomain().equals("world-tick:" + unit.worldId())
            && worldOf(level, unit);
    }

    private static boolean isHostPumpedWorkerLease(String lease) {
        return lease.startsWith("entity-region-batch:")
            || lease.startsWith("mod-topo:")
            || lease.startsWith("mod-lane:")
            || lease.startsWith("be-component:")
            || lease.startsWith("tick-island:")
            || lease.startsWith("tick-wave:")
            || lease.startsWith("fluid-color:")
            || lease.startsWith("fluid-dag:")
            || lease.startsWith("random-chunk:")
            || lease.startsWith("plugin-lane:");
    }

    /** Whether the calling thread holds a host-pumped parallel wave lease whose side effects can
     * be marshaled synchronously onto the parked primary server thread. */
    public static boolean hasHostPumpedWorkerLease() {
        Unit unit = currentUnit();
        return unit != null && unit.authorized() && isHostPumpedWorkerLease(unit.leasedDomain());
    }

    /** Whether the calling thread holds an admitted parallel block-write lease covering {@code level}.
     * Only exclusive world-tick workers and spatially partitioned tick/random/BE waves hold direct
     * block-write leases; entity-state workers and undeclared threads are refused here. */
    public static boolean allowsBlockWrite(Object level) {
        Unit unit = currentUnit();
        if (unit == null || !unit.authorized() || unit.leasedDomain().isEmpty()) {
            return false;
        }
        String lease = unit.leasedDomain();
        boolean blockLease = lease.equals("world-tick:" + unit.worldId())
            || lease.startsWith("tick-island:")
            || lease.startsWith("tick-wave:")
            || lease.startsWith("fluid-color:")
            || lease.startsWith("fluid-dag:")
            || lease.startsWith("random-chunk:")
            || lease.startsWith("be-component:")
            || lease.startsWith("mod-lane:")
            || lease.startsWith("mod-topo:")
            || lease.startsWith("plugin-lane:");
        return blockLease && worldOf(level, unit);
    }

    /** Whether the calling unit's admitted resources cover the native surface the guard protects:
     * the same object domain the row leased, or (for server-side bookkeeping) the same world. Block
     * and menu surfaces are never covered by an object-domain unit. */
    public static boolean allowsTarget(String ownerClass, String method, String descriptor,
                                       Object[] arguments) {
        Unit unit = currentUnit();
        if (unit == null || !unit.authorized() || unit.leasedDomain().isEmpty()) {
            return false;
        }
        boolean worldTickLease = unit.leasedDomain().equals("world-tick:" + unit.worldId());
        if (worldTickLease) {
            if ("net/minecraftforge/network/NetworkHooks".equals(ownerClass)) {
                return false;
            }
            if ("net/minecraft/world/level/block/state/BlockBehaviour".equals(ownerClass)) {
                return arguments.length > 2 && worldOf(arguments[2], unit);
            }
            if ("net/minecraft/server/level/ChunkMap$TrackedEntity".equals(ownerClass)) {
                return arguments.length > 1 && worldOf(arguments[1], unit);
            }
            if ("net/minecraft/server/level/ServerLevel".equals(ownerClass)
                || "net/minecraft/server/level/ChunkMap".equals(ownerClass)
                || "net/minecraft/server/level/ServerLevel$EntityCallbacks".equals(ownerClass)) {
                return arguments.length > 0 && (worldOf(arguments[0], unit)
                    || (arguments.length > 1 && worldOf(arguments[1], unit)));
            }
            if ("net/minecraft/world/entity/LivingEntity".equals(ownerClass)) {
                return arguments.length > 0 && worldOf(arguments[0], unit);
            }
            if ("net/minecraft/world/level/storage/loot/LootTable".equals(ownerClass)) {
                return true;
            }
        }
        if ("net/minecraft/world/level/block/state/BlockBehaviour".equals(ownerClass)
            && (unit.leasedDomain().startsWith("tick-island:")
                || unit.leasedDomain().startsWith("tick-wave:")
                || unit.leasedDomain().startsWith("random-chunk:")
                || unit.leasedDomain().startsWith("be-component:")
                || unit.leasedDomain().startsWith("fluid-color:")
                || unit.leasedDomain().startsWith("fluid-dag:")
                || unit.leasedDomain().startsWith("mod-lane:")
                || unit.leasedDomain().startsWith("mod-topo:")
                || unit.leasedDomain().startsWith("plugin-lane:"))) {
            return arguments.length > 2 && worldOf(arguments[2], unit);
        }
        if (unit.leasedDomain().equals("natural-spawn:" + unit.worldId())
            && ("net/minecraft/world/entity/LivingEntity".equals(ownerClass)
                || "net/minecraft/world/level/storage/loot/LootTable".equals(ownerClass))) {
            return true;
        }
        if ("net/minecraft/server/level/ServerLevel".equals(ownerClass)) {
            if ("getEntities".equals(method)) {
                return arguments.length > 0 && worldOf(arguments[0], unit);
            }
            if ("addEntity".equals(method)) {
                return arguments.length > 1 && sameEntity(arguments[1], unit);
            }
            return false;
        }
        if ("net/minecraft/server/level/ChunkMap".equals(ownerClass)) {
            if ("addEntity".equals(method) || "removeEntity".equals(method)) {
                return arguments.length > 1 && sameEntity(arguments[1], unit);
            }
            return false;
        }
        if ("net/minecraft/server/level/ServerLevel$EntityCallbacks".equals(ownerClass)) {
            if ("onTrackingStart".equals(method) || "onTrackingEnd".equals(method)) {
                return arguments.length > 1 && sameEntity(arguments[1], unit);
            }
            return false;
        }
        if ("net/minecraft/world/level/storage/loot/LootTable".equals(ownerClass)
            && "fill".equals(method)) {
            return true;
        }
        if ("net/minecraft/world/entity/LivingEntity".equals(ownerClass)
            && "addEffect".equals(method)) {
            if (arguments.length == 0) {
                return false;
            }
            if (isHostPumpedWorkerLease(unit.leasedDomain())
                && io.izzel.arclight.common.prts.kernel.domain.entity.owner
                    .OwnerHostEventDispatch.active()) {
                return true;
            }
            return sameEntity(arguments[0], unit)
                || (arguments[0] instanceof Entity target
                    && io.izzel.arclight.common.prts.kernel.domain.entity.owner
                        .OwnerWorkerSideEffects.inSameComponent(target));
        }
        return false;
    }

    private static boolean sameEntity(Object candidate, Unit unit) {
        if (!(candidate instanceof Entity entity)) {
            return false;
        }
        if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects
                .inSameComponent(entity)
            || (entity.isPassenger()
                && io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects
                    .inSameComponent(entity.getRootVehicle()))) {
            return true;
        }
        String expected = "entity-state:" + entity.getUUID().getMostSignificantBits() + ":"
            + entity.getUUID().getLeastSignificantBits();
        String worldId = entity.level().dimension().location().toString();
        return unit.worldId().equals(worldId) && unit.leasedDomain().startsWith(expected + ":");
    }

    private static boolean worldOf(Object candidate, Unit unit) {
        String worldId;
        if (candidate instanceof ServerLevel level) {
            worldId = level.dimension().location().toString();
        } else if (candidate instanceof Entity entity) {
            worldId = entity.level().dimension().location().toString();
        } else if (candidate instanceof ServerPlayer player) {
            worldId = player.level().dimension().location().toString();
        } else {
            return false;
        }
        return unit.worldId().equals(worldId);
    }

    /** The host-served chunk demand bridge is only for an admitted owner unit. */
    public static boolean chunkDemand() {
        Unit unit = currentUnit();
        return unit != null && unit.authorized() && !unit.leasedDomain().isEmpty()
            && unit.capabilities().contains(Capability.CHUNK_DEMAND);
    }

    /** Events an owner unit constructs carry the host dispatch shape; this is not a main-thread
     * claim: only the admitted unit window asks for it. */
    public static boolean eventShape() {
        Unit unit = currentUnit();
        return unit != null && unit.authorized() && !unit.leasedDomain().isEmpty()
            && unit.capabilities().contains(Capability.EVENT_HOST);
    }
}