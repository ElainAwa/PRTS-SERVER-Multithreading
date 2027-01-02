/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** Tracks a monotonic dirty revision on {@link ChunkAccess} so saves never clear newer edits,
 * and exposes a read-only pending-BE check for 3D section fail-closed guards. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(ChunkAccess.class)
public abstract class PrtsChunkDirtyRevisionMixin
    implements SaveParallelRuntime.DirtyRevision, ModWaveScope.PendingBeAccess {

    @Shadow
    @Final
    protected Map<BlockPos, CompoundTag> pendingBlockEntities;

    @Unique
    private final AtomicLong prts$dirtyRevision = new AtomicLong(1L);

    @Override
    public boolean prts$hasPendingBlockEntity(BlockPos pos) {
        return !this.pendingBlockEntities.isEmpty() && this.pendingBlockEntities.containsKey(pos);
    }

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

    @Inject(method = "setBlockEntityNbt(Lnet/minecraft/nbt/CompoundTag;)V", at = @At("HEAD"))
    private void prts$failClosedSectionSetBlockEntityNbt(CompoundTag tag, CallbackInfo ci) {
        ModWaveScope scope = ModWaveScope.current();
        if (scope != null && scope.isSectionScoped()) {
            BlockPos pos = tag != null
                ? net.minecraft.world.level.block.entity.BlockEntity.getPosFromTag(tag) : null;
            throw scope.failClosedSectionEscape(pos);
        }
    }
}
