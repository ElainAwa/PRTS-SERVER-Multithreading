package io.izzel.arclight.common.mod.server.entity;

import io.izzel.arclight.common.prts.support.PaperEntities;
import io.izzel.arclight.common.prts.support.PaperLivingEntities;

import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.entity.CraftChestedHorse;
import org.bukkit.entity.EntityCategory;
import org.bukkit.entity.Horse;
import org.jetbrains.annotations.NotNull;

public class ArclightModChestedHorse extends CraftChestedHorse {

    public ArclightModChestedHorse(CraftServer server, AbstractChestedHorse entity) {
        super(server, entity);
    }

    @Override
    public Horse.@NotNull Variant getVariant() {
        return Horse.Variant.HORSE;
    }

    @Override
    public @NotNull EntityCategory getCategory() {
        return EntityCategory.NONE;
    }

    @Override
    public void setEating(boolean eating) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void broadcastHurtAnimation(java.util.Collection<org.bukkit.entity.Player> arg0) {
        PaperEntities.broadcastHurtAnimation(this, arg0);
    }

    @Override
    public void broadcastSlotBreak(org.bukkit.inventory.EquipmentSlot arg0) {
        PaperLivingEntities.broadcastSlotBreak(this, arg0);
    }

    @Override
    public void broadcastSlotBreak(
        org.bukkit.inventory.EquipmentSlot arg0,
        java.util.Collection<org.bukkit.entity.Player> arg1) {
        PaperLivingEntities.broadcastSlotBreak(this, arg0, arg1);
    }

    @Override
    public boolean canUseEquipmentSlot(org.bukkit.inventory.EquipmentSlot arg0) {
        return PaperLivingEntities.canUseEquipmentSlot(this, arg0);
    }

    @Override
    public void clearActiveItem() {
        PaperLivingEntities.clearActiveItem(this);
    }

    @Override
    public boolean clearActivePotionEffects() {
        return PaperLivingEntities.clearActivePotionEffects(this);
    }

    @Override
    public boolean collidesAt(org.bukkit.Location arg0) {
        return PaperEntities.collidesAt(this, arg0);
    }

    @Override
    public void completeUsingActiveItem() {
        PaperLivingEntities.completeUsingActiveItem(this);
    }

    @Override
    public void damageItemStack(org.bukkit.inventory.EquipmentSlot arg0, int arg1) {
        PaperLivingEntities.damageItemStack(this, arg0, arg1);
    }

    @Override
    public org.bukkit.inventory.ItemStack damageItemStack(org.bukkit.inventory.ItemStack arg0, int arg1) {
        return PaperLivingEntities.damageItemStack(this, arg0, arg1);
    }

    @Override
    public boolean fromMobSpawner() {
        return PaperEntities.fromMobSpawner(this);
    }

    @Override
    public org.bukkit.inventory.ItemStack getActiveItem() {
        return PaperLivingEntities.getActiveItem(this);
    }

    @Override
    public org.bukkit.inventory.EquipmentSlot getActiveItemHand() {
        return PaperLivingEntities.getActiveItemHand(this);
    }

    @Override
    public int getActiveItemRemainingTime() {
        return PaperLivingEntities.getActiveItemRemainingTime(this);
    }

    @Override
    public int getActiveItemUsedTime() {
        return PaperLivingEntities.getActiveItemUsedTime(this);
    }

    @Override
    public int getArrowsStuck() {
        return PaperLivingEntities.getArrowsStuck(this);
    }

    @Override
    public int getBeeStingerCooldown() {
        return PaperLivingEntities.getBeeStingerCooldown(this);
    }

    @Override
    public int getBeeStingersInBody() {
        return PaperLivingEntities.getBeeStingersInBody(this);
    }

    @Override
    public float getBodyYaw() {
        return PaperLivingEntities.getBodyYaw(this);
    }

    @Override
    public org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason getEntitySpawnReason() {
        return PaperEntities.getEntitySpawnReason(this);
    }

    @Override
    public float getForwardsMovement() {
        return PaperLivingEntities.getForwardsMovement(this);
    }

    @Override
    public int getHeadRotationSpeed() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getHurtDirection() {
        return PaperLivingEntities.getHurtDirection(this);
    }

    @Override
    public int getMaxHeadPitch() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getNextArrowRemoval() {
        return PaperLivingEntities.getNextArrowRemoval(this);
    }

    @Override
    public int getNextBeeStingerRemoval() {
        return PaperLivingEntities.getNextBeeStingerRemoval(this);
    }

    @Override
    public org.bukkit.Location getOrigin() {
        return PaperEntities.getOrigin(this);
    }

    @Override
    public com.destroystokyo.paper.entity.Pathfinder getPathfinder() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getPitch() {
        return PaperEntities.getPitch(this);
    }

    @Override
    public int getPossibleExperienceReward() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public io.papermc.paper.threadedregions.scheduler.EntityScheduler getScheduler() {
        return PaperEntities.getScheduler(this);
    }

    @Override
    public java.lang.String getScoreboardEntryName() {
        return PaperEntities.getScoreboardEntryName(this);
    }

    @Override
    public int getShieldBlockingDelay() {
        return PaperLivingEntities.getShieldBlockingDelay(this);
    }

    @Override
    public float getSidewaysMovement() {
        return PaperLivingEntities.getSidewaysMovement(this);
    }


    @Override
    public org.bukkit.block.Block getTargetBlock(
        int arg0,
        com.destroystokyo.paper.block.TargetBlockInfo.FluidMode arg1) {
        return PaperLivingEntities.getTargetBlock(this, arg0, arg1);
    }

    @Override
    public org.bukkit.block.BlockFace getTargetBlockFace(
        int arg0,
        com.destroystokyo.paper.block.TargetBlockInfo.FluidMode arg1) {
        return PaperLivingEntities.getTargetBlockFace(this, arg0, arg1);
    }

    @Override
    public org.bukkit.block.BlockFace getTargetBlockFace(int arg0, org.bukkit.FluidCollisionMode arg1) {
        return PaperLivingEntities.getTargetBlockFace(this, arg0, arg1);
    }

    @Override
    public com.destroystokyo.paper.block.TargetBlockInfo getTargetBlockInfo(
        int arg0,
        com.destroystokyo.paper.block.TargetBlockInfo.FluidMode arg1) {
        return PaperLivingEntities.getTargetBlockInfo(this, arg0, arg1);
    }

    @Override
    public org.bukkit.entity.Entity getTargetEntity(int arg0, boolean arg1) {
        return PaperLivingEntities.getTargetEntity(this, arg0, arg1);
    }

    @Override
    public com.destroystokyo.paper.entity.TargetEntityInfo getTargetEntityInfo(int arg0, boolean arg1) {
        return PaperLivingEntities.getTargetEntityInfo(this, arg0, arg1);
    }

    @Override
    public java.util.Set<org.bukkit.entity.Player> getTrackedPlayers() {
        return PaperEntities.getTrackedPlayers(this);
    }

    @Override
    public float getUpwardsMovement() {
        return PaperLivingEntities.getUpwardsMovement(this);
    }

    @Override
    public double getX() {
        return PaperEntities.getX(this);
    }

    @Override
    public double getY() {
        return PaperEntities.getY(this);
    }

    @Override
    public float getYaw() {
        return PaperEntities.getYaw(this);
    }

    @Override
    public double getZ() {
        return PaperEntities.getZ(this);
    }

    @Override
    public boolean hasActiveItem() {
        return PaperLivingEntities.hasActiveItem(this);
    }

    @Override
    public boolean hasFixedPose() {
        return PaperEntities.hasFixedPose(this);
    }

    @Override
    public boolean hasLineOfSight(org.bukkit.Location arg0) {
        return PaperLivingEntities.hasLineOfSight(this, arg0);
    }

    @Override
    public boolean hasNoPhysics() {
        return PaperEntities.hasNoPhysics(this);
    }

    @Override
    public boolean isAggressive() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isEating() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isEatingGrass() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isFreezeTickingLocked() {
        return PaperEntities.isFreezeTickingLocked(this);
    }

    @Override
    public boolean isInBubbleColumn() {
        return PaperEntities.isInBubbleColumn(this);
    }

    @Override
    public boolean isInDaylight() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInLava() {
        return PaperEntities.isInLava(this);
    }

    @Override
    public boolean isInPowderedSnow() {
        return PaperEntities.isInPowderedSnow(this);
    }

    @Override
    public boolean isInRain() {
        return PaperEntities.isInRain(this);
    }

    @Override
    public boolean isInWaterOrBubbleColumn() {
        return PaperEntities.isInWaterOrBubbleColumn(this);
    }

    @Override
    public boolean isInWaterOrRain() {
        return PaperEntities.isInWaterOrRain(this);
    }

    @Override
    public boolean isInWaterOrRainOrBubbleColumn() {
        return PaperEntities.isInWaterOrRainOrBubbleColumn(this);
    }

    @Override
    public boolean isJumping() {
        return PaperLivingEntities.isJumping(this);
    }

    @Override
    public boolean isLeftHanded() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isRearing() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isSneaking() {
        return PaperEntities.isSneaking(this);
    }

    @Override
    public boolean isTicking() {
        return PaperEntities.isTicking(this);
    }

    @Override
    public boolean isUnderWater() {
        return PaperEntities.isUnderWater(this);
    }

    @Override
    public void knockback(double arg0, double arg1, double arg2) {
        PaperLivingEntities.knockback(this, arg0, arg1, arg2);
    }

    @Override
    public void lockFreezeTicks(boolean arg0) {
        PaperEntities.lockFreezeTicks(this, arg0);
    }

    @Override
    public void lookAt(double arg0, double arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void lookAt(double arg0, double arg1, double arg2, float arg3, float arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void lookAt(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void lookAt(org.bukkit.entity.Entity arg0, float arg1, float arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void lookAt(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void lookAt(org.bukkit.Location arg0, float arg1, float arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void playPickupItemAnimation(org.bukkit.entity.Item arg0, int arg1) {
        PaperLivingEntities.playPickupItemAnimation(this, arg0, arg1);
    }

    @Override
    public org.bukkit.util.RayTraceResult rayTraceEntities(int arg0, boolean arg1) {
        return PaperLivingEntities.rayTraceEntities(this, arg0, arg1);
    }

    @Override
    public void setActiveItemRemainingTime(int arg0) {
        PaperLivingEntities.setActiveItemRemainingTime(this, arg0);
    }

    @Override
    public void setAggressive(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setArrowsInBody(int arg0, boolean arg1) {
        PaperLivingEntities.setArrowsInBody(this, arg0, arg1);
    }

    @Override
    public void setArrowsStuck(int arg0) {
        PaperLivingEntities.setArrowsStuck(this, arg0);
    }

    @Override
    public void setBeeStingerCooldown(int arg0) {
        PaperLivingEntities.setBeeStingerCooldown(this, arg0);
    }

    @Override
    public void setBeeStingersInBody(int arg0) {
        PaperLivingEntities.setBeeStingersInBody(this, arg0);
    }

    @Override
    public void setBodyYaw(float arg0) {
        PaperLivingEntities.setBodyYaw(this, arg0);
    }

    @Override
    public void setEatingGrass(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setHurtDirection(float arg0) {
        PaperLivingEntities.setHurtDirection(this, arg0);
    }

    @Override
    public void setJumping(boolean arg0) {
        PaperLivingEntities.setJumping(this, arg0);
    }

    @Override
    public void setKiller(org.bukkit.entity.Player arg0) {
        PaperLivingEntities.setKiller(this, arg0);
    }

    @Override
    public void setLeftHanded(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setNextArrowRemoval(int arg0) {
        PaperLivingEntities.setNextArrowRemoval(this, arg0);
    }

    @Override
    public void setNextBeeStingerRemoval(int arg0) {
        PaperLivingEntities.setNextBeeStingerRemoval(this, arg0);
    }

    @Override
    public void setNoPhysics(boolean arg0) {
        PaperEntities.setNoPhysics(this, arg0);
    }

    @Override
    public void setPose(org.bukkit.entity.Pose arg0, boolean arg1) {
        PaperEntities.setPose(this, arg0, arg1);
    }

    @Override
    public void setRearing(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setShieldBlockingDelay(int arg0) {
        PaperLivingEntities.setShieldBlockingDelay(this, arg0);
    }

    @Override
    public void setSneaking(boolean arg0) {
        PaperEntities.setSneaking(this, arg0);
    }

    @Override
    public boolean spawnAt(org.bukkit.Location arg0, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason arg1) {
        return PaperEntities.spawnAt(this, arg0, arg1);
    }

    @Override
    public void startUsingItem(org.bukkit.inventory.EquipmentSlot arg0) {
        PaperLivingEntities.startUsingItem(this, arg0);
    }

    @Override
    public net.kyori.adventure.text.Component teamDisplayName() {
        return PaperEntities.teamDisplayName(this);
    }

    @Override
    public boolean teleport(
        org.bukkit.Location arg0,
        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause arg1,
        io.papermc.paper.entity.TeleportFlag... arg2) {
        return PaperEntities.teleport(this, arg0, arg1, arg2);
    }

    @Override
    public java.util.concurrent.CompletableFuture<java.lang.Boolean> teleportAsync(
        org.bukkit.Location arg0,
        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause arg1,
        io.papermc.paper.entity.TeleportFlag... arg2) {
        return PaperEntities.teleportAsync(this, arg0, arg1);
    }

    @Override
    public boolean wouldCollideUsing(org.bukkit.util.BoundingBox arg0) {
        return PaperEntities.wouldCollideUsing(this, arg0);
    }

    @Override
    public net.kyori.adventure.text.Component name() {
        return PaperEntities.name(this);
    }

    @Override
    public void registerAttribute(org.bukkit.attribute.Attribute attribute) {
        PaperLivingEntities.registerAttribute(this, attribute);
    }

    @Override
    public net.kyori.adventure.text.Component customName() {
        return PaperEntities.customName(this);
    }

    @Override
    public void customName(net.kyori.adventure.text.Component customName) {
        PaperEntities.customName(this, customName);
    }

    @Override
    public void heal(double amount, org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason reason) {
        PaperLivingEntities.heal(this, amount, reason);
    }

    @Override
    public <T extends org.bukkit.entity.Projectile> T launchProjectile(
        java.lang.Class<? extends T> arg0,
        org.bukkit.util.Vector arg1,
        java.util.function.Consumer<? super T> arg2) {
        return PaperLivingEntities.launchProjectile(this, arg0, arg1, arg2);
    }

    @Override
    public java.util.UUID getOwnerUniqueId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public net.kyori.adventure.util.TriState getFrictionState() {
        return PaperLivingEntities.getFrictionState(this);
    }

    @Override
    public void setFrictionState(net.kyori.adventure.util.TriState arg0) {
        PaperLivingEntities.setFrictionState(this, arg0);
    }
}
