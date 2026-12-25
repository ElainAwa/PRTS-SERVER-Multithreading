/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.neoforge.items;

import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.wrapper.CombinedInvWrapper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Aggregates child inventory epochs and non-empty slot bitmaps across CombinedInvWrapper and
 * SameSizeCombinedInvWrapper only when every child handler is authoritative. */
@Mixin(CombinedInvWrapper.class)
public abstract class PrtsCombinedInvWrapperEpochMixin
    implements PrtsInventoryEpoch.EpochTracked, PrtsInventoryEpoch.NonEmptyBitmapHandler {

    @Shadow(remap = false)
    @Final
    protected IItemHandlerModifiable[] itemHandler;

    @Shadow(remap = false)
    @Final
    protected int[] baseIndex;

    @Shadow(remap = false)
    @Final
    protected int slotCount;

    @Shadow(remap = false)
    protected abstract int getIndexForSlot(int slot);

    @Unique
    private long prts$epochId;
    @Unique
    private volatile long prts$structuralEpoch;
    @Unique
    private boolean prts$allEpochAuthoritative;
    @Unique
    private boolean prts$allBitmapReady;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$classifyChildren(IItemHandlerModifiable[] handlers, CallbackInfo ci) {
        if (!PrtsInventoryEpoch.isAuthoritativeCombinedClass(this.getClass()) || this.itemHandler == null) {
            this.prts$allEpochAuthoritative = false;
            this.prts$allBitmapReady = false;
            return;
        }
        boolean epochOk = true;
        boolean bitmapOk = true;
        long stableId = 0x517CC1B727220A95L;
        for (IItemHandlerModifiable child : this.itemHandler) {
            if (!(child instanceof PrtsInventoryEpoch.EpochTracked et) || !et.prts$isEpochAuthoritative()) {
                epochOk = false;
                bitmapOk = false;
                break;
            }
            stableId = PrtsInventoryEpoch.mixChildEpoch(stableId, et.prts$epochId());
            if (!(child instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler)) {
                bitmapOk = false;
            }
        }
        this.prts$epochId = epochOk ? (stableId == 0L ? 1L : stableId) : 0L;
        this.prts$allEpochAuthoritative = epochOk;
        this.prts$allBitmapReady = bitmapOk;
    }

    @Override
    public long prts$epochId() {
        return this.prts$epochId;
    }

    @Override
    public long prts$inventoryEpoch() {
        long acc = this.prts$structuralEpoch;
        IItemHandlerModifiable[] children = this.itemHandler;
        if (children != null) {
            for (int i = 0; i < children.length; i++) {
                IItemHandlerModifiable child = children[i];
                if (child instanceof PrtsInventoryEpoch.EpochTracked et) {
                    acc = PrtsInventoryEpoch.mixChildEpoch(acc, et.prts$inventoryEpoch());
                }
            }
        }
        return acc;
    }

    @Override
    public boolean prts$isEpochAuthoritative() {
        return this.prts$allEpochAuthoritative;
    }

    @Override
    public void prts$bumpInventoryEpoch() {
        this.prts$structuralEpoch++;
    }

    @Override
    public boolean prts$bitmapReady() {
        if (!this.prts$allBitmapReady || this.itemHandler == null) {
            return false;
        }
        for (IItemHandlerModifiable child : this.itemHandler) {
            if (!(child instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp) || !bmp.prts$bitmapReady()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int prts$nextNonEmptySlot(int fromSlot) {
        if (!this.prts$allBitmapReady || fromSlot >= this.slotCount) {
            return -1;
        }
        int start = Math.max(0, fromSlot);
        int idx = this.getIndexForSlot(start);
        if (idx < 0 || idx >= this.itemHandler.length) {
            return -1;
        }
        int base = idx == 0 ? 0 : this.baseIndex[idx - 1];
        int localStart = start - base;
        for (int i = idx; i < this.itemHandler.length; i++) {
            int subBase = i == 0 ? 0 : this.baseIndex[i - 1];
            PrtsInventoryEpoch.NonEmptyBitmapHandler bmp =
                (PrtsInventoryEpoch.NonEmptyBitmapHandler) this.itemHandler[i];
            int local = bmp.prts$nextNonEmptySlot(i == idx ? localStart : 0);
            if (local >= 0) {
                int combined = subBase + local;
                if (combined < this.slotCount) {
                    return combined;
                }
            }
        }
        return -1;
    }

    @Override
    public int prts$nonEmptyCount() {
        if (!this.prts$allBitmapReady || this.itemHandler == null) {
            return 0;
        }
        int sum = 0;
        for (IItemHandlerModifiable child : this.itemHandler) {
            sum += ((PrtsInventoryEpoch.NonEmptyBitmapHandler) child).prts$nonEmptyCount();
        }
        return sum;
    }

    @Override
    public void prts$invalidateBitmap() {
        this.prts$structuralEpoch++;
        if (this.itemHandler != null) {
            for (IItemHandlerModifiable child : this.itemHandler) {
                if (child instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp) {
                    bmp.prts$invalidateBitmap();
                }
            }
        }
    }
}
