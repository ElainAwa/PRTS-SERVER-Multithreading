/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftLivingEntity.class, remap = false)
public abstract class Paperentity_CraftLivingEntityMixin {

    public void broadcastSlotBreak(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void broadcastSlotBreak(org.bukkit.inventory.EquipmentSlot arg0, java.util.Collection arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean canUseEquipmentSlot(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void clearActiveItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean clearActivePotionEffects() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void completeUsingActiveItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void damageItemStack(org.bukkit.inventory.EquipmentSlot arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack damageItemStack(org.bukkit.inventory.ItemStack arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getActiveItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.EquipmentSlot getActiveItemHand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getActiveItemRemainingTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getActiveItemUsedTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getArrowsStuck() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getBeeStingerCooldown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getBeeStingersInBody() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getBodyYaw() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getForwardsMovement() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getHurtDirection() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getNextArrowRemoval() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getNextBeeStingerRemoval() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getShieldBlockingDelay() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getSidewaysMovement() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.Block getTargetBlock(
            int arg0,
            com.destroystokyo.paper.block.TargetBlockInfo.FluidMode arg1
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.BlockFace getTargetBlockFace(
            int arg0,
            com.destroystokyo.paper.block.TargetBlockInfo.FluidMode arg1
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.BlockFace getTargetBlockFace(int arg0, org.bukkit.FluidCollisionMode arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.block.TargetBlockInfo getTargetBlockInfo(
            int arg0,
            com.destroystokyo.paper.block.TargetBlockInfo.FluidMode arg1
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Entity getTargetEntity(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.entity.TargetEntityInfo getTargetEntityInfo(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getUpwardsMovement() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasActiveItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasLineOfSight(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void heal(double arg0, org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isJumping() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void knockback(double arg0, double arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Projectile launchProjectile(
            java.lang.Class arg0,
            org.bukkit.util.Vector arg1,
            java.util.function.Consumer arg2
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void playPickupItemAnimation(org.bukkit.entity.Item arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.util.RayTraceResult rayTraceEntities(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void registerAttribute(org.bukkit.attribute.Attribute arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setActiveItemRemainingTime(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setArrowsInBody(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setArrowsStuck(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setBeeStingerCooldown(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setBeeStingersInBody(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setBodyYaw(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHurtDirection(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setJumping(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setKiller(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setNextArrowRemoval(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setNextBeeStingerRemoval(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setShieldBlockingDelay(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void startUsingItem(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
