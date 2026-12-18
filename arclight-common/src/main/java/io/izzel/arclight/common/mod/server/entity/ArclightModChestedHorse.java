package io.izzel.arclight.common.mod.server.entity;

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
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void broadcastSlotBreak(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void broadcastSlotBreak(
        org.bukkit.inventory.EquipmentSlot arg0,
        java.util.Collection<org.bukkit.entity.Player> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean canUseEquipmentSlot(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void clearActiveItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean clearActivePotionEffects() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean collidesAt(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void completeUsingActiveItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void damageItemStack(org.bukkit.inventory.EquipmentSlot arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.inventory.ItemStack damageItemStack(org.bukkit.inventory.ItemStack arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean fromMobSpawner() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.inventory.ItemStack getActiveItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.inventory.EquipmentSlot getActiveItemHand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getActiveItemRemainingTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getActiveItemUsedTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getArrowsStuck() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getBeeStingerCooldown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getBeeStingersInBody() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getBodyYaw() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason getEntitySpawnReason() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getForwardsMovement() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getHeadRotationSpeed() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getHurtDirection() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getMaxHeadPitch() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getNextArrowRemoval() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getNextBeeStingerRemoval() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.Location getOrigin() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public com.destroystokyo.paper.entity.Pathfinder getPathfinder() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getPitch() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getPossibleExperienceReward() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public io.papermc.paper.threadedregions.scheduler.EntityScheduler getScheduler() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.lang.String getScoreboardEntryName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getShieldBlockingDelay() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getSidewaysMovement() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }


    @Override
    public org.bukkit.block.Block getTargetBlock(
        int arg0,
        com.destroystokyo.paper.block.TargetBlockInfo.FluidMode arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.block.BlockFace getTargetBlockFace(
        int arg0,
        com.destroystokyo.paper.block.TargetBlockInfo.FluidMode arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.block.BlockFace getTargetBlockFace(int arg0, org.bukkit.FluidCollisionMode arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public com.destroystokyo.paper.block.TargetBlockInfo getTargetBlockInfo(
        int arg0,
        com.destroystokyo.paper.block.TargetBlockInfo.FluidMode arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.entity.Entity getTargetEntity(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public com.destroystokyo.paper.entity.TargetEntityInfo getTargetEntityInfo(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.util.Set<org.bukkit.entity.Player> getTrackedPlayers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getUpwardsMovement() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public double getX() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public double getY() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getYaw() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public double getZ() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean hasActiveItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean hasFixedPose() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean hasLineOfSight(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean hasNoPhysics() {
        throw new UnsupportedOperationException("UNSUPPORTED");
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
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInBubbleColumn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInDaylight() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInLava() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInPowderedSnow() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInRain() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInWaterOrBubbleColumn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInWaterOrRain() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInWaterOrRainOrBubbleColumn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isJumping() {
        throw new UnsupportedOperationException("UNSUPPORTED");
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
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isTicking() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isUnderWater() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void knockback(double arg0, double arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void lockFreezeTicks(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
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
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.util.RayTraceResult rayTraceEntities(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setActiveItemRemainingTime(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setAggressive(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setArrowsInBody(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setArrowsStuck(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setBeeStingerCooldown(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setBeeStingersInBody(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setBodyYaw(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setEatingGrass(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setHurtDirection(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setJumping(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setKiller(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setLeftHanded(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setNextArrowRemoval(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setNextBeeStingerRemoval(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setNoPhysics(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setPose(org.bukkit.entity.Pose arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setRearing(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setShieldBlockingDelay(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setSneaking(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean spawnAt(org.bukkit.Location arg0, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void startUsingItem(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public net.kyori.adventure.text.Component teamDisplayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean teleport(
        org.bukkit.Location arg0,
        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause arg1,
        io.papermc.paper.entity.TeleportFlag... arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.util.concurrent.CompletableFuture<java.lang.Boolean> teleportAsync(
        org.bukkit.Location arg0,
        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause arg1,
        io.papermc.paper.entity.TeleportFlag... arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean wouldCollideUsing(org.bukkit.util.BoundingBox arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public net.kyori.adventure.text.Component name() {
        return net.kyori.adventure.text.Component.text(this.getName());
    }

    @Override
    public void registerAttribute(org.bukkit.attribute.Attribute attribute) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public net.kyori.adventure.text.Component customName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void customName(net.kyori.adventure.text.Component customName) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void heal(double amount, org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason reason) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public <T extends org.bukkit.entity.Projectile> T launchProjectile(
        java.lang.Class<? extends T> arg0,
        org.bukkit.util.Vector arg1,
        java.util.function.Consumer<? super T> arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.util.UUID getOwnerUniqueId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public net.kyori.adventure.util.TriState getFrictionState() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setFrictionState(net.kyori.adventure.util.TriState arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
