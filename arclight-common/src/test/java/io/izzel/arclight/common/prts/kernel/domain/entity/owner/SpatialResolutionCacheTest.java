/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModIdentityResolver;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyRuleRegistry;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SpatialResolutionCacheTest {
    @Test
    void cachedSpatialRuleTracksNewCrossModConnections() {
        var cache = new RegionEntityBatchRuntime.SpatialResolutionCache();
        var pos = new BlockPos(-5, 64, 3);
        ModTopologyRuleRegistry.registerRule(new ModTopologyRuleRegistry.Rule(
            "test-spatial", getClass().getName(), "", new String[0], "test", 0, false, "",
            ModDomain.Tier.L1_5_TOPOLOGY));
        try {
            var first = cache.getOrResolve(this, "world", pos);
            assertSame(first, cache.getOrResolve(this, "world", pos));
            String group = "a_merged_lane";
            assertTrue(ModIdentityResolver.recordStatefulCrossModEdge(first.modId(), group, "test.Shared"));
            assertEquals(group, ModIdentityResolver.laneGroupOfMod(first.modId()));
            var resolved = cache.getOrResolve(this, "world", pos);
            assertEquals(group, resolved.laneGroupId());
            assertSame(resolved, cache.getOrResolve(this, "world", pos));
        } finally {
            ModTopologyRuleRegistry.resetForTests();
            ModIdentityResolver.resetForTests();
        }
    }
}
