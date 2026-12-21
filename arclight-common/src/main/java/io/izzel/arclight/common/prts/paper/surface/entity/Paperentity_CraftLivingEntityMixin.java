/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperLivingEntities;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.bukkit.craftbukkit.v.entity.CraftLivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Collection;
import java.util.function.Consumer;

@Mixin(value = CraftLivingEntity.class, remap = false)
public abstract class Paperentity_CraftLivingEntityMixin {

    @Shadow
    public abstract LivingEntity getHandle();

    private CraftLivingEntity self() {
        return (CraftLivingEntity) (Object) this;
    }

    public void broadcastSlotBreak(org.bukkit.inventory.EquipmentSlot slot) {
        PaperLivingEntities.broadcastSlotBreak(this.self(), slot);
    }

    public void broadcastSlotBreak(org.bukkit.inventory.EquipmentSlot slot, Collection<org.bukkit.entity.Player> players) {
        PaperLivingEntities.broadcastSlotBreak(this.self(), slot, players);
    }

    public boolean canUseEquipmentSlot(org.bukkit.inventory.EquipmentSlot slot) {
        return PaperLivingEntities.canUseEquipmentSlot(this.self(), slot);
    }

    public void clearActiveItem() {
        PaperLivingEntities.clearActiveItem(this.self());
    }

    public boolean clearActivePotionEffects() {
        return PaperLivingEntities.clearActivePotionEffects(this.self());
    }

    public void completeUsingActiveItem() {
        PaperLivingEntities.completeUsingActiveItem(this.self());
    }

    public void damageItemStack(org.bukkit.inventory.EquipmentSlot slot, int amount) {
        PaperLivingEntities.damageItemStack(this.self(), slot, amount);
    }

    public org.bukkit.inventory.ItemStack damageItemStack(org.bukkit.inventory.ItemStack stack, int amount) {
        return PaperLivingEntities.damageItemStack(this.self(), stack, amount);
    }

    public org.bukkit.inventory.ItemStack getActiveItem() {
        return PaperLivingEntities.getActiveItem(this.self());
    }

    public org.bukkit.inventory.EquipmentSlot getActiveItemHand() {
        return PaperLivingEntities.getActiveItemHand(this.self());
    }

    public int getActiveItemRemainingTime() {
        return PaperLivingEntities.getActiveItemRemainingTime(this.self());
    }

    public int getActiveItemUsedTime() {
        return PaperLivingEntities.getActiveItemUsedTime(this.self());
    }

    public int getArrowsStuck() {
        return PaperLivingEntities.getArrowsStuck(this.self());
    }

    public int getBeeStingerCooldown() {
        return PaperLivingEntities.getBeeStingerCooldown(this.self());
    }

    public int getBeeStingersInBody() {
        return PaperLivingEntities.getBeeStingersInBody(this.self());
    }

    public float getBodyYaw() {
        return PaperLivingEntities.getBodyYaw(this.self());
    }

    public float getForwardsMovement() {
        return PaperLivingEntities.getForwardsMovement(this.self());
    }

    public net.kyori.adventure.util.TriState getFrictionState() {
        return PaperLivingEntities.getFrictionState(this.self());
    }

    public float getHurtDirection() {
        return PaperLivingEntities.getHurtDirection(this.self());
    }

    public int getNextArrowRemoval() {
        return PaperLivingEntities.getNextArrowRemoval(this.self());
    }

    public int getNextBeeStingerRemoval() {
        return PaperLivingEntities.getNextBeeStingerRemoval(this.self());
    }

    public int getShieldBlockingDelay() {
        return PaperLivingEntities.getShieldBlockingDelay(this.self());
    }

    public float getSidewaysMovement() {
        return PaperLivingEntities.getSidewaysMovement(this.self());
    }

    public org.bukkit.block.Block getTargetBlock(int maxDistance, com.destroystokyo.paper.block.TargetBlockInfo.FluidMode fluidMode) {
        return PaperLivingEntities.getTargetBlock(this.self(), maxDistance, fluidMode);
    }

    public org.bukkit.block.BlockFace getTargetBlockFace(
        int maxDistance,
        com.destroystokyo.paper.block.TargetBlockInfo.FluidMode fluidMode
    ) {
        return PaperLivingEntities.getTargetBlockFace(this.self(), maxDistance, fluidMode);
    }

    public org.bukkit.block.BlockFace getTargetBlockFace(int maxDistance, org.bukkit.FluidCollisionMode fluidMode) {
        return PaperLivingEntities.getTargetBlockFace(this.self(), maxDistance, fluidMode);
    }

    public com.destroystokyo.paper.block.TargetBlockInfo getTargetBlockInfo(
        int maxDistance,
        com.destroystokyo.paper.block.TargetBlockInfo.FluidMode fluidMode
    ) {
        return PaperLivingEntities.getTargetBlockInfo(this.self(), maxDistance, fluidMode);
    }

    public org.bukkit.entity.Entity getTargetEntity(int maxDistance, boolean ignoreBlocks) {
        return PaperLivingEntities.getTargetEntity(this.self(), maxDistance, ignoreBlocks);
    }

    public com.destroystokyo.paper.entity.TargetEntityInfo getTargetEntityInfo(int maxDistance, boolean ignoreBlocks) {
        return PaperLivingEntities.getTargetEntityInfo(this.self(), maxDistance, ignoreBlocks);
    }

    public float getUpwardsMovement() {
        return PaperLivingEntities.getUpwardsMovement(this.self());
    }

    public boolean hasActiveItem() {
        return PaperLivingEntities.hasActiveItem(this.self());
    }

    public boolean hasLineOfSight(org.bukkit.Location location) {
        return PaperLivingEntities.hasLineOfSight(this.self(), location);
    }

    public void heal(double amount, org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason reason) {
        PaperLivingEntities.heal(this.self(), amount, reason);
    }

    public boolean isJumping() {
        return PaperLivingEntities.isJumping(this.self());
    }

    public void knockback(double strength, double directionX, double directionZ) {
        PaperLivingEntities.knockback(this.self(), strength, directionX, directionZ);
    }

    public <T extends org.bukkit.entity.Projectile> T launchProjectile(
        Class<? extends T> projectile,
        org.bukkit.util.Vector velocity,
        Consumer<? super T> consumer
    ) {
        return PaperLivingEntities.launchProjectile(this.self(), projectile, velocity, consumer);
    }

    // The one-argument overload only delegates, so the redirect has to name the two-argument method.
    @Redirect(
        method = "launchProjectile(Ljava/lang/Class;Lorg/bukkit/util/Vector;)Lorg/bukkit/entity/Projectile;",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"
        )
    )
    private boolean arclight$launchConsumer(Level world, net.minecraft.world.entity.Entity launch) {
        PaperLivingEntities.acceptLaunch(launch);
        return world.addFreshEntity(launch);
    }

    public void playPickupItemAnimation(org.bukkit.entity.Item item, int quantity) {
        PaperLivingEntities.playPickupItemAnimation(this.self(), item, quantity);
    }

    public org.bukkit.util.RayTraceResult rayTraceEntities(int maxDistance, boolean ignoreBlocks) {
        return PaperLivingEntities.rayTraceEntities(this.self(), maxDistance, ignoreBlocks);
    }

    public void registerAttribute(org.bukkit.attribute.Attribute attribute) {
        PaperLivingEntities.registerAttribute(this.self(), attribute);
    }

    public void setActiveItemRemainingTime(int ticks) {
        PaperLivingEntities.setActiveItemRemainingTime(this.self(), ticks);
    }

    public void setArrowsInBody(int count, boolean fireEvent) {
        PaperLivingEntities.setArrowsInBody(this.self(), count, fireEvent);
    }

    public void setArrowsStuck(int arrows) {
        PaperLivingEntities.setArrowsStuck(this.self(), arrows);
    }

    public void setBeeStingerCooldown(int ticks) {
        PaperLivingEntities.setBeeStingerCooldown(this.self(), ticks);
    }

    public void setBeeStingersInBody(int count) {
        PaperLivingEntities.setBeeStingersInBody(this.self(), count);
    }

    public void setBodyYaw(float bodyYaw) {
        PaperLivingEntities.setBodyYaw(this.self(), bodyYaw);
    }

    public void setFrictionState(net.kyori.adventure.util.TriState state) {
        PaperLivingEntities.setFrictionState(this.self(), state);
    }

    public void setHurtDirection(float hurtDirection) {
        PaperLivingEntities.setHurtDirection(this.self(), hurtDirection);
    }

    public void setJumping(boolean jumping) {
        PaperLivingEntities.setJumping(this.self(), jumping);
    }

    public void setKiller(org.bukkit.entity.Player killer) {
        PaperLivingEntities.setKiller(this.self(), killer);
    }

    public void setNextArrowRemoval(int ticks) {
        PaperLivingEntities.setNextArrowRemoval(this.self(), ticks);
    }

    public void setNextBeeStingerRemoval(int ticks) {
        PaperLivingEntities.setNextBeeStingerRemoval(this.self(), ticks);
    }

    public void setShieldBlockingDelay(int delay) {
        PaperLivingEntities.setShieldBlockingDelay(this.self(), delay);
    }

    public void startUsingItem(org.bukkit.inventory.EquipmentSlot hand) {
        PaperLivingEntities.startUsingItem(this.self(), hand);
    }
}
