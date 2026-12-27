/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.storage;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/** Propagates in-place menu stack mutations on MineColonies RackInventory to onContentsChanged
 * so TileEntityRack content snapshots, freeSlots, and warehouse item indexes stay exact. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.api.tileentities.AbstractTileEntityRack$RackInventory", remap = false)
public abstract class PrtsMineColoniesRackInventoryMixin implements PrtsInventoryEpoch.InPlaceSlotChangeBridge {

    @Shadow(remap = false)
    protected abstract void onContentsChanged(int slot);

    @Override
    public void prts$onInPlaceSlotChanged(int slot) {
        this.onContentsChanged(slot);
    }
}
