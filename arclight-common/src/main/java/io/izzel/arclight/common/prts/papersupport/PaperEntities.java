/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.server.level.ChunkMapBridge;
import io.izzel.arclight.common.bridge.core.server.level.ServerLevelBridge;
import io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge;
import io.izzel.arclight.common.bridge.core.world.server.ChunkMap_TrackedEntityBridge;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.craftbukkit.v.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Paper entity methods shared by CraftBukkit mixins and modded entity wrappers.
 */
public final class PaperEntities {

    private PaperEntities() {
    }

    public static void broadcastHurtAnimation(CraftEntity entity, Collection<Player> players) {
        Preconditions.checkArgument(!players.contains(entity), "Cannot broadcast hurt animation to self without a yaw");
        for (Player player : players) {
            ((CraftPlayer) player).sendHurtAnimation(0.0F);
        }
    }

    public static boolean collidesAt(CraftEntity entity, Location location) {
        Entity handle = entity.getHandle();
        AABB aabb = handle.getDimensions(handle.getPose()).makeBoundingBox(location.getX(), location.getY(), location.getZ());
        return !handle.level().noCollision(handle, aabb);
    }

    public static net.kyori.adventure.text.Component customName(CraftEntity entity) {
        return PaperAdventure.toAdventure(entity.getHandle().getCustomName());
    }

    public static void customName(CraftEntity entity, net.kyori.adventure.text.Component customName) {
        entity.getHandle().setCustomName(customName == null ? null : PaperAdventure.toVanilla(customName));
    }

    public static boolean fromMobSpawner(CraftEntity entity) {
        return ((EntityBridge) entity.getHandle()).bridge$getEntitySpawnReason() == CreatureSpawnEvent.SpawnReason.SPAWNER;
    }

    public static CreatureSpawnEvent.SpawnReason getEntitySpawnReason(CraftEntity entity) {
        return ((EntityBridge) entity.getHandle()).bridge$getEntitySpawnReason();
    }

    public static Location getOrigin(CraftEntity entity) {
        return ((EntityBridge) entity.getHandle()).bridge$getOrigin();
    }

    public static float getPitch(CraftEntity entity) {
        return entity.getHandle().getXRot();
    }

    public static io.papermc.paper.threadedregions.scheduler.EntityScheduler getScheduler(CraftEntity entity) {
        return PaperSchedulers.entity(entity);
    }

    public static String getScoreboardEntryName(CraftEntity entity) {
        return entity.getHandle().getScoreboardName();
    }

    public static Set<Player> getTrackedPlayers(CraftEntity entity) {
        Entity handle = entity.getHandle();
        if (!(handle.level() instanceof ServerLevel level)) {
            return Collections.emptySet();
        }
        var tracked = ((ChunkMapBridge) level.getChunkSource().chunkMap).bridge$trackedEntity(handle.getId());
        if (tracked == null) {
            return Collections.emptySet();
        }
        Set<Player> players = new HashSet<>();
        for (ServerPlayerConnection connection : ((ChunkMap_TrackedEntityBridge) tracked).bridge$getSeenBy()) {
            ServerPlayer player = connection.getPlayer();
            players.add(((ServerPlayerBridge) player).bridge$getBukkitEntity());
        }
        return players;
    }

    public static double getX(CraftEntity entity) {
        return entity.getHandle().getX();
    }

    public static double getY(CraftEntity entity) {
        return entity.getHandle().getY();
    }

    public static float getYaw(CraftEntity entity) {
        return ((EntityBridge) entity.getHandle()).bridge$getBukkitYaw();
    }

    public static double getZ(CraftEntity entity) {
        return entity.getHandle().getZ();
    }

    public static boolean hasFixedPose(CraftEntity entity) {
        return ((EntityBridge) entity.getHandle()).bridge$hasFixedPose();
    }

    public static boolean hasNoPhysics(CraftEntity entity) {
        return entity.getHandle().noPhysics;
    }

    public static boolean isFreezeTickingLocked(CraftEntity entity) {
        return ((EntityBridge) entity.getHandle()).bridge$isFreezeLocked();
    }

    public static boolean isInBubbleColumn(CraftEntity entity) {
        return ((EntityBridge) entity.getHandle()).bridge$isInBubbleColumn();
    }

    public static boolean isInLava(CraftEntity entity) {
        return entity.getHandle().isInLava();
    }

    public static boolean isInPowderedSnow(CraftEntity entity) {
        Entity handle = entity.getHandle();
        return handle.isInPowderSnow || handle.wasInPowderSnow;
    }

    public static boolean isInRain(CraftEntity entity) {
        return ((EntityBridge) entity.getHandle()).bridge$isInRain();
    }

    public static boolean isInWaterOrBubbleColumn(CraftEntity entity) {
        return entity.getHandle().isInWaterOrBubble();
    }

    public static boolean isInWaterOrRain(CraftEntity entity) {
        return entity.getHandle().isInWaterOrRain();
    }

    public static boolean isInWaterOrRainOrBubbleColumn(CraftEntity entity) {
        return entity.getHandle().isInWaterRainOrBubble();
    }

    public static boolean isInvisible(CraftEntity entity) {
        return entity.getHandle().isInvisible();
    }

    public static boolean isSneaking(CraftEntity entity) {
        return entity.getHandle().isShiftKeyDown();
    }

    public static boolean isTicking(CraftEntity entity) {
        Entity handle = entity.getHandle();
        return handle.level() instanceof ServerLevel level && level.isPositionEntityTicking(handle.blockPosition());
    }

    public static boolean isUnderWater(CraftEntity entity) {
        return entity.getHandle().isUnderWater();
    }

    public static void lockFreezeTicks(CraftEntity entity, boolean locked) {
        ((EntityBridge) entity.getHandle()).bridge$setFreezeLocked(locked);
    }

    public static net.kyori.adventure.text.Component name(CraftEntity entity) {
        net.kyori.adventure.text.Component name = PaperAdventure.toAdventure(entity.getHandle().getName());
        return name == null ? net.kyori.adventure.text.Component.empty() : name;
    }

    public static void setInvisible(CraftEntity entity, boolean invisible) {
        EntityBridge handle = (EntityBridge) entity.getHandle();
        handle.bridge$setPersistentInvisibility(invisible);
        entity.getHandle().setInvisible(invisible);
    }

    public static void setNoPhysics(CraftEntity entity, boolean noPhysics) {
        entity.getHandle().noPhysics = noPhysics;
    }

    public static void setPose(CraftEntity entity, org.bukkit.entity.Pose pose, boolean fixed) {
        Preconditions.checkNotNull(pose, "Pose cannot be null");
        EntityBridge handle = (EntityBridge) entity.getHandle();
        handle.bridge$setFixedPose(false);
        entity.getHandle().setPose(net.minecraft.world.entity.Pose.values()[pose.ordinal()]);
        handle.bridge$setFixedPose(fixed);
    }

    public static void setSneaking(CraftEntity entity, boolean sneaking) {
        entity.getHandle().setShiftKeyDown(sneaking);
    }

    public static boolean spawnAt(CraftEntity entity, Location location, CreatureSpawnEvent.SpawnReason reason) {
        Preconditions.checkNotNull(location, "location cannot be null");
        Preconditions.checkNotNull(reason, "reason cannot be null");
        Entity handle = entity.getHandle();
        ServerLevel level = ((CraftWorld) location.getWorld()).getHandle();
        EntityBridge bridge = (EntityBridge) handle;
        bridge.bridge$setLevel(level);
        handle.setPos(location.getX(), location.getY(), location.getZ());
        bridge.bridge$setRot(location.getYaw(), location.getPitch());
        if (entity.isValid() || !((ServerLevelBridge) level).bridge$addEntitySerialized(handle, reason)) {
            return false;
        }
        for (Entity passenger : handle.getIndirectPassengers()) {
            if (passenger.level() instanceof ServerLevel passengerLevel) {
                ((ServerLevelBridge) passengerLevel).bridge$addEntitySerialized(passenger, reason);
            }
        }
        return true;
    }

    public static net.kyori.adventure.text.Component teamDisplayName(CraftEntity entity) {
        net.kyori.adventure.text.Component name = PaperAdventure.toAdventure(entity.getHandle().getDisplayName());
        return name == null ? net.kyori.adventure.text.Component.empty() : name;
    }

    public static boolean teleport(
        CraftEntity entity,
        Location location,
        PlayerTeleportEvent.TeleportCause cause,
        io.papermc.paper.entity.TeleportFlag[] flags
    ) {
        if (flags == null || flags.length == 0) {
            return entity.teleport(location, cause);
        }
        Preconditions.checkArgument(location != null, "location cannot be null");
        location.checkFinite();
        Set<io.papermc.paper.entity.TeleportFlag> flagSet = Set.of(flags);
        boolean dismount = !flagSet.contains(io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_VEHICLE);
        boolean retainPassengers = flagSet.contains(io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS);
        Entity handle = entity.getHandle();
        if (retainPassengers && handle.isVehicle() && location.getWorld() != entity.getWorld()) {
            return false;
        }
        if (!dismount && handle.isPassenger() && location.getWorld() != entity.getWorld()) {
            return false;
        }
        if ((!retainPassengers && handle.isVehicle()) || handle.isRemoved()) {
            return false;
        }
        if (dismount) {
            handle.stopRiding();
        }
        if (location.getWorld() != null && !location.getWorld().equals(entity.getWorld())) {
            handle.changeDimension(new net.minecraft.world.level.portal.DimensionTransition(
                ((CraftWorld) location.getWorld()).getHandle(),
                new net.minecraft.world.phys.Vec3(location.getX(), location.getY(), location.getZ()),
                net.minecraft.world.phys.Vec3.ZERO,
                location.getPitch(),
                location.getYaw(),
                net.minecraft.world.level.portal.DimensionTransition.DO_NOTHING));
            return true;
        }
        handle.absMoveTo(location.getX(), location.getY(), location.getZ(), location.getYaw(), location.getPitch());
        handle.setYHeadRot(location.getYaw());
        if (retainPassengers && handle.isVehicle()) {
            ((EntityBridge) handle).bridge$teleportPassengers();
        }
        return true;
    }

    public static CompletableFuture<Boolean> teleportAsync(
        CraftEntity entity,
        Location location,
        PlayerTeleportEvent.TeleportCause cause
    ) {
        return PaperTeleports.teleportAsync(entity, location, cause);
    }

    public static boolean wouldCollideUsing(CraftEntity entity, org.bukkit.util.BoundingBox boundingBox) {
        Entity handle = entity.getHandle();
        AABB aabb = new AABB(
            boundingBox.getMinX(), boundingBox.getMinY(), boundingBox.getMinZ(),
            boundingBox.getMaxX(), boundingBox.getMaxY(), boundingBox.getMaxZ());
        return !handle.level().noCollision(handle, aabb);
    }
}
