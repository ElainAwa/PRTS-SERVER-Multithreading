/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.HumanEntity.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.HumanEntity.class, remap = false)
public interface PaperHumanEntityApiMixin {

    public default org.bukkit.inventory.EntityEquipment getEquipment() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.InventoryView openAnvil(org.bukkit.Location arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.InventoryView openCartographyTable(org.bukkit.Location arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.InventoryView openGrindstone(org.bukkit.Location arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.InventoryView openLoom(org.bukkit.Location arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.InventoryView openSmithingTable(org.bukkit.Location arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.InventoryView openStonecutter(org.bukkit.Location arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void closeInventory(org.bukkit.event.inventory.InventoryCloseEvent.Reason arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setHurtDirection(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isDeeplySleeping() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Location getPotentialBedLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.FishHook getFishHook() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.Entity releaseLeftShoulderEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.Entity releaseRightShoulderEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void openSign(org.bukkit.block.Sign arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void openSign(org.bukkit.block.Sign arg0, org.bukkit.block.sign.Side arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
