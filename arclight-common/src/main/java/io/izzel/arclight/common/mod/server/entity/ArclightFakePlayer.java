package io.izzel.arclight.common.mod.server.entity;

import io.izzel.arclight.common.prts.support.PaperEntities;
import io.izzel.arclight.common.prts.support.PaperHumanEntities;
import io.izzel.arclight.common.prts.support.PaperLivingEntities;
import io.izzel.arclight.common.prts.support.PaperPlayers;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.entity.CraftPlayer;
import org.bukkit.craftbukkit.v.profile.CraftPlayerProfile;
import org.bukkit.inventory.InventoryView;
import org.bukkit.profile.PlayerTextures;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public class ArclightFakePlayer extends CraftPlayer {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    public ArclightFakePlayer(CraftServer server, ServerPlayer entity) {
        super(server, entity);
    }

    @Override
    public boolean isOp() {
        GameProfile profile = this.getHandle().getGameProfile();
        return profile != null && profile.getId() != null && super.isOp();
    }

    @Override
    public void setOp(boolean value) {
    }

    @Override
    public PlayerProfile getPlayerProfile() {
        // Paper helpers already depend on Craft bridges, so this class cannot import them.
        return new FakePlayerProfile(this.getProfile());
    }

    @Override
    public java.lang.Iterable<? extends net.kyori.adventure.bossbar.BossBar> activeBossBars() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void addAdditionalChatCompletions(java.util.Collection<java.lang.String> arg0) {
        PaperPlayers.addAdditionalChatCompletions(this, arg0);
    }

    @Override
    public int applyMending(int arg0) {
        return PaperPlayers.applyMending(this, arg0);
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
    public int calculateTotalExperiencePoints() {
        return PaperPlayers.calculateTotalExperiencePoints(this);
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
    public void closeInventory(org.bukkit.event.inventory.InventoryCloseEvent.Reason arg0) {
        PaperHumanEntities.closeInventory(this, arg0);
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
    public Component displayName() {
        Component name = readLegacy(this.getDisplayName());
        return name == null ? Component.empty() : name;
    }

    @Override
    public void displayName(Component arg0) {
        this.setDisplayName(arg0 == null ? null : writeLegacy(arg0));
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
    public boolean getAffectsSpawning() {
        throw new UnsupportedOperationException("UNSUPPORTED");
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
    public java.lang.String getClientBrandName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public <T> T getClientOption(com.destroystokyo.paper.ClientOption<T> arg0) {
        return PaperPlayers.getClientOption(this, arg0);
    }

    @Override
    public float getCooldownPeriod() {
        return PaperPlayers.getCooldownPeriod(this);
    }

    @Override
    public float getCooledAttackStrength(float arg0) {
        return PaperPlayers.getCooledAttackStrength(this, arg0);
    }

    @Override
    public org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason getEntitySpawnReason() {
        return PaperEntities.getEntitySpawnReason(this);
    }

    @Override
    public int getExperiencePointsNeededForNextLevel() {
        return PaperPlayers.getExperiencePointsNeededForNextLevel(this);
    }

    @Override
    public org.bukkit.entity.FishHook getFishHook() {
        return PaperHumanEntities.getFishHook(this);
    }

    @Override
    public float getForwardsMovement() {
        return PaperLivingEntities.getForwardsMovement(this);
    }

    @Override
    public java.net.InetSocketAddress getHAProxyAddress() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getHurtDirection() {
        return PaperLivingEntities.getHurtDirection(this);
    }

    @Override
    public java.time.Duration getIdleDuration() {
        return PaperPlayers.getIdleDuration(this);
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
    public float getPitch() {
        return PaperEntities.getPitch(this);
    }

    @Override
    public org.bukkit.Location getPotentialBedLocation() {
        return PaperHumanEntities.getPotentialBedLocation(this);
    }

    @Override
    public org.bukkit.event.player.PlayerResourcePackStatusEvent.Status getResourcePackStatus() {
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
    public int getSendViewDistance() {
        return PaperPlayers.getSendViewDistance(this);
    }

    @Override
    public java.util.Set<java.lang.Long> getSentChunkKeys() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.util.Set<org.bukkit.Chunk> getSentChunks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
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
    public int getSimulationDistance() {
        return PaperPlayers.getSimulationDistance(this);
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
    public int getViewDistance() {
        return PaperPlayers.getViewDistance(this);
    }

    @Override
    public int getWardenTimeSinceLastWarning() {
        return PaperPlayers.getWardenTimeSinceLastWarning(this);
    }

    @Override
    public int getWardenWarningCooldown() {
        return PaperPlayers.getWardenWarningCooldown(this);
    }

    @Override
    public int getWardenWarningLevel() {
        return PaperPlayers.getWardenWarningLevel(this);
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
    public void giveExp(int arg0, boolean arg1) {
        PaperPlayers.giveExp(this, arg0, arg1);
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
    public net.kyori.adventure.util.TriState hasFlyingFallDamage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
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
    public boolean hasSeenWinScreen() {
        return PaperPlayers.hasSeenWinScreen(this);
    }

    @Override
    public void hideTitle() {
        PaperPlayers.hideTitle(this);
    }

    @Override
    public void increaseWardenWarningLevel() {
        PaperPlayers.increaseWardenWarningLevel(this);
    }

    @Override
    public boolean isChunkSent(long arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isDeeplySleeping() {
        return PaperHumanEntities.isDeeplySleeping(this);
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
    public boolean isListed(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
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
    public void kick() {
        PaperPlayers.kick(this);
    }

    @Override
    public void kick(net.kyori.adventure.text.Component arg0) {
        PaperPlayers.kick(this, arg0);
    }

    @Override
    public void kick(net.kyori.adventure.text.Component arg0, org.bukkit.event.player.PlayerKickEvent.Cause arg1) {
        PaperPlayers.kick(this, arg0, arg1);
    }

    @Override
    public void knockback(double arg0, double arg1, double arg2) {
        PaperLivingEntities.knockback(this, arg0, arg1, arg2);
    }

    @Override
    public boolean listPlayer(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.util.Locale locale() {
        return PaperPlayers.locale(this);
    }

    @Override
    public void lockFreezeTicks(boolean arg0) {
        PaperEntities.lockFreezeTicks(this, arg0);
    }

    @Override
    public void lookAt(double arg0, double arg1, double arg2, io.papermc.paper.entity.LookAnchor arg3) {
        PaperPlayers.lookAt(this, arg0, arg1, arg2, arg3);
    }

    @Override
    public void lookAt(
        org.bukkit.entity.Entity arg0,
        io.papermc.paper.entity.LookAnchor arg1,
        io.papermc.paper.entity.LookAnchor arg2) {
        PaperPlayers.lookAt(this, arg0, arg1, arg2);
    }

    @Override
    public InventoryView openAnvil(Location location, boolean force) {
        return this.openWorkInventory(location, force, Material.ANVIL);
    }

    @Override
    public InventoryView openCartographyTable(Location location, boolean force) {
        return this.openWorkInventory(location, force, Material.CARTOGRAPHY_TABLE);
    }

    @Override
    public InventoryView openGrindstone(Location location, boolean force) {
        return this.openWorkInventory(location, force, Material.GRINDSTONE);
    }

    @Override
    public InventoryView openLoom(Location location, boolean force) {
        return this.openWorkInventory(location, force, Material.LOOM);
    }

    @Override
    public InventoryView openSmithingTable(Location location, boolean force) {
        return this.openWorkInventory(location, force, Material.SMITHING_TABLE);
    }

    @Override
    public InventoryView openStonecutter(Location location, boolean force) {
        return this.openWorkInventory(location, force, Material.STONECUTTER);
    }

    @Override
    public net.kyori.adventure.text.Component playerListFooter() {
        return PaperPlayers.playerListFooter(this);
    }

    @Override
    public net.kyori.adventure.text.Component playerListHeader() {
        return PaperPlayers.playerListHeader(this);
    }

    @Override
    public Component playerListName() {
        Component read = readLegacy(this.getPlayerListName());
        return read == null ? Component.empty() : read;
    }

    @Override
    public void playerListName(Component arg0) {
        this.setPlayerListName(arg0 == null ? null : writeLegacy(arg0));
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
    public org.bukkit.entity.Entity releaseLeftShoulderEntity() {
        return PaperHumanEntities.releaseLeftShoulderEntity(this);
    }

    @Override
    public org.bukkit.entity.Entity releaseRightShoulderEntity() {
        return PaperHumanEntities.releaseRightShoulderEntity(this);
    }

    @Override
    public void removeAdditionalChatCompletions(java.util.Collection<java.lang.String> arg0) {
        PaperPlayers.removeAdditionalChatCompletions(this, arg0);
    }

    @Override
    public void resetCooldown() {
        PaperPlayers.resetCooldown(this);
    }

    @Override
    public void resetIdleDuration() {
        PaperPlayers.resetIdleDuration(this);
    }

    @Override
    public void sendActionBar(char arg0, java.lang.String arg1) {
        PaperPlayers.sendActionBar(this, arg0, arg1);
    }

    @Override
    public void sendActionBar(java.lang.String arg0) {
        PaperPlayers.sendActionBar(this, arg0);
    }

    @Override
    public void sendActionBar(net.md_5.bungee.api.chat.BaseComponent... arg0) {
        PaperPlayers.sendActionBar(this, arg0);
    }

    @Override
    public void sendEntityEffect(org.bukkit.EntityEffect arg0, org.bukkit.entity.Entity arg1) {
        PaperPlayers.sendEntityEffect(this, arg0, arg1);
    }

    @Override
    public void sendMultiBlockChange(
        java.util.Map<? extends io.papermc.paper.math.Position, org.bukkit.block.data.BlockData> arg0) {
        PaperPlayers.sendMultiBlockChange(this, arg0);
    }

    @Override
    public void sendOpLevel(byte arg0) {
        PaperPlayers.sendOpLevel(this, arg0);
    }

    @Override
    public void sendTitle(com.destroystokyo.paper.Title arg0) {
        PaperPlayers.sendTitle(this, arg0);
    }

    @Override
    public void setActiveItemRemainingTime(int arg0) {
        PaperLivingEntities.setActiveItemRemainingTime(this, arg0);
    }

    @Override
    public void setAffectsSpawning(boolean arg0) {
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
    public void setExperienceLevelAndProgress(int arg0) {
        PaperPlayers.setExperienceLevelAndProgress(this, arg0);
    }

    @Override
    public void setFlyingFallDamage(net.kyori.adventure.util.TriState arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setHasSeenWinScreen(boolean arg0) {
        PaperPlayers.setHasSeenWinScreen(this, arg0);
    }

    @Override
    public void setHurtDirection(float arg0) {
        PaperHumanEntities.setHurtDirection(this, arg0);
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
    public void setPlayerListHeaderFooter(
        net.md_5.bungee.api.chat.BaseComponent arg0,
        net.md_5.bungee.api.chat.BaseComponent arg1) {
        PaperPlayers.setPlayerListHeaderFooter(this, arg0, arg1);
    }

    @Override
    public void setPlayerListHeaderFooter(
        net.md_5.bungee.api.chat.BaseComponent[] arg0,
        net.md_5.bungee.api.chat.BaseComponent[] arg1) {
        PaperPlayers.setPlayerListHeaderFooter(this, arg0, arg1);
    }

    @Override
    public void setPlayerProfile(com.destroystokyo.paper.profile.PlayerProfile arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setPose(org.bukkit.entity.Pose arg0, boolean arg1) {
        PaperEntities.setPose(this, arg0, arg1);
    }

    @Override
    public void setResourcePack(
        java.util.UUID arg0,
        java.lang.String arg1,
        byte[] arg2,
        net.kyori.adventure.text.Component arg3,
        boolean arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setSendViewDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setShieldBlockingDelay(int arg0) {
        PaperLivingEntities.setShieldBlockingDelay(this, arg0);
    }

    @Override
    public void setSimulationDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setSubtitle(net.md_5.bungee.api.chat.BaseComponent arg0) {
        PaperPlayers.setSubtitle(this, arg0);
    }

    @Override
    public void setSubtitle(net.md_5.bungee.api.chat.BaseComponent[] arg0) {
        PaperPlayers.setSubtitle(this, arg0);
    }

    @Override
    public void setTitleTimes(int arg0, int arg1, int arg2) {
        PaperPlayers.setTitleTimes(this, arg0, arg1, arg2);
    }

    @Override
    public void setViewDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setWardenTimeSinceLastWarning(int arg0) {
        PaperPlayers.setWardenTimeSinceLastWarning(this, arg0);
    }

    @Override
    public void setWardenWarningCooldown(int arg0) {
        PaperPlayers.setWardenWarningCooldown(this, arg0);
    }

    @Override
    public void setWardenWarningLevel(int arg0) {
        PaperPlayers.setWardenWarningLevel(this, arg0);
    }

    @Override
    public void showElderGuardian(boolean arg0) {
        PaperPlayers.showElderGuardian(this, arg0);
    }

    @Override
    public void showTitle(net.md_5.bungee.api.chat.BaseComponent arg0) {
        PaperPlayers.showTitle(this, arg0);
    }

    @Override
    public void showTitle(
        net.md_5.bungee.api.chat.BaseComponent arg0,
        net.md_5.bungee.api.chat.BaseComponent arg1,
        int arg2,
        int arg3,
        int arg4) {
        PaperPlayers.showTitle(
            this,
            new net.md_5.bungee.api.chat.BaseComponent[] {arg0},
            new net.md_5.bungee.api.chat.BaseComponent[] {arg1},
            arg2,
            arg3,
            arg4
        );
    }

    @Override
    public void showTitle(net.md_5.bungee.api.chat.BaseComponent[] arg0) {
        PaperPlayers.showTitle(this, arg0);
    }

    @Override
    public void showTitle(
        net.md_5.bungee.api.chat.BaseComponent[] arg0,
        net.md_5.bungee.api.chat.BaseComponent[] arg1,
        int arg2,
        int arg3,
        int arg4) {
        PaperPlayers.showTitle(this, arg0, arg1, arg2, arg3, arg4);
    }

    @Override
    public void showWinScreen() {
        PaperPlayers.showWinScreen(this);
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
    public boolean unlistPlayer(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void updateTitle(com.destroystokyo.paper.Title arg0) {
        PaperPlayers.updateTitle(this, arg0);
    }

    @Override
    public boolean wouldCollideUsing(org.bukkit.util.BoundingBox arg0) {
        return PaperEntities.wouldCollideUsing(this, arg0);
    }

    @Override
    public boolean isConnected() {
        ServerPlayer handle = this.getHandle();
        return handle.connection != null && !handle.hasDisconnected();
    }

    @Override
    public long getLastSeen() {
        return this.getLastPlayed();
    }

    private InventoryView openWorkInventory(Location location, boolean force, Material material) {
        org.spigotmc.AsyncCatcher.catchOp("open" + material);
        if (!(this.getHandle() instanceof ServerPlayer handle)) {
            return null;
        }
        Location target = location == null ? this.getLocation() : location;
        if (!force && target.getBlock().getType() != material) {
            return null;
        }
        switch (material) {
            case ANVIL, CARTOGRAPHY_TABLE, GRINDSTONE, LOOM, SMITHING_TABLE, STONECUTTER -> {
            }
            default -> throw new IllegalArgumentException("Unsupported inventory block: " + material);
        }
        BlockPos position = new BlockPos(target.getBlockX(), target.getBlockY(), target.getBlockZ());
        MenuProvider provider = handle.level().getBlockState(position).getMenuProvider(handle.level(), position);
        handle.openMenu(provider);
        setCheckReachable(handle, !force);
        return bukkitView(handle.containerMenu);
    }

    private static void setCheckReachable(ServerPlayer handle, boolean checkReachable) {
        try {
            Field field = handle.containerMenu.getClass().getField("checkReachable");
            field.setBoolean(handle.containerMenu, checkReachable);
        } catch (ReflectiveOperationException ignored) {
            // Field contributed by the platform container-menu patch; when it is missing the menu
            // keeps its default reachability check.
        }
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
    public int getProtocolVersion() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.net.InetSocketAddress getVirtualHost() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public long getLastLogin() {
        return PaperPlayers.getLastLogin(this);
    }

    @Override
    public net.kyori.adventure.util.TriState getFrictionState() {
        return PaperLivingEntities.getFrictionState(this);
    }

    @Override
    public void setFrictionState(net.kyori.adventure.util.TriState arg0) {
        PaperLivingEntities.setFrictionState(this, arg0);
    }

    @Override
    public void sendSignChange(
        org.bukkit.Location arg0,
        java.util.List<? extends net.kyori.adventure.text.Component> arg1,
        org.bukkit.DyeColor arg2,
        boolean arg3) {
        PaperPlayers.sendSignChange(this, arg0, arg1, arg2, arg3);
    }

    private static Component readLegacy(String message) {
        if (message == null || message.isEmpty()) {
            return null;
        }
        return LEGACY.deserialize(message);
    }

    private static String writeLegacy(Component message) {
        if (message == null) {
            return "";
        }
        return LEGACY.serialize(message);
    }

    private static InventoryView bukkitView(AbstractContainerMenu menu) {
        try {
            // Mixin adds getBukkitView to the menu class; the compile-time type does not declare it.
            return (InventoryView) menu.getClass().getMethod("getBukkitView").invoke(menu);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Opened menu has no Bukkit view", e);
        }
    }

    // Paper's profile adapter lives in a package that already depends on Craft bridges.
    private static final class FakePlayerProfile implements PlayerProfile {

        private CraftPlayerProfile bukkit;

        private FakePlayerProfile(GameProfile profile) {
            this.bukkit = new CraftPlayerProfile(profile);
        }

        private FakePlayerProfile(CraftPlayerProfile profile) {
            this.bukkit = profile;
        }

        @Override
        public String getName() {
            return this.bukkit.getName();
        }

        @Override
        public String setName(String name) {
            String previous = this.getName();
            this.replace(this.bukkit.getUniqueId(), name, this.propertyMap());
            return previous;
        }

        @Override
        public UUID getId() {
            return this.bukkit.getUniqueId();
        }

        @Override
        public UUID getUniqueId() {
            return this.getId();
        }

        @Override
        public UUID setId(UUID uuid) {
            UUID previous = this.getId();
            this.replace(uuid, this.bukkit.getName(), this.propertyMap());
            return previous;
        }

        @Override
        public Set<ProfileProperty> getProperties() {
            GameProfile profile = this.completeProfile();
            if (profile == null) {
                return Set.of();
            }
            Set<ProfileProperty> properties = new HashSet<>();
            for (Property property : profile.getProperties().values()) {
                properties.add(new ProfileProperty(property.name(), property.value(), property.signature()));
            }
            return Set.copyOf(properties);
        }

        @Override
        public boolean hasProperty(String property) {
            GameProfile profile = this.completeProfile();
            return profile != null && profile.getProperties().containsKey(property);
        }

        @Override
        public void setProperty(ProfileProperty property) {
            com.google.common.base.Preconditions.checkArgument(property != null, "Profile property cannot be null");
            com.mojang.authlib.properties.PropertyMap properties = this.propertyMap();
            properties.removeAll(property.getName());
            com.google.common.base.Preconditions.checkArgument(
                properties.size() < 16, "Cannot add more than 16 properties to a profile");
            properties.put(
                property.getName(),
                new Property(property.getName(), property.getValue(), property.getSignature())
            );
            this.replace(this.bukkit.getUniqueId(), this.bukkit.getName(), properties);
        }

        @Override
        public void setProperties(Collection<ProfileProperty> properties) {
            for (ProfileProperty property : properties) {
                this.setProperty(property);
            }
        }

        @Override
        public boolean removeProperty(String property) {
            com.mojang.authlib.properties.PropertyMap properties = this.propertyMap();
            boolean removed = !properties.removeAll(property).isEmpty();
            if (removed) {
                this.replace(this.bukkit.getUniqueId(), this.bukkit.getName(), properties);
            }
            return removed;
        }

        @Override
        public void clearProperties() {
            com.mojang.authlib.properties.PropertyMap properties = this.propertyMap();
            properties.clear();
            this.replace(this.bukkit.getUniqueId(), this.bukkit.getName(), properties);
        }

        @Override
        public PlayerTextures getTextures() {
            return this.bukkit.getTextures();
        }

        @Override
        public void setTextures(PlayerTextures textures) {
            this.bukkit.setTextures(textures);
        }

        @Override
        public boolean isComplete() {
            return this.bukkit.isComplete();
        }

        @Override
        public boolean completeFromCache() {
            return this.isComplete();
        }

        @Override
        public boolean completeFromCache(boolean onlineMode) {
            return this.isComplete();
        }

        @Override
        public boolean completeFromCache(boolean lookupUUID, boolean onlineMode) {
            return this.isComplete();
        }

        @Override
        public boolean complete(boolean textures) {
            return this.isComplete();
        }

        @Override
        public boolean complete(boolean textures, boolean onlineMode) {
            return this.isComplete();
        }

        @Override
        public Map<String, Object> serialize() {
            return this.bukkit.serialize();
        }

        @Override
        public PlayerProfile clone() {
            return new FakePlayerProfile(this.bukkit.clone());
        }

        @Override
        public CompletableFuture<PlayerProfile> update() {
            return this.bukkit.update().thenApply(updated -> {
                if (updated instanceof CraftPlayerProfile craft) {
                    return new FakePlayerProfile(craft);
                }
                return this;
            });
        }

        private GameProfile completeProfile() {
            if (this.bukkit.getUniqueId() == null || this.bukkit.getName() == null) {
                return null;
            }
            return this.bukkit.buildGameProfile();
        }

        private com.mojang.authlib.properties.PropertyMap propertyMap() {
            com.mojang.authlib.properties.PropertyMap properties = new com.mojang.authlib.properties.PropertyMap();
            properties.putAll(this.bukkit.buildResolvableProfile().properties());
            return properties;
        }

        private void replace(UUID uniqueId, String name, com.mojang.authlib.properties.PropertyMap properties) {
            this.bukkit = new CraftPlayerProfile(
                new net.minecraft.world.item.component.ResolvableProfile(
                    java.util.Optional.ofNullable(name),
                    java.util.Optional.ofNullable(uniqueId),
                    properties
                )
            );
        }
    }
}
