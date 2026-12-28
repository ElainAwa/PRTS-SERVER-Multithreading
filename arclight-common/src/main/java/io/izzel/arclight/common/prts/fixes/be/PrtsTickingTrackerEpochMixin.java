/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.be;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import net.minecraft.server.level.TickingTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tracks chunk crossings into or out of the BLOCK_TICKING (< 33) range with zero false
 * invalidations on intra-range ticket changes so steady-state BE waves can skip full re-scans. */
@Mixin(TickingTracker.class)
public abstract class PrtsTickingTrackerEpochMixin
        implements OwnerReadDemand.TickingRangeEpochBridge {

    @Shadow
    protected Long2ByteMap chunks;

    @Unique
    private volatile long prts$tickingRangeEpoch;

    @Inject(method = "setLevel(JI)V", at = @At("HEAD"))
    private void prts$trackBlockTickingRangeBoundary(long pos, int level, CallbackInfo ci) {
        byte prev = this.chunks.get(pos);
        if ((prev < 33) != (level < 33)) {
            this.prts$tickingRangeEpoch++;
        }
    }

    @Override
    public long prts$tickingRangeEpoch() {
        return this.prts$tickingRangeEpoch;
    }
}
