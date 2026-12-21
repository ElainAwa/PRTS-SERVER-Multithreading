/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperArmorStands;
import org.bukkit.craftbukkit.v.entity.CraftArmorStand;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftArmorStand.class, remap = false)
public abstract class Paperentity_CraftArmorStandMixin {

    private CraftArmorStand self() {
        return (CraftArmorStand) (Object) this;
    }

    public void addDisabledSlots(org.bukkit.inventory.EquipmentSlot[] arg0) {
        PaperArmorStands.addDisabledSlots(this.self(), arg0);
    }

    public boolean canMove() {
        return PaperArmorStands.canMove(this.self());
    }

    public boolean canTick() {
        return PaperArmorStands.canTick(this.self());
    }

    public io.papermc.paper.math.Rotations getBodyRotations() {
        return PaperArmorStands.getBodyRotations(this.self());
    }

    public java.util.Set getDisabledSlots() {
        return PaperArmorStands.getDisabledSlots(this.self());
    }

    public io.papermc.paper.math.Rotations getHeadRotations() {
        return PaperArmorStands.getHeadRotations(this.self());
    }

    public org.bukkit.inventory.ItemStack getItem(org.bukkit.inventory.EquipmentSlot arg0) {
        return PaperArmorStands.getItem(this.self(), arg0);
    }

    public io.papermc.paper.math.Rotations getLeftArmRotations() {
        return PaperArmorStands.getLeftArmRotations(this.self());
    }

    public io.papermc.paper.math.Rotations getLeftLegRotations() {
        return PaperArmorStands.getLeftLegRotations(this.self());
    }

    public io.papermc.paper.math.Rotations getRightArmRotations() {
        return PaperArmorStands.getRightArmRotations(this.self());
    }

    public io.papermc.paper.math.Rotations getRightLegRotations() {
        return PaperArmorStands.getRightLegRotations(this.self());
    }

    public boolean isSlotDisabled(org.bukkit.inventory.EquipmentSlot arg0) {
        return PaperArmorStands.isSlotDisabled(this.self(), arg0);
    }

    public void removeDisabledSlots(org.bukkit.inventory.EquipmentSlot[] arg0) {
        PaperArmorStands.removeDisabledSlots(this.self(), arg0);
    }

    public void setBodyRotations(io.papermc.paper.math.Rotations arg0) {
        PaperArmorStands.setBodyRotations(this.self(), arg0);
    }

    public void setCanMove(boolean arg0) {
        PaperArmorStands.setCanMove(this.self(), arg0);
    }

    public void setCanTick(boolean arg0) {
        PaperArmorStands.setCanTick(this.self(), arg0);
    }

    public void setDisabledSlots(org.bukkit.inventory.EquipmentSlot[] arg0) {
        PaperArmorStands.setDisabledSlots(this.self(), arg0);
    }

    public void setHeadRotations(io.papermc.paper.math.Rotations arg0) {
        PaperArmorStands.setHeadRotations(this.self(), arg0);
    }

    public void setItem(org.bukkit.inventory.EquipmentSlot arg0, org.bukkit.inventory.ItemStack arg1) {
        PaperArmorStands.setItem(this.self(), arg0, arg1);
    }

    public void setLeftArmRotations(io.papermc.paper.math.Rotations arg0) {
        PaperArmorStands.setLeftArmRotations(this.self(), arg0);
    }

    public void setLeftLegRotations(io.papermc.paper.math.Rotations arg0) {
        PaperArmorStands.setLeftLegRotations(this.self(), arg0);
    }

    public void setRightArmRotations(io.papermc.paper.math.Rotations arg0) {
        PaperArmorStands.setRightArmRotations(this.self(), arg0);
    }

    public void setRightLegRotations(io.papermc.paper.math.Rotations arg0) {
        PaperArmorStands.setRightLegRotations(this.self(), arg0);
    }
}
