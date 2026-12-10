/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.ArmorStand.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.ArmorStand.class, remap = false)
public interface PaperArmorStandApiMixin {

    public default boolean canMove() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setCanMove(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.EntityEquipment getEquipment() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean canTick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setCanTick(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack getItem(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setItem(org.bukkit.inventory.EquipmentSlot arg0, org.bukkit.inventory.ItemStack arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Set<org.bukkit.inventory.EquipmentSlot> getDisabledSlots() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setDisabledSlots(org.bukkit.inventory.EquipmentSlot... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void addDisabledSlots(org.bukkit.inventory.EquipmentSlot... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void removeDisabledSlots(org.bukkit.inventory.EquipmentSlot... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isSlotDisabled(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.math.Rotations getBodyRotations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setBodyRotations(io.papermc.paper.math.Rotations arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.math.Rotations getLeftArmRotations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setLeftArmRotations(io.papermc.paper.math.Rotations arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.math.Rotations getRightArmRotations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setRightArmRotations(io.papermc.paper.math.Rotations arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.math.Rotations getLeftLegRotations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setLeftLegRotations(io.papermc.paper.math.Rotations arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.math.Rotations getRightLegRotations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setRightLegRotations(io.papermc.paper.math.Rotations arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.math.Rotations getHeadRotations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setHeadRotations(io.papermc.paper.math.Rotations arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
