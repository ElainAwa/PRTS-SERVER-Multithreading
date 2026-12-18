/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftHumanEntity.class, remap = false)
public abstract class Paperentity_CraftHumanEntityMixin {

    public void closeInventory(org.bukkit.event.inventory.InventoryCloseEvent.Reason arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.FishHook getFishHook() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getPotentialBedLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isDeeplySleeping() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void openSign(org.bukkit.block.Sign arg0, org.bukkit.block.sign.Side arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Entity releaseLeftShoulderEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Entity releaseRightShoulderEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHurtDirection(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
