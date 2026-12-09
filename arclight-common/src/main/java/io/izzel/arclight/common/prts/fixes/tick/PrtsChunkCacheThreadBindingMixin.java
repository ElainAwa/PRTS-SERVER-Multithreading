/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime;
import net.minecraft.server.level.ServerChunkCache;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

/** Exposes ServerChunkCache.mainThread binding for MultiWorldTickRuntime's dedicated world worker phase. */
@Mixin(ServerChunkCache.class)
public abstract class PrtsChunkCacheThreadBindingMixin implements MultiWorldTickRuntime.ChunkCacheThreadBridge {

    @Shadow
    @Final
    @Mutable
    Thread mainThread;

    @org.spongepowered.asm.mixin.Unique
    private volatile Thread prts$ownerThread;

    @Override
    public Thread prts$swapChunkMainThread(Thread next) {
        Thread prior = this.mainThread;
        this.mainThread = next;
        this.prts$ownerThread = next;
        return prior;
    }

    @Override
    public Thread prts$chunkMainThread() {
        Thread owner = this.prts$ownerThread;
        return owner != null ? owner : this.mainThread;
    }
}
