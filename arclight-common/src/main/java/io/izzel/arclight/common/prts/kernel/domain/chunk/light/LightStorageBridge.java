/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk.light;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.world.level.chunk.DataLayer;

/** Bridges for delta-applied concurrent light-section visibility maps that avoid cloning the
 * entire dimension's Long2ObjectOpenHashMap on every LayerLightSectionStorage.swapSectionMap(). */
public final class LightStorageBridge {

    private static final long FIBONACCI_MIX = 0x9E3779B97F4A7C15L;

    private LightStorageBridge() {
    }

    /** Bijective 64-bit Fibonacci scramble that eliminates ConcurrentHashMap hash collisions on
     * packed SectionPos / ChunkPos keys. */
    public static long mixKey(long rawKey) {
        return rawKey * FIBONACCI_MIX;
    }

    /** Accessor bridge on SkyLightSectionStorage.SkyDataLayerStorageMap for package-private fields. */
    public interface SkyStorageAccess {
        int prts$currentLowestY();

        Long2IntOpenHashMap prts$topSections();
    }

    /** Hook implemented by LayerLightSectionStorage subclasses to publish extra visible state. */
    public interface VisibleLayerSource {
        DataLayer prts$getVisibleLayer(long sectionPos);

        void prts$syncExtraVisible();
    }
}
