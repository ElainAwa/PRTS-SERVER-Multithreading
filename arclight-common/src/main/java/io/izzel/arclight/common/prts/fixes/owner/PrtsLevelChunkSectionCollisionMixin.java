/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ScalarBlockCollisionEngine;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.atomic.AtomicInteger;

/** Maintains a lazily allocated 1 KB {@code long[128]} 2-bit collision bitmap per
 * {@link LevelChunkSection}, guarded by a Dekker write-sequence handshake so concurrent
 * {@code setBlockState} writes can never leave a stale bitmap published. */
@Mixin(LevelChunkSection.class)
public abstract class PrtsLevelChunkSectionCollisionMixin
    implements ScalarBlockCollisionEngine.SectionCollisionBitmapBridge {

    @Shadow
    @Final
    private PalettedContainer<BlockState> states;

    @Shadow
    public abstract boolean hasOnlyAir();

    @Unique
    private final Object prts$bitmapInitLock = new Object();

    @Unique
    private final AtomicInteger prts$bitmapWriteSeq = new AtomicInteger();

    @Unique
    private volatile long[] prts$collisionBitmap;

    @Override
    public int prts$getCollisionCode(int lx, int ly, int lz) {
        if (this.hasOnlyAir()) {
            return ScalarBlockCollisionEngine.CODE_AIR;
        }
        long[] bitmap = this.prts$ensureCollisionBitmap();
        if (bitmap == null) {
            return ScalarBlockCollisionEngine.collisionCodeOf(this.states.get(lx, ly, lz));
        }
        return ScalarBlockCollisionEngine.readBitmap(bitmap, lx, ly, lz);
    }

    @Override
    public long[] prts$ensureCollisionBitmap() {
        long[] existing = this.prts$collisionBitmap;
        if (existing != null) {
            return existing;
        }
        return this.prts$initCollisionBitmap();
    }

    @Unique
    private long[] prts$initCollisionBitmap() {
        for (int attempt = 0; attempt < 4; attempt++) {
            int seqBefore = this.prts$bitmapWriteSeq.get();
            long[] existing = this.prts$collisionBitmap;
            if (existing != null) {
                return existing;
            }
            long[] built = new long[128];
            if (!this.hasOnlyAir()) {
                PalettedContainer<BlockState> container = this.states;
                for (int ly = 0; ly < 16; ly++) {
                    int yBase = ly << 8;
                    for (int lz = 0; lz < 16; lz++) {
                        int yzBase = yBase | (lz << 4);
                        for (int lx = 0; lx < 16; lx++) {
                            BlockState state = container.get(lx, ly, lz);
                            int code = ScalarBlockCollisionEngine.collisionCodeOf(state);
                            if (code != 0) {
                                int idx = yzBase | lx;
                                built[idx >>> 5] |= ((long) (code & 3)) << ((idx & 31) << 1);
                            }
                        }
                    }
                }
            }
            synchronized (this.prts$bitmapInitLock) {
                existing = this.prts$collisionBitmap;
                if (existing != null) {
                    return existing;
                }
                if (this.prts$bitmapWriteSeq.get() != seqBefore) {
                    continue;
                }
                this.prts$collisionBitmap = built;
                // Dekker re-check: paired with writeSeq.incrementAndGet() -> volatile read bitmap
                // in setBlockState, guarantees either the writer updated built or we observe its seq.
                if (this.prts$bitmapWriteSeq.get() != seqBefore) {
                    this.prts$collisionBitmap = null;
                    continue;
                }
                return built;
            }
        }
        return null;
    }

    @Inject(
        method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At("RETURN"))
    private void prts$syncCollisionBitmapOnWrite(int lx, int ly, int lz, BlockState state, boolean useLocks,
                                                 CallbackInfoReturnable<BlockState> cir) {
        this.prts$bitmapWriteSeq.incrementAndGet();
        long[] bitmap = this.prts$collisionBitmap;
        if (bitmap != null) {
            ScalarBlockCollisionEngine.writeBitmap(
                bitmap, lx, ly, lz, ScalarBlockCollisionEngine.collisionCodeOf(state));
        }
    }

    @Inject(method = "read(Lnet/minecraft/network/FriendlyByteBuf;)V", at = @At("TAIL"))
    private void prts$invalidateCollisionBitmapOnRead(FriendlyByteBuf buf, CallbackInfo ci) {
        this.prts$bitmapWriteSeq.incrementAndGet();
        this.prts$collisionBitmap = null;
    }

    @Inject(method = "recalcBlockCounts()V", at = @At("TAIL"))
    private void prts$invalidateCollisionBitmapOnRecalc(CallbackInfo ci) {
        this.prts$bitmapWriteSeq.incrementAndGet();
        this.prts$collisionBitmap = null;
    }
}
