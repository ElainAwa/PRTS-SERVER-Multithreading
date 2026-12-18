/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftArmorStand.class, remap = false)
public abstract class Paperentity_CraftArmorStandMixin {

    public void addDisabledSlots(org.bukkit.inventory.EquipmentSlot[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean canMove() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean canTick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.math.Rotations getBodyRotations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set getDisabledSlots() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.math.Rotations getHeadRotations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getItem(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.math.Rotations getLeftArmRotations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.math.Rotations getLeftLegRotations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.math.Rotations getRightArmRotations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.math.Rotations getRightLegRotations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isSlotDisabled(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void removeDisabledSlots(org.bukkit.inventory.EquipmentSlot[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setBodyRotations(io.papermc.paper.math.Rotations arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCanMove(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCanTick(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDisabledSlots(org.bukkit.inventory.EquipmentSlot[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHeadRotations(io.papermc.paper.math.Rotations arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setItem(org.bukkit.inventory.EquipmentSlot arg0, org.bukkit.inventory.ItemStack arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLeftArmRotations(io.papermc.paper.math.Rotations arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLeftLegRotations(io.papermc.paper.math.Rotations arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setRightArmRotations(io.papermc.paper.math.Rotations arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setRightLegRotations(io.papermc.paper.math.Rotations arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
