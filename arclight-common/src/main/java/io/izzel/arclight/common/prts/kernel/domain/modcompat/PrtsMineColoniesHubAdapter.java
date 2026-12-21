/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Type II central-hub adapter bridging MineColonies {@code ColonyManager.onWorldTick} onto the
 * shared {@link ModTopologyWaveRuntime}. Keeps each colony strictly serial inside its own
 * {@code minecolonies:colony:<world>:<id>} island while disjoint colonies run in parallel. */
public final class PrtsMineColoniesHubAdapter {

    private static volatile boolean handlesResolved;
    private static volatile boolean handlesReady;
    private static MethodHandle eventGetLevel;
    private static MethodHandle managerGetColonies;
    private static MethodHandle colonyGetId;
    private static MethodHandle colonyGetLoadedChunks;
    private static MethodHandle colonyOnWorldTick;

    private PrtsMineColoniesHubAdapter() {
    }

    public static final String HUB_PARALLEL_PROPERTY = "arclight.prts.minecoloniesHubParallel";

    /** Attempts to dispatch all colonies in the event's world through {@link ModTopologyWaveRuntime}.
     * Colony.onWorldTick mutates PoiManager and discards/respawns citizens off-thread, so host
     * execution is the default while citizens and buildings run in parallel via ModTopologyWaveRuntime. */
    public static boolean tryDispatchColonies(Object colonyManager, Object event) {
        if (!Boolean.getBoolean(HUB_PARALLEL_PROPERTY)
            || !KernelSettings.modParallel() || colonyManager == null || event == null) {
            return false;
        }
        ModDomain.Tier tier = ModCircuitBreaker.effectiveTier(
            "minecolonies", ModDomain.Kind.CENTRAL_HUB, ModDomain.Tier.L1_5_TOPOLOGY);
        if (!tier.allowsParallelWave()) {
            return false;
        }
        if (!ensureHandles(colonyManager, event)) {
            return false;
        }
        try {
            Object rawLevel = eventGetLevel.invoke(event);
            if (!(rawLevel instanceof ServerLevel serverLevel) || serverLevel.isClientSide) {
                return false;
            }
            @SuppressWarnings("unchecked")
            List<Object> colonies = (List<Object>) managerGetColonies.invoke(colonyManager, (Level) serverLevel);
            if (colonies == null || colonies.size() < 2) {
                return false;
            }
            String worldId = serverLevel.dimension().location().toString();
            List<ModTopologyWaveRuntime.WorkUnit> units = new ArrayList<>(colonies.size());
            for (int i = 0, n = colonies.size(); i < n; i++) {
                Object colony = colonies.get(i);
                if (colony == null) {
                    continue;
                }
                int colonyId = (int) colonyGetId.invoke(colony);
                long[] loadedChunks = extractLoadedChunks(colony);
                String topoKey = "minecolonies:colony:" + worldId + ":" + colonyId;
                units.add(new ModTopologyWaveRuntime.WorkUnit(
                    worldId, "minecolonies", ModDomain.Kind.CENTRAL_HUB, tier,
                    topoKey, "", loadedChunks, 1,
                    () -> tickColony(colony, event)));
            }
            if (units.size() < 2) {
                return false;
            }
            ModTopologyWaveRuntime.runCentralHubWave(serverLevel, units);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void tickColony(Object colony, Object event) {
        try {
            colonyOnWorldTick.invoke(colony, event);
        } catch (RuntimeException re) {
            throw re;
        } catch (Throwable thrown) {
            throw new RuntimeException(thrown);
        }
    }

    private static long[] extractLoadedChunks(Object colony) {
        if (colonyGetLoadedChunks == null) {
            return new long[0];
        }
        try {
            Object raw = colonyGetLoadedChunks.invoke(colony);
            if (raw instanceof Set<?> set && !set.isEmpty()) {
                long[] arr = new long[set.size()];
                int idx = 0;
                for (Object item : set) {
                    if (item instanceof Long l) {
                        arr[idx++] = l;
                    }
                }
                return idx == arr.length ? arr : Arrays.copyOf(arr, idx);
            }
        } catch (Throwable ignored) {
        }
        return new long[0];
    }

    private static boolean ensureHandles(Object manager, Object event) {
        if (handlesResolved) {
            return handlesReady;
        }
        synchronized (PrtsMineColoniesHubAdapter.class) {
            if (handlesResolved) {
                return handlesReady;
            }
            try {
                MethodHandles.Lookup lookup = MethodHandles.lookup();
                Method getLevel = event.getClass().getMethod("getLevel");
                Method getColonies = manager.getClass().getMethod("getColonies", Level.class);
                Class<?> colonyIface = Class.forName("com.minecolonies.api.colony.IColony", false,
                    manager.getClass().getClassLoader());
                Method getId = colonyIface.getMethod("getID");
                Method onTick = colonyIface.getMethod("onWorldTick", event.getClass());
                Method getLoadedChunks = null;
                try {
                    getLoadedChunks = colonyIface.getMethod("getLoadedChunks");
                } catch (NoSuchMethodException ignored) {
                }
                eventGetLevel = lookup.unreflect(getLevel);
                managerGetColonies = lookup.unreflect(getColonies);
                colonyGetId = lookup.unreflect(getId);
                colonyOnWorldTick = lookup.unreflect(onTick);
                colonyGetLoadedChunks = getLoadedChunks != null ? lookup.unreflect(getLoadedChunks) : null;
                handlesReady = true;
            } catch (Throwable ignored) {
                handlesReady = false;
            } finally {
                handlesResolved = true;
            }
            return handlesReady;
        }
    }
}
