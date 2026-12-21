/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.destroystokyo.paper.block.TargetBlockInfo;
import com.destroystokyo.paper.entity.TargetEntityInfo;
import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.bukkit.CraftItemStackBridge;
import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.LivingEntityBridge;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.kyori.adventure.util.TriState;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.craftbukkit.v.CraftEquipmentSlot;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.craftbukkit.v.attribute.CraftAttribute;
import org.bukkit.craftbukkit.v.entity.CraftItem;
import org.bukkit.craftbukkit.v.entity.CraftLivingEntity;
import org.bukkit.craftbukkit.v.entity.CraftPlayer;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.craftbukkit.v.util.CraftVector;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.Collection;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Paper living-entity methods shared by CraftBukkit mixins and modded entity wrappers.
 */
public final class PaperLivingEntities {

    private static final ThreadLocal<Consumer<? super Projectile>> LAUNCH_CONSUMER = new ThreadLocal<>();

    private PaperLivingEntities() {
    }

    public static void acceptLaunch(Entity launch) {
        Consumer<? super Projectile> consumer = LAUNCH_CONSUMER.get();
        if (consumer != null && launch != null) {
            consumer.accept((Projectile) ((EntityBridge) launch).bridge$getBukkitEntity());
        }
    }

    public static void broadcastSlotBreak(CraftLivingEntity entity, org.bukkit.inventory.EquipmentSlot slot) {
        LivingEntity handle = entity.getHandle();
        handle.level().broadcastEntityEvent(handle, bridge(handle).bridge$entityEventForEquipmentBreak(CraftEquipmentSlot.getNMS(slot)));
    }

    public static void broadcastSlotBreak(
        CraftLivingEntity entity,
        org.bukkit.inventory.EquipmentSlot slot,
        Collection<Player> players
    ) {
        if (players.isEmpty()) {
            return;
        }
        LivingEntity handle = entity.getHandle();
        var packet = new net.minecraft.network.protocol.game.ClientboundEntityEventPacket(
            handle, bridge(handle).bridge$entityEventForEquipmentBreak(CraftEquipmentSlot.getNMS(slot)));
        for (Player player : players) {
            ((CraftPlayer) player).getHandle().connection.send(packet);
        }
    }

    public static boolean canUseEquipmentSlot(CraftLivingEntity entity, org.bukkit.inventory.EquipmentSlot slot) {
        return entity.getHandle().canUseSlot(CraftEquipmentSlot.getNMS(slot));
    }

    public static void clearActiveItem(CraftLivingEntity entity) {
        entity.getHandle().stopUsingItem();
    }

    public static boolean clearActivePotionEffects(CraftLivingEntity entity) {
        return bridge(entity.getHandle()).bridge$removeAllEffects(EntityPotionEffectEvent.Cause.PLUGIN);
    }

    public static void completeUsingActiveItem(CraftLivingEntity entity) {
        bridge(entity.getHandle()).bridge$completeUsingItem();
    }

    public static void damageItemStack(CraftLivingEntity entity, org.bukkit.inventory.EquipmentSlot slot, int amount) {
        EquipmentSlot nmsSlot = CraftEquipmentSlot.getNMS(slot);
        damageItemStack0(entity, entity.getHandle().getItemBySlot(nmsSlot), amount, nmsSlot);
    }

    public static ItemStack damageItemStack(CraftLivingEntity entity, ItemStack stack, int amount) {
        net.minecraft.world.item.ItemStack nmsStack;
        if (stack instanceof CraftItemStack craftItemStack) {
            nmsStack = ((CraftItemStackBridge) (Object) craftItemStack).bridge$getHandle();
            if (nmsStack == null || nmsStack.isEmpty()) {
                return stack;
            }
        } else {
            nmsStack = CraftItemStack.asNMSCopy(stack);
            stack = CraftItemStack.asCraftMirror(nmsStack);
        }
        damageItemStack0(entity, nmsStack, amount, null);
        return stack;
    }

    public static ItemStack getActiveItem(CraftLivingEntity entity) {
        return CraftItemStack.asCraftMirror(entity.getHandle().getUseItem());
    }

    public static org.bukkit.inventory.EquipmentSlot getActiveItemHand(CraftLivingEntity entity) {
        return CraftEquipmentSlot.getHand(entity.getHandle().getUsedItemHand());
    }

    public static int getActiveItemRemainingTime(CraftLivingEntity entity) {
        return entity.getHandle().getUseItemRemainingTicks();
    }

    public static int getActiveItemUsedTime(CraftLivingEntity entity) {
        return entity.getHandle().getTicksUsingItem();
    }

    public static int getArrowsStuck(CraftLivingEntity entity) {
        return entity.getHandle().getArrowCount();
    }

    public static int getBeeStingerCooldown(CraftLivingEntity entity) {
        return entity.getHandle().removeStingerTime;
    }

    public static int getBeeStingersInBody(CraftLivingEntity entity) {
        return entity.getHandle().getStingerCount();
    }

    public static float getBodyYaw(CraftLivingEntity entity) {
        return entity.getHandle().getVisualRotationYInDegrees();
    }

    public static float getForwardsMovement(CraftLivingEntity entity) {
        return entity.getHandle().zza;
    }

    public static TriState getFrictionState(CraftLivingEntity entity) {
        return bridge(entity.getHandle()).bridge$getFrictionState();
    }

    public static float getHurtDirection(CraftLivingEntity entity) {
        return entity.getHandle().getHurtDir();
    }

    public static int getNextArrowRemoval(CraftLivingEntity entity) {
        return entity.getHandle().removeArrowTime;
    }

    public static int getNextBeeStingerRemoval(CraftLivingEntity entity) {
        return entity.getHandle().removeStingerTime;
    }

    public static int getShieldBlockingDelay(CraftLivingEntity entity) {
        return bridge(entity.getHandle()).bridge$getShieldBlockingDelay();
    }

    public static float getSidewaysMovement(CraftLivingEntity entity) {
        return entity.getHandle().xxa;
    }

    public static Block getTargetBlock(CraftLivingEntity entity, int maxDistance, TargetBlockInfo.FluidMode fluidMode) {
        return entity.getTargetBlockExact(maxDistance, fluidMode.bukkit);
    }

    public static BlockFace getTargetBlockFace(CraftLivingEntity entity, int maxDistance, TargetBlockInfo.FluidMode fluidMode) {
        return getTargetBlockFace(entity, maxDistance, fluidMode.bukkit);
    }

    public static BlockFace getTargetBlockFace(CraftLivingEntity entity, int maxDistance, FluidCollisionMode fluidMode) {
        RayTraceResult result = entity.rayTraceBlocks(maxDistance, fluidMode);
        return result != null ? result.getHitBlockFace() : null;
    }

    public static TargetBlockInfo getTargetBlockInfo(CraftLivingEntity entity, int maxDistance, TargetBlockInfo.FluidMode fluidMode) {
        RayTraceResult result = entity.rayTraceBlocks(maxDistance, fluidMode.bukkit);
        if (result != null && result.getHitBlock() != null && result.getHitBlockFace() != null) {
            return new TargetBlockInfo(result.getHitBlock(), result.getHitBlockFace());
        }
        return null;
    }

    public static org.bukkit.entity.Entity getTargetEntity(CraftLivingEntity entity, int maxDistance, boolean ignoreBlocks) {
        EntityHitResult rayTrace = rayTraceEntity(entity, maxDistance, ignoreBlocks);
        return rayTrace == null ? null : ((EntityBridge) rayTrace.getEntity()).bridge$getBukkitEntity();
    }

    public static TargetEntityInfo getTargetEntityInfo(CraftLivingEntity entity, int maxDistance, boolean ignoreBlocks) {
        EntityHitResult rayTrace = rayTraceEntity(entity, maxDistance, ignoreBlocks);
        if (rayTrace == null) {
            return null;
        }
        Vec3 hit = rayTrace.getLocation();
        return new TargetEntityInfo(
            ((EntityBridge) rayTrace.getEntity()).bridge$getBukkitEntity(),
            new Vector(hit.x, hit.y, hit.z));
    }

    public static float getUpwardsMovement(CraftLivingEntity entity) {
        return entity.getHandle().yya;
    }

    public static boolean hasActiveItem(CraftLivingEntity entity) {
        return entity.getHandle().isUsingItem();
    }

    public static boolean hasLineOfSight(CraftLivingEntity entity, Location location) {
        LivingEntity handle = entity.getHandle();
        if (handle.level() != ((CraftWorld) location.getWorld()).getHandle()) {
            return false;
        }
        Vec3 start = new Vec3(handle.getX(), handle.getEyeY(), handle.getZ());
        Vec3 end = new Vec3(location.getX(), location.getY(), location.getZ());
        if (end.distanceToSqr(start) > 128.0D * 128.0D) {
            return false;
        }
        return handle.level().clip(new ClipContext(
            start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, handle)).getType() == HitResult.Type.MISS;
    }

    public static void heal(CraftLivingEntity entity, double amount, EntityRegainHealthEvent.RegainReason reason) {
        bridge(entity.getHandle()).bridge$heal((float) amount, reason);
    }

    public static boolean isJumping(CraftLivingEntity entity) {
        return bridge(entity.getHandle()).bridge$isJumping();
    }

    public static void knockback(CraftLivingEntity entity, double strength, double directionX, double directionZ) {
        Preconditions.checkArgument(strength > 0, "Knockback strength must be > 0");
        entity.getHandle().knockback(strength, directionX, directionZ);
    }

    public static <T extends Projectile> T launchProjectile(
        CraftLivingEntity entity,
        Class<? extends T> projectile,
        Vector velocity,
        Consumer<? super T> consumer
    ) {
        @SuppressWarnings("unchecked")
        Consumer<? super Projectile> launchConsumer = (Consumer<? super Projectile>) consumer;
        LAUNCH_CONSUMER.set(launchConsumer);
        try {
            return entity.launchProjectile(projectile, velocity);
        } finally {
            LAUNCH_CONSUMER.remove();
        }
    }

    public static void playPickupItemAnimation(CraftLivingEntity entity, org.bukkit.entity.Item item, int quantity) {
        entity.getHandle().take(((CraftItem) item).getHandle(), quantity);
    }

    public static RayTraceResult rayTraceEntities(CraftLivingEntity entity, int maxDistance, boolean ignoreBlocks) {
        EntityHitResult rayTrace = rayTraceEntity(entity, maxDistance, ignoreBlocks);
        return rayTrace == null
            ? null
            : new RayTraceResult(CraftVector.toBukkit(rayTrace.getLocation()),
                ((EntityBridge) rayTrace.getEntity()).bridge$getBukkitEntity());
    }

    public static void registerAttribute(CraftLivingEntity entity, Attribute attribute) {
        Preconditions.checkArgument(attribute != null, "attribute");
        bridge(entity.getHandle()).bridge$registerAttribute(CraftAttribute.bukkitToMinecraftHolder(attribute));
    }

    public static void setActiveItemRemainingTime(CraftLivingEntity entity, int ticks) {
        LivingEntity handle = entity.getHandle();
        Preconditions.checkArgument(ticks >= 0, "ticks must be >= 0");
        Preconditions.checkArgument(ticks <= handle.getUseItem().getUseDuration(handle), "ticks must be <= item use duration");
        bridge(handle).bridge$setUseItemRemaining(ticks);
    }

    public static void setArrowsInBody(CraftLivingEntity entity, int count, boolean fireEvent) {
        Preconditions.checkArgument(count >= 0, "New arrow amount must be >= 0");
        bridge(entity.getHandle()).bridge$setArrowCount(count, fireEvent);
    }

    public static void setArrowsStuck(CraftLivingEntity entity, int arrows) {
        entity.getHandle().setArrowCount(arrows);
    }

    public static void setBeeStingerCooldown(CraftLivingEntity entity, int ticks) {
        entity.getHandle().removeStingerTime = ticks;
    }

    public static void setBeeStingersInBody(CraftLivingEntity entity, int count) {
        Preconditions.checkArgument(count >= 0, "New bee stinger amount must be >= 0");
        entity.getHandle().setStingerCount(count);
    }

    public static void setBodyYaw(CraftLivingEntity entity, float bodyYaw) {
        entity.getHandle().setYBodyRot(bodyYaw);
    }

    public static void setFrictionState(CraftLivingEntity entity, TriState state) {
        java.util.Objects.requireNonNull(state, "state may not be null");
        bridge(entity.getHandle()).bridge$setFrictionState(state);
    }

    public static void setHurtDirection(CraftLivingEntity entity, float hurtDirection) {
        throw new UnsupportedOperationException("Cannot set the hurt direction on a non player");
    }

    public static void setJumping(CraftLivingEntity entity, boolean jumping) {
        LivingEntity handle = entity.getHandle();
        handle.setJumping(jumping);
        if (jumping && handle instanceof Mob mob) {
            mob.getJumpControl().jump();
        }
    }

    public static void setKiller(CraftLivingEntity entity, Player killer) {
        LivingEntity handle = entity.getHandle();
        net.minecraft.server.level.ServerPlayer player = killer == null ? null : ((CraftPlayer) killer).getHandle();
        handle.setLastHurtByPlayer(player);
        handle.setLastHurtByMob(player);
        bridge(handle).bridge$setLastHurtByPlayerTime(player == null ? 0 : 100);
    }

    public static void setNextArrowRemoval(CraftLivingEntity entity, int ticks) {
        Preconditions.checkArgument(ticks >= 0, "New amount of ticks before next arrow removal must be >= 0");
        entity.getHandle().removeArrowTime = ticks;
    }

    public static void setNextBeeStingerRemoval(CraftLivingEntity entity, int ticks) {
        Preconditions.checkArgument(ticks >= 0, "New amount of ticks before next bee stinger removal must be >= 0");
        entity.getHandle().removeStingerTime = ticks;
    }

    public static void setShieldBlockingDelay(CraftLivingEntity entity, int delay) {
        bridge(entity.getHandle()).bridge$setShieldBlockingDelay(delay);
    }

    public static void startUsingItem(CraftLivingEntity entity, org.bukkit.inventory.EquipmentSlot hand) {
        Preconditions.checkArgument(hand != null, "hand must not be null");
        switch (hand) {
            case HAND -> entity.getHandle().startUsingItem(InteractionHand.MAIN_HAND);
            case OFF_HAND -> entity.getHandle().startUsingItem(InteractionHand.OFF_HAND);
            default -> throw new IllegalArgumentException("hand may only be HAND or OFF_HAND");
        }
    }

    private static EntityHitResult rayTraceEntity(CraftLivingEntity entity, int maxDistance, boolean ignoreBlocks) {
        if (maxDistance < 1 || maxDistance > 120) {
            throw new IllegalArgumentException("maxDistance must be between 1-120");
        }
        LivingEntity handle = entity.getHandle();
        Vec3 start = handle.getEyePosition(1.0F);
        Vec3 direction = handle.getLookAngle();
        Vec3 end = start.add(direction.x * maxDistance, direction.y * maxDistance, direction.z * maxDistance);
        EntityHitResult result = null;
        double distance = 0.0D;
        AABB search = handle.getBoundingBox()
            .expandTowards(direction.x * maxDistance, direction.y * maxDistance, direction.z * maxDistance)
            .inflate(1.0D, 1.0D, 1.0D);
        for (Entity candidate : handle.level().getEntities(handle, search, EntitySelector.NO_SPECTATORS.and(Entity::isPickable))) {
            double inflate = candidate.getPickRadius();
            AABB box = candidate.getBoundingBox().inflate(inflate, inflate, inflate);
            Optional<Vec3> hit = box.clip(start, end);
            if (hit.isEmpty()) {
                continue;
            }
            double distanceTo = start.distanceToSqr(hit.get());
            if (result == null || distanceTo < distance) {
                result = new EntityHitResult(candidate, hit.get());
                distance = distanceTo;
            }
        }
        if (result == null || ignoreBlocks) {
            return result;
        }
        HitResult blocks = handle.level().clip(new ClipContext(
            start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, handle));
        if (blocks.getType() != HitResult.Type.MISS
            && start.distanceToSqr(blocks.getLocation()) <= start.distanceToSqr(result.getLocation())) {
            return null;
        }
        return result;
    }

    private static void damageItemStack0(
        CraftLivingEntity entity,
        net.minecraft.world.item.ItemStack stack,
        int amount,
        EquipmentSlot slot
    ) {
        stack.hurtAndBreak(amount, entity.getHandle(), slot);
    }

    private static LivingEntityBridge bridge(LivingEntity handle) {
        return (LivingEntityBridge) handle;
    }
}
