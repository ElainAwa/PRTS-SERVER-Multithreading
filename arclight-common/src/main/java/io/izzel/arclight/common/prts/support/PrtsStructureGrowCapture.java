/* SPDX-License-Identifier: GPL-3.0-or-later */
/*
 * Captures a growing tree's block writes in a thread-local scope and raises StructureGrowEvent with
 * them: a cancelled event leaves the world untouched without rollback, and concurrent worker threads
 * writing unrelated blocks to the same level never touch or contend with the growing thread's map.
 */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.mod.server.ArclightServer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.grower.TreeGrower;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import org.bukkit.Bukkit;
import org.bukkit.TreeType;
import org.bukkit.craftbukkit.v.block.CapturedBlockState;
import org.bukkit.craftbukkit.v.block.CraftBlock;
import org.bukkit.event.world.StructureGrowEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** Dispatches StructureGrowEvent for a tree a sapling grows, with the Bukkit species the grower resolved. */
public final class PrtsStructureGrowCapture {

    // Bukkit names a tree by the configured feature the grower resolved (a 2x2 spruce is a mega redwood).
    private static final Map<String, TreeType> SPECIES = Map.ofEntries(
        Map.entry("oak", TreeType.TREE),
        Map.entry("oak_bees_0002", TreeType.TREE),
        Map.entry("oak_bees_002", TreeType.TREE),
        Map.entry("oak_bees_005", TreeType.TREE),
        Map.entry("fancy_oak", TreeType.BIG_TREE),
        Map.entry("fancy_oak_bees", TreeType.BIG_TREE),
        Map.entry("fancy_oak_bees_0002", TreeType.BIG_TREE),
        Map.entry("fancy_oak_bees_002", TreeType.BIG_TREE),
        Map.entry("fancy_oak_bees_005", TreeType.BIG_TREE),
        Map.entry("birch", TreeType.BIRCH),
        Map.entry("birch_bees_0002", TreeType.BIRCH),
        Map.entry("birch_bees_002", TreeType.BIRCH),
        Map.entry("birch_bees_005", TreeType.BIRCH),
        Map.entry("super_birch_bees", TreeType.TALL_BIRCH),
        Map.entry("super_birch_bees_0002", TreeType.TALL_BIRCH),
        Map.entry("spruce", TreeType.REDWOOD),
        Map.entry("pine", TreeType.TALL_REDWOOD),
        Map.entry("mega_spruce", TreeType.MEGA_REDWOOD),
        Map.entry("mega_pine", TreeType.MEGA_PINE),
        Map.entry("jungle_tree", TreeType.COCOA_TREE),
        Map.entry("jungle_tree_no_vine", TreeType.SMALL_JUNGLE),
        Map.entry("mega_jungle_tree", TreeType.JUNGLE),
        Map.entry("jungle_bush", TreeType.JUNGLE_BUSH),
        Map.entry("acacia", TreeType.ACACIA),
        Map.entry("dark_oak", TreeType.DARK_OAK),
        Map.entry("swamp_oak", TreeType.SWAMP),
        Map.entry("azalea_tree", TreeType.AZALEA),
        Map.entry("mangrove", TreeType.MANGROVE),
        Map.entry("tall_mangrove", TreeType.TALL_MANGROVE),
        Map.entry("cherry", TreeType.CHERRY),
        Map.entry("cherry_bees_005", TreeType.CHERRY));

    // Fast-path counter avoids ThreadLocal lookups on hot Level.getBlockState/setBlock paths when no tree grows.
    private static final AtomicInteger ACTIVE_CAPTURES = new AtomicInteger();
    private static final ThreadLocal<CaptureScope> CURRENT_SCOPE = new ThreadLocal<>();

    private static final class CaptureScope {
        final ServerLevel level;
        ResourceKey<ConfiguredFeature<?, ?>> species;
        final Map<BlockPos, CapturedBlockState> blocks = new LinkedHashMap<>();

        CaptureScope(ServerLevel level) {
            this.level = level;
        }
    }

    private PrtsStructureGrowCapture() {
    }

    /** Grows with the block writes captured and raises the event for them.
     * @return what the wrapped grow call returned, so the caller keeps its own behaviour */
    public static boolean growWithEvent(TreeGrower grower, ServerLevel level, ChunkGenerator generator,
                                        BlockPos pos, BlockState state, RandomSource random) {
        return growWithEvent(level, pos, null, () -> grower.growTree(level, generator, pos, state, random));
    }

    /** Grows the tree the given call builds with the writes captured; a null species takes the feature
     * the grower resolved, and the result is what the call returned. */
    public static boolean growWithEvent(ServerLevel level, BlockPos pos, TreeType species, BooleanSupplier grow) {
        CaptureScope previous = CURRENT_SCOPE.get();
        CaptureScope scope = new CaptureScope(level);
        CURRENT_SCOPE.set(scope);
        ACTIVE_CAPTURES.incrementAndGet();
        List<org.bukkit.block.BlockState> blocks = null;
        boolean grown = false;
        try {
            grown = grow.getAsBoolean();
            if (grown && !scope.blocks.isEmpty()) {
                blocks = new ArrayList<>(scope.blocks.values());
                if (species == null) {
                    species = resolveSpecies(scope.species);
                }
            }
        } finally {
            ACTIVE_CAPTURES.decrementAndGet();
            if (previous != null) {
                CURRENT_SCOPE.set(previous);
            } else {
                CURRENT_SCOPE.remove();
            }
        }
        if (blocks != null) {
            // Only a grown tree has blocks worth an event: a failed feature puts back what it removed.
            dispatch(level, pos != null ? pos.immutable() : null, species, blocks);
        }
        return grown;
    }

    /** @return true when the write was captured and must not reach the chunk */
    public static boolean capture(Level target, BlockPos pos, BlockState state, int flags) {
        if (target == null || ACTIVE_CAPTURES.get() == 0) {
            return false;
        }
        CaptureScope scope = CURRENT_SCOPE.get();
        if (scope == null || scope.level != target) {
            return false;
        }
        CapturedBlockState captured = scope.blocks.get(pos);
        if (captured == null) {
            captured = CapturedBlockState.getTreeBlockState(target, pos, flags);
            scope.blocks.put(pos.immutable(), captured);
        }
        captured.setData(state);
        captured.setFlag(flags);
        return true;
    }

    /** The state a captured position reads back as while a tree is built, so a generator that clears the
     * sapling sees its own write; null when the growing tree did not write this position. */
    public static net.minecraft.world.level.block.state.BlockState capturedState(Level target, BlockPos pos) {
        if (target == null || ACTIVE_CAPTURES.get() == 0) {
            return null;
        }
        CaptureScope scope = CURRENT_SCOPE.get();
        if (scope == null || scope.level != target) {
            return null;
        }
        CapturedBlockState captured = scope.blocks.get(pos);
        return captured == null ? null : captured.getHandle();
    }

    /** Records the feature the grower resolved, which is the species of the tree. */
    public static void recordSpecies(ResourceKey<ConfiguredFeature<?, ?>> species) {
        if (ACTIVE_CAPTURES.get() == 0) {
            return;
        }
        CaptureScope scope = CURRENT_SCOPE.get();
        if (scope != null) {
            scope.species = species;
        }
    }

    static int activeCaptureCount() {
        return ACTIVE_CAPTURES.get();
    }

    static ResourceKey<ConfiguredFeature<?, ?>> currentSpeciesForTest() {
        CaptureScope scope = CURRENT_SCOPE.get();
        return scope == null ? null : scope.species;
    }

    private static TreeType resolveSpecies(ResourceKey<ConfiguredFeature<?, ?>> capturedSpecies) {
        if (capturedSpecies == null) {
            return null;
        }
        String path = capturedSpecies.location().getPath();
        TreeType species = SPECIES.get(path);
        if (species == null) {
            // Keep the tree and say so: an unknown species is a gap in the table, not a reason to drop it.
            ArclightServer.LOGGER.debug("No TreeType for configured feature {}, growing without an event", path);
        }
        return species;
    }

    static void dispatch(ServerLevel level, BlockPos pos, TreeType species,
                         List<org.bukkit.block.BlockState> blocks) {
        MinecraftServer server = level.getServer();
        if (server != null && !server.isSameThread()) {
            // StructureGrowEvent is a synchronous Bukkit event; replay event dispatch and block
            // placement on the server thread when tree growth originates from a worker thread.
            BlockPos origin = pos != null ? pos.immutable() : null;
            server.execute(() -> dispatchOnHost(level, origin, species, blocks));
            return;
        }
        dispatchOnHost(level, pos, species, blocks);
    }

    private static void dispatchOnHost(ServerLevel level, BlockPos pos, TreeType species,
                                       List<org.bukkit.block.BlockState> blocks) {
        if (species != null) {
            // CraftBukkit raises this event without a player and without the bone meal flag on this path.
            StructureGrowEvent event = new StructureGrowEvent(CraftBlock.at(level, pos).getLocation(),
                species, false, null, blocks);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                // The capture is the cancel: nothing reached the chunk while the tree was built.
                return;
            }
        }
        // The list belongs to the event, so a listener that removed a block keeps it out.
        for (org.bukkit.block.BlockState state : blocks) {
            CapturedBlockState.setBlockState(state);
        }
    }
}
