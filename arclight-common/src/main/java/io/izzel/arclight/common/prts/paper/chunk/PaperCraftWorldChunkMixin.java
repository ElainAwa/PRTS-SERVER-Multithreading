/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.chunk;

import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@Mixin(value = CraftWorld.class, remap = false)
public abstract class PaperCraftWorldChunkMixin {

    @Shadow
    public abstract net.minecraft.server.level.ServerLevel getHandle();

    public CompletableFuture<Chunk> getChunkAtAsync(int x, int z, boolean generate, boolean urgent) {
        if (urgent) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
        return PaperChunkLoads.load(this.getHandle(), x, z, generate);
    }

    public int getEntityCount() {
        return ((World) (Object) this).getEntities().size();
    }

    public int getPlayerCount() {
        return ((World) (Object) this).getPlayers().size();
    }

    public int getChunkCount() {
        return ((World) (Object) this).getLoadedChunks().length;
    }

    public Entity getEntity(UUID uuid) {
        for (Entity entity : ((World) (Object) this).getEntities()) {
            if (uuid.equals(entity.getUniqueId())) {
                return entity;
            }
        }
        return null;
    }
}
