/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import javax.annotation.Nullable;

/** Serves Level.getChunkForCollisions via non-blocking getChunkNow on ServerLevel so entity
 * collision checks adjacent to asynchronously generating chunks never stall the main thread. */
@Mixin(ServerLevel.class)
public abstract class PrtsCollisionChunkNowMixin {

    @Shadow
    @Final
    private ServerChunkCache chunkSource;

    @Nullable
    public BlockGetter getChunkForCollisions(int chunkX, int chunkZ) {
        if (KernelSettings.entityOrChunkParallelFast()) {
            return this.chunkSource.getChunkNow(chunkX, chunkZ);
        }
        return this.chunkSource.getChunkForLighting(chunkX, chunkZ);
    }
}
