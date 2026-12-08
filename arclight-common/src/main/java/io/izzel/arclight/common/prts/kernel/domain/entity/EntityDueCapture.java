/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership;
import io.izzel.arclight.common.prts.support.EntityEligibility;
import io.izzel.arclight.common.prts.support.PrtsEntityCapability;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** The one server-tick window of frozen due rows: captured by the host tick list before it iterates
 * it, compiled by the entity domain of the same server tick, and written only on the server thread. */
public final class EntityDueCapture {

    /** One frozen server tick: the levels that reached their entity loop and the rows each carried. */
    public record Window(long serverTick, List<EntityDueWindow.World> worlds) {

        public Window {
            worlds = List.copyOf(worlds);
        }
    }

    private static final SharedDueWindow SHARED = new SharedDueWindow();
    private static long windowTick = Long.MIN_VALUE;
    private static final List<EntityDueWindow.World> WORLDS = new ArrayList<>();
    private static final PrtsEntityCapability.BatchCensus BATCH_CENSUS =
        new PrtsEntityCapability.BatchCensus();
    private static Class<?> lastEntityClass;
    private static String lastEntityClassName;
    private static Class<?> prevEntityClass;
    private static String prevEntityClassName;
    private static List<EntityDueWindow.Row> rows;
    private static int lastRowCount = 16;
    private static String worldId;
    private static int loaded;
    private static boolean captured;
    private static boolean failed;

    private EntityDueCapture() {
    }

    /**
     * Whether the same-tick due source is declared: the kernel, its plan switch and its job graph
     * must all be on. Off, the level tick keeps its host loop untouched and the entity domain keeps
     * the legacy loaded scan.
     */
    public static boolean armed() {
        return armed(KernelSettings.enabled(), KernelSettings.dispatchParallel(),
            KernelSettings.jobGraph(),
            Boolean.getBoolean("arclight.prts.entityRowOwner") || KernelSettings.entityParallel());
    }

    static boolean armed(boolean kernelEnabled, boolean dispatchParallel, boolean jobGraph,
                         boolean ownerPhase) {
        return kernelEnabled && jobGraph && (dispatchParallel || ownerPhase);
    }

    /** Starts the freeze of one level's tick list; a new server tick drops the previous window. */
    public static void begin(long serverTick, String levelId, int loadedTotal) {
        if (windowTick != serverTick) {
            WORLDS.clear();
            windowTick = serverTick;
            failed = false;
            captured = false;
            SHARED.begin(serverTick);
        }
        worldId = levelId;
        loaded = loadedTotal;
        rows = new ArrayList<>(Math.max(Math.max(16, loadedTotal), lastRowCount));
    }

    /** Freezes one row of the tick list; called once per identity the host will iterate. */
    public static void row(Entity entity) {
        if (rows == null) {
            return;
        }
        try {
            if (EntityTickOwnership.live()
                && EntityTickOwnership.claimedForDispatch(entity.getId())) {
                return;
            }
            if (entity instanceof Player) {
                PrtsEntityCapability.playerRow();
                return;
            }
            EntityEligibility.Reason reason = BATCH_CENSUS.record(entity);
            Vec3 motion = entity.getDeltaMovement();
            // Only a living entity carries a body rotation; the visual-rotation accessor on other
            // entities reports yaw, so those rows keep the unfrozen sentinel instead of a borrowed
            // value.
            double yBodyRot = entity instanceof LivingEntity
                ? entity.getVisualRotationYInDegrees() : Double.NaN;
            Class<?> entityClass = entity.getClass();
            String className;
            if (entityClass == lastEntityClass) {
                className = lastEntityClassName;
            } else if (entityClass == prevEntityClass) {
                className = prevEntityClassName;
            } else {
                className = entityClass.getName();
                prevEntityClass = lastEntityClass;
                prevEntityClassName = lastEntityClassName;
                lastEntityClass = entityClass;
                lastEntityClassName = className;
            }
            rows.add(new EntityDueWindow.Row(entity.getId(),
                entity.getUUID().getMostSignificantBits(),
                entity.getUUID().getLeastSignificantBits(), entity.tickCount,
                entity.isPassenger(), entity.isRemoved(), entity.getX(), entity.getY(),
                entity.getZ(), entity.getYRot(), entity.getXRot(), motion.x, motion.y, motion.z,
                DispatchSnapshot.hostStep(entity), reason, className, yBodyRot));
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    /** Builds one due row without touching shared mutable capture state, for parallel slice capture. */
    public static EntityDueWindow.Row buildRow(Entity entity,
                                               PrtsEntityCapability.BatchCensus census,
                                               boolean ownershipLive,
                                               Class<?>[] classCache, String[] nameCache) {
        if (ownershipLive && EntityTickOwnership.claimedForDispatch(entity.getId())) {
            return null;
        }
        if (entity instanceof Player) {
            PrtsEntityCapability.playerRow();
            return null;
        }
        EntityEligibility.Reason reason = census.record(entity);
        Vec3 motion = entity.getDeltaMovement();
        double yBodyRot = entity instanceof LivingEntity
            ? entity.getVisualRotationYInDegrees() : Double.NaN;
        Class<?> entityClass = entity.getClass();
        String className;
        if (entityClass == classCache[0]) {
            className = nameCache[0];
        } else if (entityClass == classCache[1]) {
            className = nameCache[1];
        } else {
            className = entityClass.getName();
            classCache[1] = classCache[0];
            nameCache[1] = nameCache[0];
            classCache[0] = entityClass;
            nameCache[0] = className;
        }
        return new EntityDueWindow.Row(entity.getId(),
            entity.getUUID().getMostSignificantBits(),
            entity.getUUID().getLeastSignificantBits(), entity.tickCount,
            entity.isPassenger(), entity.isRemoved(), entity.getX(), entity.getY(),
            entity.getZ(), entity.getYRot(), entity.getXRot(), motion.x, motion.y, motion.z,
            DispatchSnapshot.hostStep(entity), reason, className, yBodyRot);
    }

    /** Appends prebuilt due rows from parallel worker slices in exact original entity order. */
    public static void appendRows(EntityDueWindow.Row[] built, int count) {
        if (rows == null || built == null) {
            return;
        }
        for (int i = 0; i < count; i++) {
            EntityDueWindow.Row r = built[i];
            if (r != null) {
                rows.add(r);
            }
        }
    }

    /** Finishes the freeze of the level whose rows were just read. */
    public static void end() {
        if (rows == null) {
            return;
        }
        BATCH_CENSUS.flush();
        if (rows.size() > lastRowCount) {
            lastRowCount = rows.size();
        }
        WORLDS.add(new EntityDueWindow.World(worldId, loaded, rows));
        rows = null;
        captured = true;
    }

    /** Marks the freeze of this server tick failed; the window of a partial level is not used. */
    public static void fail(Throwable failure) {
        BATCH_CENSUS.flush();
        failed = true;
        rows = null;
    }

    /** Takes the window of the server tick that just ran: each level that reached its entity loop,
     * with the rows frozen before that loop. A tick that captured nothing (no level reached its loop,
     * or the seam is not applied) keeps the legacy work source instead of planning an empty tick.
     *
     * @return the window, or null when the source is not declared, nothing was captured, or a
     * freeze failed and the legacy path must run
     */
    public static Window take(long serverTick) {
        if (!armed() || failed || !captured || windowTick != serverTick || WORLDS.isEmpty()) {
            return null;
        }
        // All levels of the tick have ended before the post-tick take; publish the complete window.
        SHARED.publish(new Window(windowTick, WORLDS));
        return SHARED.take(serverTick);
    }

    /** The window the kernel published for one tick; reading it neither publishes nor clears. */
    public static Window published(long serverTick) {
        SharedDueWindow shared = SHARED;
        return shared == null ? null : shared.take(serverTick);
    }

    /** The frozen window of the server tick if a capture finished; read-only, no publish. */
    public static Window current(long serverTick) {
        if (!captured || failed || windowTick != serverTick) {
            return null;
        }
        return new Window(windowTick, List.copyOf(WORLDS));
    }

    /** The shared window cache of the current tick; test and evidence code only. */
    static SharedDueWindow sharedWindow() {
        return SHARED;
    }
}
