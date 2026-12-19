package io.izzel.arclight.common.mod.server.entity;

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
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int applyMending(int arg0) {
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
    public int calculateTotalExperiencePoints() {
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
    public void closeInventory(org.bukkit.event.inventory.InventoryCloseEvent.Reason arg0) {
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
    public boolean getAffectsSpawning() {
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
    public java.lang.String getClientBrandName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public <T> T getClientOption(com.destroystokyo.paper.ClientOption<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getCooldownPeriod() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getCooledAttackStrength(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason getEntitySpawnReason() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getExperiencePointsNeededForNextLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.entity.FishHook getFishHook() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getForwardsMovement() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.net.InetSocketAddress getHAProxyAddress() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getHurtDirection() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.time.Duration getIdleDuration() {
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
    public float getPitch() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.Location getPotentialBedLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.event.player.PlayerResourcePackStatusEvent.Status getResourcePackStatus() {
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
    public int getSendViewDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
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
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getSidewaysMovement() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getSimulationDistance() {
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
    public int getViewDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getWardenTimeSinceLastWarning() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getWardenWarningCooldown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public int getWardenWarningLevel() {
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
    public void giveExp(int arg0, boolean arg1) {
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
    public net.kyori.adventure.util.TriState hasFlyingFallDamage() {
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
    public boolean hasSeenWinScreen() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void hideTitle() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void increaseWardenWarningLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isChunkSent(long arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isDeeplySleeping() {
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
    public boolean isListed(org.bukkit.entity.Player arg0) {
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
    public void kick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void kick(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void kick(net.kyori.adventure.text.Component arg0, org.bukkit.event.player.PlayerKickEvent.Cause arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void knockback(double arg0, double arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean listPlayer(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.util.Locale locale() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void lockFreezeTicks(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void lookAt(double arg0, double arg1, double arg2, io.papermc.paper.entity.LookAnchor arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void lookAt(
        org.bukkit.entity.Entity arg0,
        io.papermc.paper.entity.LookAnchor arg1,
        io.papermc.paper.entity.LookAnchor arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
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
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public net.kyori.adventure.text.Component playerListHeader() {
        throw new UnsupportedOperationException("UNSUPPORTED");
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
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.util.RayTraceResult rayTraceEntities(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.entity.Entity releaseLeftShoulderEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.entity.Entity releaseRightShoulderEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void removeAdditionalChatCompletions(java.util.Collection<java.lang.String> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void resetCooldown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void resetIdleDuration() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void sendActionBar(char arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void sendActionBar(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void sendActionBar(net.md_5.bungee.api.chat.BaseComponent... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void sendEntityEffect(org.bukkit.EntityEffect arg0, org.bukkit.entity.Entity arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void sendMultiBlockChange(
        java.util.Map<? extends io.papermc.paper.math.Position, org.bukkit.block.data.BlockData> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void sendOpLevel(byte arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void sendTitle(com.destroystokyo.paper.Title arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setActiveItemRemainingTime(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setAffectsSpawning(boolean arg0) {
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
    public void setExperienceLevelAndProgress(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setFlyingFallDamage(net.kyori.adventure.util.TriState arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setHasSeenWinScreen(boolean arg0) {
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
    public void setPlayerListHeaderFooter(
        net.md_5.bungee.api.chat.BaseComponent arg0,
        net.md_5.bungee.api.chat.BaseComponent arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setPlayerListHeaderFooter(
        net.md_5.bungee.api.chat.BaseComponent[] arg0,
        net.md_5.bungee.api.chat.BaseComponent[] arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setPlayerProfile(com.destroystokyo.paper.profile.PlayerProfile arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setPose(org.bukkit.entity.Pose arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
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
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setSimulationDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setSubtitle(net.md_5.bungee.api.chat.BaseComponent arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setSubtitle(net.md_5.bungee.api.chat.BaseComponent[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setTitleTimes(int arg0, int arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setViewDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setWardenTimeSinceLastWarning(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setWardenWarningCooldown(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setWardenWarningLevel(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void showElderGuardian(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void showTitle(net.md_5.bungee.api.chat.BaseComponent arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void showTitle(
        net.md_5.bungee.api.chat.BaseComponent arg0,
        net.md_5.bungee.api.chat.BaseComponent arg1,
        int arg2,
        int arg3,
        int arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void showTitle(net.md_5.bungee.api.chat.BaseComponent[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void showTitle(
        net.md_5.bungee.api.chat.BaseComponent[] arg0,
        net.md_5.bungee.api.chat.BaseComponent[] arg1,
        int arg2,
        int arg3,
        int arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void showWinScreen() {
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
    public boolean unlistPlayer(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void updateTitle(com.destroystokyo.paper.Title arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean wouldCollideUsing(org.bukkit.util.BoundingBox arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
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
    public int getProtocolVersion() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.net.InetSocketAddress getVirtualHost() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public long getLastLogin() {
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

    @Override
    public void sendSignChange(
        org.bukkit.Location arg0,
        java.util.List<? extends net.kyori.adventure.text.Component> arg1,
        org.bukkit.DyeColor arg2,
        boolean arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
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

        private final CraftPlayerProfile bukkit;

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
            throw new UnsupportedOperationException("UNSUPPORTED");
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
            throw new UnsupportedOperationException("UNSUPPORTED");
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
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        @Override
        public void setProperties(Collection<ProfileProperty> properties) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        @Override
        public boolean removeProperty(String property) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        @Override
        public void clearProperties() {
            throw new UnsupportedOperationException("UNSUPPORTED");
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
    }
}
