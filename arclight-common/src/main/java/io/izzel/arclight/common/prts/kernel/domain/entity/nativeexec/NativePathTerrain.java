/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec;

import io.izzel.arclight.common.bridge.core.world.level.chunk.LevelChunkSectionBridge;
import io.izzel.arclight.common.prts.fixes.pipeline.PrtsChunkMapAccessor;
import io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry;
import io.izzel.arclight.common.prts.kernel.auth.WriteLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The real block-section coverage of one frozen navigation region. A staged path search may publish
 * only while the read wave holds a shared right on every section the region holds: the region's
 * chunk slots name the real chunk objects and each chunk's section range names the live sections.
 *
 * <p>A region slot the region could not load is not skipped. The game answers such a slot with air,
 * so a search there read a missing chunk; a region with any missing slot is therefore incomplete and
 * its plan is refused instead of publishing a path as if every block had been covered. Nothing is
 * fabricated and nothing is force-loaded.
 *
 * <p>Each right is keyed exactly like an uncovered host block write
 * ({@code block-section:} plus the game's packed section coordinate in hex), so a path read and a
 * block write of one section exclude each other through the same registry entry. The bound reading
 * names the actual chunk object, the actual section object and its live state revision; a replaced
 * chunk, a replaced section array or a moved revision invalidates the read. The check re-reads the
 * live level, not the region's frozen chunk array, and re-checks the world incarnation each time.
 *
 * <p>Residual: the revision counter advances only when the section setter replaces a block state.
 * A direct palette profile that never enters that setter is not observed, so this coverage is a real
 * exclusion plus an identity/revision drift check, not a claim that unowned palette writes did not
 * happen. Consumers must keep it as one read wave's right, not as globally stable terrain.
 */
public final class NativePathTerrain {

    /** The registry key prefix an uncovered host block write uses for one block section. */
    static final String BLOCK_SECTION_PREFIX = "block-section:";

    /** One section reading: the actual chunk object, the actual section object and its live revision. */
    public record Reading(Object chunk, Object section, long revision) {

        /** Whether the reading can be validated at all; a missing object, a negative sentinel or a
         * saturated revision cannot. */
        public boolean usable() {
            return chunk != null && section != null && revision >= 0L && revision != Long.MAX_VALUE;
        }
    }

    /** Re-reads one live section slot; production reads the level and a test may name another source. */
    @FunctionalInterface
    public interface LiveSource {

        Reading read(int chunkX, int chunkZ, int sectionY);
    }

    /** One section the region holds: its resource key, its slot and the expected live reading. */
    record Bound(String worldId, long sectionKey, int chunkX, int chunkZ, int sectionY,
                 Reading reading) {

        boolean usable() {
            return reading != null && reading.usable();
        }

        OwnerRegistry.OwnershipDomain domain() {
            return new OwnerRegistry.OwnershipDomain(worldId, WriteLevel.SECTION, domainId(sectionKey));
        }
    }

    /** One region's immutable coverage, with the registry, incarnation and live source that can
     * re-read every bound slot. */
    public static final class Coverage {

        private final String worldId;
        private final long worldEpoch;
        private final OwnerRegistry registry;
        private final LiveSource live;
        private final List<Bound> sections;
        private final boolean complete;

        Coverage(String worldId, long worldEpoch, OwnerRegistry registry, LiveSource live,
                 List<Bound> sections, boolean complete) {
            this.worldId = Objects.requireNonNull(worldId, "worldId");
            this.worldEpoch = worldEpoch;
            this.registry = registry;
            this.live = Objects.requireNonNull(live, "live");
            this.sections = List.copyOf(sections);
            this.complete = complete;
        }

        /** The world whose sections this coverage names. */
        public String worldId() {
            return worldId;
        }

        /** Whether every region slot held a chunk; a missing slot refuses the whole plan. */
        public boolean complete() {
            return complete;
        }

        /** Whether the plan may be staged at all: a complete, non-empty region with every reading
         * usable. An empty grid is not vacuously stable. */
        public boolean usable() {
            if (!complete || sections.isEmpty() || registry == null || worldEpoch <= 0L) {
                return false;
            }
            for (Bound bound : sections) {
                if (!bound.usable()) {
                    return false;
                }
            }
            return true;
        }

        /** The section domains a shared read acquisition must cover, one per distinct section. */
        public List<OwnerRegistry.OwnershipDomain> domains() {
            List<OwnerRegistry.OwnershipDomain> domains = new ArrayList<>(sections.size());
            for (Bound bound : sections) {
                domains.add(bound.domain());
            }
            return domains;
        }

        /** The number of distinct sections the region holds. */
        public int sectionCount() {
            return sections.size();
        }

        /** Whether the world incarnation and every bound chunk/section/revision still match the live
         * level. A missing chunk, a replaced object, a negative or saturated revision, or an
         * untracked/non-positive incarnation is a refusal. */
        public boolean stillValid() {
            if (!complete || sections.isEmpty() || registry == null || worldEpoch <= 0L) {
                return false;
            }
            long liveEpoch = registry.worldEpochOf(worldId);
            if (liveEpoch <= 0L || liveEpoch != worldEpoch) {
                return false;
            }
            for (Bound bound : sections) {
                if (!bound.usable()) {
                    return false;
                }
                Reading now = live.read(bound.chunkX(), bound.chunkZ(), bound.sectionY());
                if (now == null || !now.usable()
                    || now.chunk() != bound.reading().chunk()
                    || now.section() != bound.reading().section()
                    || now.revision() != bound.reading().revision()) {
                    return false;
                }
            }
            return true;
        }
    }

    private NativePathTerrain() {
    }

    /** The name of one section resource, using the same packing as an uncovered host block write. */
    public static String domainId(long sectionKey) {
        return BLOCK_SECTION_PREFIX + Long.toUnsignedString(sectionKey, 16);
    }

    /** The live section source of one level: a chunk the level no longer holds, or a slot the
     * bridge cannot read, answers null rather than a fabricated reading. */
    public static LiveSource levelSource(Level level) {
        return (chunkX, chunkZ, sectionY) -> {
            if (!(level instanceof ServerLevel serverLevel)) {
                return null;
            }
            try {
                // getChunkNow returns null on workers. The visible map publishes existing holders
                // without loading terrain or waiting for a chunk task.
                var chunkMap = (PrtsChunkMapAccessor) (Object) serverLevel.getChunkSource().chunkMap;
                var holder = chunkMap.prts$visibleChunk(ChunkPos.asLong(chunkX, chunkZ));
                ChunkAccess chunk = holder == null ? null : holder.getChunkIfPresent(ChunkStatus.FULL);
                return chunk == null ? null : read(chunk, sectionY);
            } catch (RuntimeException unavailable) {
                return null;
            }
        };
    }

    /** The real coverage of one region. The region's own center and chunk-array dimensions define
     * the expected grid: a zero column, a ragged array, a missing slot or a chunk that does not sit
     * at its grid coordinate makes the coverage incomplete, so an empty or misaligned region is not
     * vacuously stable. Every vertical section of every present chunk is scanned; that is wider than
     * one traversal reads and is the conservative per-plan cost until a later cache narrows it. */
    public static Coverage cover(NativePathRegionState region, String worldId, long worldEpoch,
                                 OwnerRegistry registry, LiveSource live) {
        Objects.requireNonNull(live, "live");
        ChunkAccess[][] chunks = region == null ? null : region.prts$chunks();
        if (chunks == null || chunks.length == 0) {
            return new Coverage(worldId, worldEpoch, registry, live, List.of(), false);
        }
        int centerX = region.prts$centerX();
        int centerZ = region.prts$centerZ();
        int depth = chunks[0] == null ? 0 : chunks[0].length;
        List<Bound> sections = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        boolean complete = depth > 0;
        for (int columnIndex = 0; columnIndex < chunks.length; columnIndex++) {
            ChunkAccess[] column = chunks[columnIndex];
            if (column == null || column.length != depth) {
                complete = false;
                continue;
            }
            int chunkX = centerX + columnIndex;
            for (int rowIndex = 0; rowIndex < column.length; rowIndex++) {
                ChunkAccess chunk = column[rowIndex];
                if (chunk == null) {
                    complete = false;
                    continue;
                }
                int chunkZ = centerZ + rowIndex;
                if (chunk.getPos().x != chunkX || chunk.getPos().z != chunkZ) {
                    complete = false;
                    continue;
                }
                for (int sectionY = chunk.getMinSection(); sectionY < chunk.getMaxSection(); sectionY++) {
                    long sectionKey = SectionPos.asLong(chunkX, sectionY, chunkZ);
                    if (!seen.add(sectionKey)) {
                        continue;
                    }
                    sections.add(new Bound(worldId, sectionKey, chunkX, chunkZ, sectionY,
                        read(chunk, sectionY)));
                }
            }
        }
        return new Coverage(worldId, worldEpoch, registry, live, sections, complete);
    }

    /** Reads one section of one chunk; a missing section or failed bridge read is an absent reading. */
    private static Reading read(ChunkAccess chunk, int sectionY) {
        try {
            LevelChunkSection section =
                chunk.getSection(chunk.getSectionIndexFromSectionY(sectionY));
            return section == null ? null
                : new Reading(chunk, section, ((LevelChunkSectionBridge) section).bridge$stateRevision());
        } catch (RuntimeException unavailable) {
            return null;
        }
    }
}
