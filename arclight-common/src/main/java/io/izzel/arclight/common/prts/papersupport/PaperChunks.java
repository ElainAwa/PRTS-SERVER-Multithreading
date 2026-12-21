/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import org.bukkit.ChunkSnapshot;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.v.CraftChunk;
import org.bukkit.craftbukkit.v.CraftChunkSnapshot;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.function.Predicate;

public final class PaperChunks {

    private PaperChunks() {
    }

    public static org.bukkit.block.BlockState[] tileEntities(CraftChunk chunk, boolean useSnapshot) {
        if (!chunk.isLoaded()) {
            chunk.getWorld().getChunkAt(chunk.getX(), chunk.getZ());
        }
        ChunkAccess handle = chunk.getHandle(ChunkStatus.FULL);
        org.bukkit.block.BlockState[] entities = new org.bukkit.block.BlockState[handle.getBlockEntitiesPos().size()];
        int index = 0;
        for (BlockPos position : handle.getBlockEntitiesPos()) {
            entities[index++] = chunk.getWorld().getBlockAt(position.getX(), position.getY(), position.getZ())
                .getState();
        }
        return entities;
    }

    public static Collection<org.bukkit.block.BlockState> tileEntities(
            CraftChunk chunk,
            Predicate<? super Block> predicate,
            boolean useSnapshot
    ) {
        Preconditions.checkNotNull(predicate, "predicate");
        if (!chunk.isLoaded()) {
            chunk.getWorld().getChunkAt(chunk.getX(), chunk.getZ());
        }
        ChunkAccess handle = chunk.getHandle(ChunkStatus.FULL);
        Collection<org.bukkit.block.BlockState> entities = new ArrayList<>();
        for (BlockPos position : handle.getBlockEntitiesPos()) {
            Block block = chunk.getWorld().getBlockAt(position.getX(), position.getY(), position.getZ());
            if (predicate.test(block)) {
                entities.add(block.getState());
            }
        }
        return entities;
    }

    @SuppressWarnings("unchecked")
    public static ChunkSnapshot snapshot(
            CraftChunk chunk,
            boolean includeMaxBlockY,
            boolean includeBiome,
            boolean includeBiomeTempRain,
            boolean includeLightData
    ) {
        if (includeLightData) {
            return chunk.getChunkSnapshot(includeMaxBlockY, includeBiome, includeBiomeTempRain);
        }
        ChunkAccess handle = chunk.getHandle(ChunkStatus.FULL);
        LevelChunkSection[] sections = handle.getSections();
        PalettedContainer<BlockState>[] blockIds = new PalettedContainer[sections.length];
        boolean[] empty = new boolean[sections.length];
        PalettedContainerRO<Holder<Biome>>[] biomes = (includeBiome || includeBiomeTempRain)
            ? new PalettedContainer[sections.length]
            : null;
        var registry = chunk.getCraftWorld().getHandle().registryAccess().registryOrThrow(Registries.BIOME);
        for (int i = 0; i < sections.length; i++) {
            empty[i] = sections[i].hasOnlyAir();
            blockIds[i] = sections[i].getStates().copy();
            if (biomes != null) {
                biomes[i] = sections[i].getBiomes().recreate();
            }
        }
        Heightmap heightmap = null;
        if (includeMaxBlockY) {
            heightmap = new Heightmap(handle, Heightmap.Types.MOTION_BLOCKING);
            heightmap.setRawData(
                handle,
                Heightmap.Types.MOTION_BLOCKING,
                handle.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING).getRawData()
            );
        }
        try {
            Constructor<CraftChunkSnapshot> constructor = CraftChunkSnapshot.class.getDeclaredConstructor(
                int.class,
                int.class,
                int.class,
                int.class,
                String.class,
                long.class,
                PalettedContainer[].class,
                byte[][].class,
                byte[][].class,
                boolean[].class,
                Heightmap.class,
                net.minecraft.core.Registry.class,
                PalettedContainerRO[].class
            );
            constructor.setAccessible(true);
            return constructor.newInstance(
                chunk.getX(),
                chunk.getZ(),
                handle.getMinBuildHeight(),
                handle.getMaxBuildHeight(),
                chunk.getWorld().getName(),
                chunk.getWorld().getFullTime(),
                blockIds,
                null,
                null,
                empty,
                heightmap,
                registry,
                biomes
            );
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Could not build a chunk snapshot without light data", ex);
        }
    }
}
