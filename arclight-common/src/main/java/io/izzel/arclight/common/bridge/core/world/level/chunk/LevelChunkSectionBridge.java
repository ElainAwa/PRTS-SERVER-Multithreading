package io.izzel.arclight.common.bridge.core.world.level.chunk;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;

public interface LevelChunkSectionBridge {

    void bridge$setBiome(int x, int y, int z, Holder<Biome> biome);

    /**
     * The number of real block-state replacements this section has performed: it advances when the
     * palette actually swaps a different state in, not on an authorization grant, and it starts at
     * zero for each section object. This is a source reading only. It is advanced after the palette
     * replacement returns, so it is not synchronous with the state swap, and reading it twice does
     * not give a seqlock-consistent view; a caller may rely on it only while it also holds the
     * section resource exclusion across the whole setter, and must bind the section object identity,
     * because a replaced section restarts at zero. A consumer must treat {@link Long#MAX_VALUE} as
     * saturation/overflow and refuse to use it, not as a fresh revision.
     */
    long bridge$stateRevision();
}
