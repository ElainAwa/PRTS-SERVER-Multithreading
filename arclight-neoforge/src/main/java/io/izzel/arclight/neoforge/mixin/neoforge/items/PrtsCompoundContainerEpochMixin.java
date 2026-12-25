/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.neoforge.items;

import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** Aggregates authoritative inventory epochs across both halves of a double-chest CompoundContainer. */
@Mixin(CompoundContainer.class)
public abstract class PrtsCompoundContainerEpochMixin implements PrtsInventoryEpoch.EpochTracked {

    @Shadow
    @Final
    public Container container1;

    @Shadow
    @Final
    public Container container2;

    @Override
    public long prts$epochId() {
        if (this.container1 instanceof PrtsInventoryEpoch.EpochTracked et1
            && this.container2 instanceof PrtsInventoryEpoch.EpochTracked et2) {
            long id = PrtsInventoryEpoch.mixChildEpoch(et1.prts$epochId(), et2.prts$epochId());
            return id == 0L ? 1L : id;
        }
        return 0L;
    }

    @Override
    public long prts$inventoryEpoch() {
        long acc = 0L;
        if (this.container1 instanceof PrtsInventoryEpoch.EpochTracked et1) {
            acc = PrtsInventoryEpoch.mixChildEpoch(acc, et1.prts$inventoryEpoch());
        }
        if (this.container2 instanceof PrtsInventoryEpoch.EpochTracked et2) {
            acc = PrtsInventoryEpoch.mixChildEpoch(acc, et2.prts$inventoryEpoch());
        }
        return acc;
    }

    @Override
    public boolean prts$isEpochAuthoritative() {
        return ((Object) this).getClass() == CompoundContainer.class
            && this.container1 instanceof PrtsInventoryEpoch.EpochTracked et1
            && et1.prts$isEpochAuthoritative()
            && this.container2 instanceof PrtsInventoryEpoch.EpochTracked et2
            && et2.prts$isEpochAuthoritative();
    }

    @Override
    public void prts$bumpInventoryEpoch() {
        if (this.container1 instanceof PrtsInventoryEpoch.EpochTracked et1) {
            et1.prts$bumpInventoryEpoch();
        }
        if (this.container2 instanceof PrtsInventoryEpoch.EpochTracked et2) {
            et2.prts$bumpInventoryEpoch();
        }
    }
}
