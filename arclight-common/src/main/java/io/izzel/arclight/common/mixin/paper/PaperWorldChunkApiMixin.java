/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper;

import io.izzel.arclight.common.paper.PaperChunkLoads;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.spongepowered.asm.mixin.Mixin;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

@Mixin(value = World.class, remap = false)
public interface PaperWorldChunkApiMixin {
    // Adds the async chunk lookups on World, the type plugins hold.
    // The two-argument form starts generation. A non-CraftWorld completes with null.
    // Location and block forms use those chunk coordinates. Callbacks accept that future.

    /** Returns the chunk at these coordinates, generating it when it is not loaded. */
    default CompletableFuture<Chunk> getChunkAtAsync(int x, int z) {
        return this.getChunkAtAsync(x, z, true);
    }

    /** Returns the chunk at these coordinates, generating it only when asked. */
    default CompletableFuture<Chunk> getChunkAtAsync(int x, int z, boolean generate) {
        if (!(this instanceof CraftWorld world)) {
            return CompletableFuture.completedFuture(null);
        }
        ServerLevel level = world.getHandle();
        ServerChunkCache cache = level.getChunkSource();
        return PaperChunkLoads.bukkitChunk(
            cache.getChunkFuture(x, z, ChunkStatus.FULL, PaperChunkLoads.generationFlag(generate)));
    }

    default void getChunkAtAsync(int x, int z, World.ChunkLoadCallback callback) {
        PaperChunkLoads.whenLoaded(this.getChunkAtAsync(x, z, true), Objects.requireNonNull(callback));
    }

    default void getChunkAtAsync(Location location, World.ChunkLoadCallback callback) {
        PaperChunkLoads.whenLoaded(this.getChunkAtAsync(location, true), Objects.requireNonNull(callback));
    }

    default void getChunkAtAsync(Block block, World.ChunkLoadCallback callback) {
        PaperChunkLoads.whenLoaded(this.getChunkAtAsync(block, true), Objects.requireNonNull(callback));
    }

    default void getChunkAtAsync(int x, int z, Consumer<? super Chunk> callback) {
        PaperChunkLoads.whenLoaded(this.getChunkAtAsync(x, z, true), callback);
    }

    default void getChunkAtAsync(int x, int z, boolean generate, Consumer<? super Chunk> callback) {
        PaperChunkLoads.whenLoaded(this.getChunkAtAsync(x, z, generate), callback);
    }

    default void getChunkAtAsync(Location location, Consumer<? super Chunk> callback) {
        this.getChunkAtAsync(PaperChunkCoordinates.chunkX(location), PaperChunkCoordinates.chunkZ(location), true,
                callback);
    }

    default void getChunkAtAsync(Location location, boolean generate, Consumer<? super Chunk> callback) {
        this.getChunkAtAsync(PaperChunkCoordinates.chunkX(location), PaperChunkCoordinates.chunkZ(location), generate,
                callback);
    }

    default void getChunkAtAsync(Block block, Consumer<? super Chunk> callback) {
        this.getChunkAtAsync(PaperChunkCoordinates.chunkX(block), PaperChunkCoordinates.chunkZ(block), true, callback);
    }

    default void getChunkAtAsync(Block block, boolean generate, Consumer<? super Chunk> callback) {
        this.getChunkAtAsync(PaperChunkCoordinates.chunkX(block), PaperChunkCoordinates.chunkZ(block), generate,
                callback);
    }

    default CompletableFuture<Chunk> getChunkAtAsync(Location location) {
        return this.getChunkAtAsync(PaperChunkCoordinates.chunkX(location), PaperChunkCoordinates.chunkZ(location),
                true);
    }

    default CompletableFuture<Chunk> getChunkAtAsync(Location location, boolean generate) {
        return this.getChunkAtAsync(PaperChunkCoordinates.chunkX(location), PaperChunkCoordinates.chunkZ(location),
                generate);
    }

    default CompletableFuture<Chunk> getChunkAtAsync(Block block) {
        return this.getChunkAtAsync(PaperChunkCoordinates.chunkX(block), PaperChunkCoordinates.chunkZ(block), true);
    }

    default CompletableFuture<Chunk> getChunkAtAsync(Block block, boolean generate) {
        return this.getChunkAtAsync(PaperChunkCoordinates.chunkX(block), PaperChunkCoordinates.chunkZ(block), generate);
    }

    default CompletableFuture<Chunk> getChunkAtAsync(int x, int z, boolean generate, boolean urgent) {
        if (urgent) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
        return this.getChunkAtAsync(x, z, generate);
    }

}
