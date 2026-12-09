/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicLong;

/** Tracks a monotonic dirty revision on {@link ChunkAccess} so saves never clear newer edits. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(ChunkAccess.class)
public abstract class PrtsChunkDirtyRevisionMixin implements SaveParallelRuntime.DirtyRevision {

    @Unique
    private final AtomicLong prts$dirtyRevision = new AtomicLong(1L);

    @Override
    public long prts$dirtyRevision() {
        return this.prts$dirtyRevision.get();
    }

    @Override
    public long prts$markDirtyRevision() {
        return this.prts$dirtyRevision.incrementAndGet();
    }

    @Inject(method = "setUnsaved", at = @At("HEAD"), require = 1)
    private void prts$bumpRevisionWhenMarkedUnsaved(boolean unsaved, CallbackInfo ci) {
        if (unsaved) {
            this.prts$dirtyRevision.incrementAndGet();
        }
    }
}
