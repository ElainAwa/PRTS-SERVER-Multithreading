/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.LivingEntity.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.LivingEntity.class, remap = false)
public interface PaperLivingEntityApiMixin {

    public default org.bukkit.block.Block getTargetBlock(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.Block getTargetBlock(
            int arg0, com.destroystokyo.paper.block.TargetBlockInfo.FluidMode arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.BlockFace getTargetBlockFace(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.BlockFace getTargetBlockFace(
            int arg0, com.destroystokyo.paper.block.TargetBlockInfo.FluidMode arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.BlockFace getTargetBlockFace(int arg0, org.bukkit.FluidCollisionMode arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.block.TargetBlockInfo getTargetBlockInfo(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.block.TargetBlockInfo getTargetBlockInfo(
            int arg0, com.destroystokyo.paper.block.TargetBlockInfo.FluidMode arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.Entity getTargetEntity(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.Entity getTargetEntity(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.entity.TargetEntityInfo getTargetEntityInfo(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.util.RayTraceResult rayTraceEntities(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.entity.TargetEntityInfo getTargetEntityInfo(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.util.RayTraceResult rayTraceEntities(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setArrowsInBody(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setNextArrowRemoval(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getNextArrowRemoval() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getBeeStingerCooldown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setBeeStingerCooldown(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getBeeStingersInBody() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setBeeStingersInBody(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setNextBeeStingerRemoval(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getNextBeeStingerRemoval() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setKiller(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean clearActivePotionEffects() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasLineOfSight(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getArrowsStuck() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setArrowsStuck(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getShieldBlockingDelay() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setShieldBlockingDelay(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default float getSidewaysMovement() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default float getUpwardsMovement() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default float getForwardsMovement() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void startUsingItem(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void completeUsingActiveItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack getActiveItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void clearActiveItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getActiveItemRemainingTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setActiveItemRemainingTime(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasActiveItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getActiveItemUsedTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.EquipmentSlot getActiveItemHand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getItemUseRemainingTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getHandRaisedTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isHandRaised() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.EquipmentSlot getHandRaised() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isJumping() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setJumping(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void playPickupItemAnimation(org.bukkit.entity.Item arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void playPickupItemAnimation(org.bukkit.entity.Item arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default float getHurtDirection() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setHurtDirection(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void swingHand(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void knockback(double arg0, double arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void broadcastSlotBreak(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void broadcastSlotBreak(
            org.bukkit.inventory.EquipmentSlot arg0, java.util.Collection<org.bukkit.entity.Player> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack damageItemStack(org.bukkit.inventory.ItemStack arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void damageItemStack(org.bukkit.inventory.EquipmentSlot arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default float getBodyYaw() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setBodyYaw(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean canUseEquipmentSlot(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
