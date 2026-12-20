/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** Type II central-hub bridge dispatching independent AE2 {@code IGrid} instances onto the shared
 * {@link ModTopologyWaveRuntime}. Each grid uses its stable object identity as a process-wide
 * cross-dimension topology key so quantum-linked networks stay strictly serial while separate
 * players' ME networks execute concurrently. */
public final class PrtsAe2GridHubAdapter {

    private PrtsAe2GridHubAdapter() {
    }

    /** Executes {@code tickAction} across {@code grids} through the shared topology wave runtime
     * when {@code mod-parallel} is active and at least two grids are present. Returns true if the
     * adapter handled execution; false leaves the caller's original serial loop untouched. */
    public static <G> boolean dispatchGrids(ServerLevel primaryLevel,
                                            Collection<G> grids,
                                            Function<G, long[]> footprintExtractor,
                                            Consumer<G> tickAction) {
        if (!KernelSettings.modParallel() || grids == null || grids.size() < 2 || tickAction == null) {
            return false;
        }
        ModDomain.Tier tier = ModCircuitBreaker.effectiveTier(
            "ae2", ModDomain.Kind.CENTRAL_HUB, ModDomain.Tier.L1_5_TOPOLOGY);
        if (!tier.allowsParallelWave()) {
            return false;
        }
        String worldId = primaryLevel != null
            ? primaryLevel.dimension().location().toString() : "minecraft:overworld";
        List<ModTopologyWaveRuntime.WorkUnit> units = new ArrayList<>(grids.size());
        for (G grid : grids) {
            if (grid == null) {
                continue;
            }
            long id = ModTopologyRuleRegistry.stableObjectId(grid);
            String topoKey = "ae2:grid:" + id;
            String mutexKey = "topo:" + topoKey;
            long[] chunks = footprintExtractor != null ? footprintExtractor.apply(grid) : new long[0];
            units.add(new ModTopologyWaveRuntime.WorkUnit(
                worldId, "ae2", ModDomain.Kind.CENTRAL_HUB, tier,
                topoKey, mutexKey, chunks == null ? new long[0] : chunks, 1,
                () -> tickAction.accept(grid)));
        }
        if (units.size() < 2) {
            return false;
        }
        ModTopologyWaveRuntime.runCentralHubWave(primaryLevel, units);
        return true;
    }
}
