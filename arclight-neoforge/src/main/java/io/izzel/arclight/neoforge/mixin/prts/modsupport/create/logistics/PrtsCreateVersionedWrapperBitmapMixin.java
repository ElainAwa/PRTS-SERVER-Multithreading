/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/** Exposes authoritative epoch tracking (combining wrapper version and inner handler epoch)
 * and non-empty slot bitmap traversal on Create VersionedInventoryWrapper instances. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryWrapper", remap = false)
public abstract class PrtsCreateVersionedWrapperBitmapMixin
    implements PrtsInventoryEpoch.EpochTracked, PrtsInventoryEpoch.NonEmptyBitmapHandler {

    @Shadow(remap = false)
    private IItemHandlerModifiable inventory;

    @Shadow(remap = false)
    private int version;

    @Shadow(remap = false)
    private int id;

    @Shadow(remap = false)
    public abstract void incrementVersion();

    @Override
    public long prts$epochId() {
        return 0x8000000000000000L | Integer.toUnsignedLong(this.id);
    }

    @Override
    public long prts$inventoryEpoch() {
        long ver = Integer.toUnsignedLong(this.version);
        if (this.inventory instanceof PrtsInventoryEpoch.EpochTracked et && et.prts$isEpochAuthoritative()) {
            return PrtsInventoryEpoch.mixChildEpoch(ver, et.prts$inventoryEpoch());
        }
        return ver;
    }

    @Override
    public boolean prts$isEpochAuthoritative() {
        return true;
    }

    @Override
    public void prts$bumpInventoryEpoch() {
        this.incrementVersion();
    }

    @Override
    public boolean prts$bitmapReady() {
        return this.inventory instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp && bmp.prts$bitmapReady();
    }

    @Override
    public int prts$nextNonEmptySlot(int fromSlot) {
        if (this.inventory instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp) {
            return bmp.prts$nextNonEmptySlot(fromSlot);
        }
        return -1;
    }

    @Override
    public int prts$nonEmptyCount() {
        if (this.inventory instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp) {
            return bmp.prts$nonEmptyCount();
        }
        return 0;
    }

    @Override
    public void prts$invalidateBitmap() {
        this.incrementVersion();
        if (this.inventory instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp) {
            bmp.prts$invalidateBitmap();
        }
    }
}
