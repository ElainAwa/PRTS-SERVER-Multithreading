/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.be;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.server.level.TickingTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tracks chunk crossings into or out of the BLOCK_TICKING (< 33) range with a bounded
 * main-thread ring buffer so steady-state BE waves can absorb non-BE wild-chunk crossings. */
@Mixin(TickingTracker.class)
public abstract class PrtsTickingTrackerEpochMixin
        implements OwnerReadDemand.TickingRangeEpochBridge {

    @Unique
    private static final int PRTS_RING_SIZE = 256;

    @Shadow
    protected Long2ByteMap chunks;

    @Unique
    private volatile long prts$tickingRangeEpoch;

    @Unique
    private final long[] prts$changedChunksRing = new long[PRTS_RING_SIZE];

    @Inject(method = "setLevel(JI)V", at = @At("HEAD"))
    private void prts$trackBlockTickingRangeBoundary(long pos, int level, CallbackInfo ci) {
        byte prev = this.chunks.get(pos);
        if ((prev < 33) != (level < 33)) {
            long next = this.prts$tickingRangeEpoch + 1L;
            this.prts$changedChunksRing[(int) (next & (PRTS_RING_SIZE - 1))] = pos;
            this.prts$tickingRangeEpoch = next;
        }
    }

    @Override
    public long prts$tickingRangeEpoch() {
        return this.prts$tickingRangeEpoch;
    }

    @Override
    public boolean prts$copyChangedTickingChunksSince(long sinceEpoch, LongOpenHashSet out) {
        long cur = this.prts$tickingRangeEpoch;
        if (sinceEpoch < 0L || cur < sinceEpoch) {
            return false;
        }
        long diff = cur - sinceEpoch;
        if (diff == 0L) {
            return true;
        }
        if (diff > PRTS_RING_SIZE) {
            return false;
        }
        for (long e = sinceEpoch + 1L; e <= cur; e++) {
            out.add(this.prts$changedChunksRing[(int) (e & (PRTS_RING_SIZE - 1))]);
        }
        return true;
    }
}
