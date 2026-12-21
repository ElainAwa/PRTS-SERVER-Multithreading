/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.bukkit.CraftEntityBridge;
import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.AreaEffectCloudBridge;
import io.izzel.arclight.common.bridge.core.world.entity.ExperienceOrbBridge;
import io.izzel.arclight.common.bridge.core.world.entity.LightningBoltBridge;
import io.izzel.arclight.common.bridge.core.world.entity.item.FallingBlockEntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.item.ItemEntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.projectile.AbstractArrowBridge;
import io.izzel.arclight.common.bridge.core.world.entity.projectile.FireworkRocketEntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.projectile.FishingHookBridge;
import io.izzel.arclight.common.bridge.core.world.entity.projectile.ProjectileBridge;
import io.izzel.arclight.common.bridge.core.world.entity.projectile.ShulkerBulletBridge;
import io.izzel.arclight.common.bridge.core.world.entity.projectile.ThrownPotionBridge;
import io.izzel.arclight.common.bridge.core.world.entity.projectile.ThrownTridentBridge;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.MinecartFurnace;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.craftbukkit.v.CraftLootTable;
import org.bukkit.craftbukkit.v.CraftSound;
import org.bukkit.craftbukkit.v.block.CraftBlock;
import org.bukkit.craftbukkit.v.block.CraftBlockEntityState;
import org.bukkit.craftbukkit.v.block.CraftBlockStates;
import org.bukkit.craftbukkit.v.block.data.CraftBlockData;
import org.bukkit.craftbukkit.v.entity.AbstractProjectile;
import org.bukkit.craftbukkit.v.entity.CraftAbstractArrow;
import org.bukkit.craftbukkit.v.entity.CraftAreaEffectCloud;
import org.bukkit.craftbukkit.v.entity.CraftBoat;
import org.bukkit.craftbukkit.v.entity.CraftEnderDragonPart;
import org.bukkit.craftbukkit.v.entity.CraftEnderSignal;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.craftbukkit.v.entity.CraftExperienceOrb;
import org.bukkit.craftbukkit.v.entity.CraftFallingBlock;
import org.bukkit.craftbukkit.v.entity.CraftFireball;
import org.bukkit.craftbukkit.v.entity.CraftFirework;
import org.bukkit.craftbukkit.v.entity.CraftFishHook;
import org.bukkit.craftbukkit.v.entity.CraftItem;
import org.bukkit.craftbukkit.v.entity.CraftLightningStrike;
import org.bukkit.craftbukkit.v.entity.CraftLivingEntity;
import org.bukkit.craftbukkit.v.entity.CraftMinecart;
import org.bukkit.craftbukkit.v.entity.CraftMinecartContainer;
import org.bukkit.craftbukkit.v.entity.CraftMinecartFurnace;
import org.bukkit.craftbukkit.v.entity.CraftShulkerBullet;
import org.bukkit.craftbukkit.v.entity.CraftTNTPrimed;
import org.bukkit.craftbukkit.v.entity.CraftTextDisplay;
import org.bukkit.craftbukkit.v.entity.CraftThrownPotion;
import org.bukkit.craftbukkit.v.entity.CraftTrident;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.craftbukkit.v.util.CraftLocation;
import org.bukkit.craftbukkit.v.util.CraftMagicNumbers;
import org.bukkit.entity.Entity;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.loot.LootTable;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.util.Vector;

/** Paper API compatibility helpers for projectiles, vehicles, displays, and non-mob entities. */
public final class PaperEntityMiscHelpers {

    private PaperEntityMiscHelpers() {
    }

    public static final class AreaEffectClouds {

        private AreaEffectClouds() {
        }

        public static UUID getOwnerUniqueId(CraftAreaEffectCloud cloud) {
            return ((AreaEffectCloudBridge) cloud.getHandle()).bridge$getOwnerUUID();
        }

        public static void setOwnerUniqueId(CraftAreaEffectCloud cloud, UUID ownerUuid) {
            cloud.getHandle().setOwner(null);
            ((AreaEffectCloudBridge) cloud.getHandle()).bridge$setOwnerUUID(ownerUuid);
        }
    }

    public static final class Arrows {

        private Arrows() {
        }

        public static org.bukkit.inventory.ItemStack getItemStack(CraftAbstractArrow arrow) {
            return CraftItemStack.asCraftMirror(arrow.getHandle().getPickupItemStackOrigin());
        }

        public static void setItemStack(CraftAbstractArrow arrow, org.bukkit.inventory.ItemStack stack) {
            Preconditions.checkArgument(stack != null, "org.bukkit.inventory.ItemStack cannot be null");
            arrow.setItem(stack);
        }

        public static void setLifetimeTicks(CraftAbstractArrow arrow, int ticks) {
            ((AbstractArrowBridge) arrow.getHandle()).bridge$setLife(ticks);
        }

        public static int getLifetimeTicks(CraftAbstractArrow arrow) {
            return ((AbstractArrowBridge) arrow.getHandle()).bridge$getLife();
        }

        public static Sound getHitSound(CraftAbstractArrow arrow) {
            return CraftSound.minecraftToBukkit(((AbstractArrowBridge) arrow.getHandle()).bridge$getSoundEvent());
        }

        public static void setHitSound(CraftAbstractArrow arrow, Sound sound) {
            arrow.getHandle().setSoundEvent(CraftSound.bukkitToMinecraft(sound));
        }

        public static void setShooter(CraftAbstractArrow arrow, ProjectileSource shooter, boolean resetPickupStatus) {
            if (shooter instanceof CraftEntity craftEntity) {
                arrow.getHandle().setOwner(craftEntity.getHandle());
            } else {
                arrow.getHandle().setOwner(null);
            }
            ((EntityBridge) arrow.getHandle()).bridge$setProjectileSource(shooter);
        }
    }

    public static final class Boats {

        private Boats() {
        }

        public static Material getBoatMaterial(CraftBoat boat) {
            return CraftMagicNumbers.getMaterial(boat.getHandle().getDropItem());
        }
    }

    public static final class EnderDragonParts {

        private EnderDragonParts() {
        }

        public static void heal(CraftEnderDragonPart part, double amount, EntityRegainHealthEvent.RegainReason reason) {
            PaperLivingEntities.heal((CraftLivingEntity) part.getParent(), amount, reason);
        }
    }

    public static final class EnderSignals {

        private EnderSignals() {
        }

        public static void setTargetLocation(CraftEnderSignal signal, Location location, boolean update) {
            Preconditions.checkArgument(location != null, "Location cannot be null");
            Preconditions.checkArgument(
                signal.getWorld().equals(location.getWorld()),
                "Cannot target EnderSignal across worlds"
            );
            BlockPos pos = CraftLocation.toBlockPosition(location);
            EyeOfEnder handle = signal.getHandle();
            if (update) {
                handle.signalTo(pos);
                return;
            }
            // Vanilla signalTo always resets life and the drop flag; keep those when only the target should change.
            double dx = pos.getX() - handle.getX();
            double dz = pos.getZ() - handle.getZ();
            double distance = Math.sqrt(dx * dx + dz * dz);
            if (distance > 12.0D) {
                handle.tx = handle.getX() + dx / distance * 12.0D;
                handle.tz = handle.getZ() + dz / distance * 12.0D;
                handle.ty = handle.getY() + 8.0D;
            } else {
                handle.tx = pos.getX();
                handle.ty = pos.getY();
                handle.tz = pos.getZ();
            }
        }
    }

    public static final class ExperienceOrbs {

        private ExperienceOrbs() {
        }

        public static int getCount(CraftExperienceOrb orb) {
            return ((ExperienceOrbBridge) orb.getHandle()).bridge$getCount();
        }

        public static void setCount(CraftExperienceOrb orb, int count) {
            ((ExperienceOrbBridge) orb.getHandle()).bridge$setCount(count);
        }

        public static java.util.UUID getSourceEntityId(CraftExperienceOrb orb) {
            return ((ExperienceOrbBridge) orb.getHandle()).bridge$getSourceEntityId();
        }

        public static java.util.UUID getTriggerEntityId(CraftExperienceOrb orb) {
            return ((ExperienceOrbBridge) orb.getHandle()).bridge$getTriggerEntityId();
        }

        public static org.bukkit.entity.ExperienceOrb.SpawnReason getSpawnReason(CraftExperienceOrb orb) {
            return ((ExperienceOrbBridge) orb.getHandle()).bridge$getSpawnReason();
        }
    }

    public static final class FallingBlocks {

        private FallingBlocks() {
        }

        public static void setBlockData(CraftFallingBlock fallingBlock, BlockData blockData) {
            Preconditions.checkArgument(blockData != null, "blockData");
            FallingBlockEntityBridge bridge = (FallingBlockEntityBridge) fallingBlock.getHandle();
            BlockState oldState = bridge.bridge$getBlockState();
            BlockState newState = ((CraftBlockData) blockData).getState();
            bridge.bridge$setBlockState(newState);
            bridge.bridge$setBlockData(null);
            if (oldState != newState) {
                ((CraftEntityBridge) fallingBlock).bridge$update();
            }
        }

        public static org.bukkit.block.BlockState getBlockState(CraftFallingBlock fallingBlock) {
            FallingBlockEntityBridge bridge = (FallingBlockEntityBridge) fallingBlock.getHandle();
            return CraftBlockStates.getBlockState(bridge.bridge$getBlockState(), bridge.bridge$getBlockData());
        }

        public static void setBlockState(CraftFallingBlock fallingBlock, org.bukkit.block.BlockState blockState) {
            Preconditions.checkArgument(blockState != null, "blockState");
            setBlockData(fallingBlock, blockState.getBlockData());
            if (blockState instanceof CraftBlockEntityState<?> tileEntity) {
                ((FallingBlockEntityBridge) fallingBlock.getHandle()).bridge$setBlockData(tileEntity.getSnapshotNBT());
            }
        }

        public static boolean doesAutoExpire(CraftFallingBlock fallingBlock) {
            return ((FallingBlockEntityBridge) fallingBlock.getHandle()).bridge$doesAutoExpire();
        }

        public static void shouldAutoExpire(CraftFallingBlock fallingBlock, boolean autoExpire) {
            ((FallingBlockEntityBridge) fallingBlock.getHandle()).bridge$setAutoExpire(autoExpire);
        }
    }

    public static final class Fireballs {

        private Fireballs() {
        }

        public static Vector getPower(CraftFireball fireball) {
            return fireball.getAcceleration();
        }

        public static void setPower(CraftFireball fireball, Vector power) {
            fireball.setAcceleration(power);
        }
    }

    public static final class Fireworks {

        private Fireworks() {
        }

        public static org.bukkit.inventory.ItemStack getItem(CraftFirework firework) {
            return CraftItemStack.asBukkitCopy(firework.getHandle().getItem());
        }

        public static void setItem(CraftFirework firework, org.bukkit.inventory.ItemStack itemStack) {
            FireworkMeta meta = firework.getFireworkMeta();
            net.minecraft.world.item.ItemStack nmsItem = itemStack == null
                ? new net.minecraft.world.item.ItemStack(Items.FIREWORK_ROCKET)
                : CraftItemStack.asNMSCopy(itemStack);
            FireworkRocketEntityBridge bridge = (FireworkRocketEntityBridge) firework.getHandle();
            bridge.bridge$setFireworkItem(nmsItem);
            net.minecraft.world.item.ItemStack item = firework.getHandle().getItem();
            CraftItemStack.setItemMeta(item, meta);
            bridge.bridge$setFireworkItem(item);
        }

        public static java.util.UUID getSpawningEntity(CraftFirework firework) {
            return ((FireworkRocketEntityBridge) firework.getHandle()).bridge$getSpawningEntity();
        }

        public static int getTicksFlown(CraftFirework firework) {
            return firework.getLife();
        }

        public static void setTicksFlown(CraftFirework firework, int ticks) {
            firework.setLife(ticks);
        }

        public static int getTicksToDetonate(CraftFirework firework) {
            return firework.getMaxLife();
        }

        public static void setTicksToDetonate(CraftFirework firework, int ticks) {
            firework.setMaxLife(ticks);
        }
    }

    public static final class FishHooks {

        private FishHooks() {
        }

        public static int getWaitTime(CraftFishHook hook) {
            return ((FishingHookBridge) hook.getHandle()).bridge$getTimeUntilLured();
        }

        public static void setWaitTime(CraftFishHook hook, int ticks) {
            ((FishingHookBridge) hook.getHandle()).bridge$setTimeUntilLured(ticks);
        }

        public static int getTimeUntilBite(CraftFishHook hook) {
            return ((FishingHookBridge) hook.getHandle()).bridge$getTimeUntilHooked();
        }

        public static void setTimeUntilBite(CraftFishHook hook, int ticks) {
            Preconditions.checkArgument(ticks >= 1, "Cannot set time until bite to less than 1 (%s<1)", ticks);
            FishingHookBridge bridge = (FishingHookBridge) hook.getHandle();
            boolean alreadyInLuringPhase = bridge.bridge$getTimeUntilHooked() > 0 && bridge.bridge$getTimeUntilLured() <= 0;
            if (!alreadyInLuringPhase) {
                FishingHook handle = hook.getHandle();
                bridge.bridge$setFishAngle(Mth.nextFloat(handle.getRandom(), bridge.bridge$getMinLureAngle(),
                    bridge.bridge$getMaxLureAngle()));
                bridge.bridge$setTimeUntilLured(0);
            }
            bridge.bridge$setTimeUntilHooked(ticks);
        }

        public static void resetFishingState(CraftFishHook hook) {
            FishingHookBridge bridge = (FishingHookBridge) hook.getHandle();
            bridge.bridge$resetTimeUntilLured();
            bridge.bridge$setTimeUntilHooked(0);
        }
    }

    public static final class ItemEntities {

        private static final int NO_PICKUP_TIME = Short.MAX_VALUE;

        private ItemEntities() {
        }

        public static boolean canMobPickup(CraftItem item) {
            return bridge(item).bridge$canMobPickup();
        }

        public static void setCanMobPickup(CraftItem item, boolean canMobPickup) {
            bridge(item).bridge$setCanMobPickup(canMobPickup);
        }

        public static boolean canPlayerPickup(CraftItem item) {
            return item.getPickupDelay() != NO_PICKUP_TIME;
        }

        public static void setCanPlayerPickup(CraftItem item, boolean canPlayerPickup) {
            item.setPickupDelay(canPlayerPickup ? 0 : NO_PICKUP_TIME);
        }

        public static boolean willAge(CraftItem item) {
            return !item.isUnlimitedLifetime();
        }

        public static void setWillAge(CraftItem item, boolean willAge) {
            item.setUnlimitedLifetime(!willAge);
        }

        public static int getHealth(CraftItem item) {
            return bridge(item).bridge$getHealth();
        }

        public static void setHealth(CraftItem item, int health) {
            ItemEntity handle = item.getHandle();
            if (health <= 0) {
                handle.getItem().onDestroyed(handle);
                ((EntityBridge) handle).bridge$pushEntityRemoveCause(EntityRemoveEvent.Cause.PLUGIN);
                handle.discard();
            } else {
                bridge(item).bridge$setHealth(health);
            }
        }

        private static ItemEntityBridge bridge(CraftItem item) {
            return (ItemEntityBridge) item.getHandle();
        }
    }

    public static final class LightningStrikes {

        private LightningStrikes() {
        }

        public static Entity getCausingEntity(CraftLightningStrike strike) {
            ServerPlayer cause = strike.getHandle().getCause();
            return cause == null ? null : ((EntityBridge) cause).bridge$getBukkitEntity();
        }

        public static int getFlashCount(CraftLightningStrike strike) {
            return ((LightningBoltBridge) strike.getHandle()).bridge$getFlashes();
        }

        public static void setFlashCount(CraftLightningStrike strike, int flashes) {
            Preconditions.checkArgument(flashes >= 0, "Flashes has to be a positive number!");
            ((LightningBoltBridge) strike.getHandle()).bridge$setFlashes(flashes);
        }
    }

    public static final class MinecartFurnaces {

        private MinecartFurnaces() {
        }

        public static double getPushX(CraftMinecartFurnace minecart) {
            return handle(minecart).xPush;
        }

        public static double getPushZ(CraftMinecartFurnace minecart) {
            return handle(minecart).zPush;
        }

        public static void setPushX(CraftMinecartFurnace minecart, double pushX) {
            handle(minecart).xPush = pushX;
        }

        public static void setPushZ(CraftMinecartFurnace minecart, double pushZ) {
            handle(minecart).zPush = pushZ;
        }

        private static MinecartFurnace handle(CraftMinecartFurnace minecart) {
            return minecart.getHandle();
        }
    }

    public static final class Minecarts {

        private Minecarts() {
        }

        public static Material getMinecartMaterial(CraftMinecart minecart) {
            return CraftMagicNumbers.getMaterial(minecart.getHandle().getPickResult().getItem());
        }

        public static void setLootTable(CraftMinecartContainer minecart, LootTable table, long seed) {
            minecart.getHandle().setLootTable(CraftLootTable.bukkitToMinecraft(table), seed);
        }
    }

    public static final class PrimedTnt {

        private PrimedTnt() {
        }

        public static BlockData getBlockData(CraftTNTPrimed tnt) {
            return CraftBlockData.fromData(tnt.getHandle().getBlockState());
        }

        public static void setBlockData(CraftTNTPrimed tnt, BlockData data) {
            Preconditions.checkArgument(
                data != null,
                "The visual block data of this tnt cannot be null. To reset it just set to the TNT default block data"
            );
            tnt.getHandle().setBlockState(((CraftBlockData) data).getState());
        }
    }

    public static final class Projectiles {

        private Projectiles() {
        }

        public static boolean hasLeftShooter(AbstractProjectile projectile) {
            return bridge(projectile).bridge$hasLeftOwner();
        }

        public static void setHasLeftShooter(AbstractProjectile projectile, boolean leftShooter) {
            bridge(projectile).bridge$setLeftOwner(leftShooter);
        }

        public static boolean hasBeenShot(AbstractProjectile projectile) {
            return bridge(projectile).bridge$hasBeenShot();
        }

        public static void setHasBeenShot(AbstractProjectile projectile, boolean beenShot) {
            bridge(projectile).bridge$setHasBeenShot(beenShot);
        }

        public static boolean canHitEntity(AbstractProjectile projectile, Entity entity) {
            return bridge(projectile).bridge$canHitEntity(((CraftEntity) entity).getHandle());
        }

        public static void hitEntity(AbstractProjectile projectile, Entity entity) {
            bridge(projectile).bridge$hitEntity(new EntityHitResult(((CraftEntity) entity).getHandle()));
        }

        public static void hitEntity(AbstractProjectile projectile, Entity entity, Vector vector) {
            bridge(projectile).bridge$hitEntity(new EntityHitResult(
                ((CraftEntity) entity).getHandle(),
                new Vec3(vector.getX(), vector.getY(), vector.getZ())
            ));
        }

        public static UUID getOwnerUniqueId(AbstractProjectile projectile) {
            return bridge(projectile).bridge$getOwnerUUID();
        }

        private static ProjectileBridge bridge(AbstractProjectile projectile) {
            return (ProjectileBridge) (Projectile) projectile.getHandle();
        }
    }

    public static final class ShulkerBullets {

        private ShulkerBullets() {
        }

        public static Vector getTargetDelta(CraftShulkerBullet bullet) {
            ShulkerBulletBridge bridge = (ShulkerBulletBridge) bullet.getHandle();
            return new Vector(bridge.bridge$getTargetDeltaX(), bridge.bridge$getTargetDeltaY(),
                bridge.bridge$getTargetDeltaZ());
        }

        public static void setTargetDelta(CraftShulkerBullet bullet, Vector vector) {
            ShulkerBulletBridge bridge = (ShulkerBulletBridge) bullet.getHandle();
            bridge.bridge$setTargetDelta(vector.getX(), vector.getY(), vector.getZ());
        }

        public static BlockFace getCurrentMovementDirection(CraftShulkerBullet bullet) {
            Direction direction = ((ShulkerBulletBridge) bullet.getHandle()).bridge$getCurrentMoveDirection();
            return direction == null ? null : CraftBlock.notchToBlockFace(direction);
        }

        public static void setCurrentMovementDirection(CraftShulkerBullet bullet, BlockFace movementDirection) {
            ShulkerBulletBridge bridge = (ShulkerBulletBridge) bullet.getHandle();
            bridge.bridge$setCurrentMoveDirection(CraftBlock.blockFaceToNotch(movementDirection));
        }

        public static int getFlightSteps(CraftShulkerBullet bullet) {
            return ((ShulkerBulletBridge) bullet.getHandle()).bridge$getFlightSteps();
        }

        public static void setFlightSteps(CraftShulkerBullet bullet, int steps) {
            ((ShulkerBulletBridge) bullet.getHandle()).bridge$setFlightSteps(steps);
        }
    }

    public static final class TextDisplays {

        private TextDisplays() {
        }

        public static net.kyori.adventure.text.Component text(CraftTextDisplay display) {
            return PaperAdventure.toAdventure(display.getHandle().getText());
        }

        public static void text(CraftTextDisplay display, net.kyori.adventure.text.Component text) {
            display.getHandle().setText(text == null ? Component.empty() : PaperAdventure.toVanilla(text));
        }
    }

    public static final class ThrownPotions {

        private ThrownPotions() {
        }

        public static PotionMeta getPotionMeta(CraftThrownPotion potion) {
            return (PotionMeta) CraftItemStack.asBukkitCopy(potion.getHandle().getItem()).getItemMeta();
        }

        public static void setPotionMeta(CraftThrownPotion potion, PotionMeta meta) {
            org.bukkit.inventory.ItemStack item = CraftItemStack.asBukkitCopy(potion.getHandle().getItem());
            item.setItemMeta(meta);
            potion.getHandle().setItem(CraftItemStack.asNMSCopy(item));
        }

        public static void splash(CraftThrownPotion potion) {
            ((ThrownPotionBridge) potion.getHandle()).bridge$splash();
        }
    }

    public static final class Tridents {

        private Tridents() {
        }

        public static boolean hasGlint(CraftTrident trident) {
            return ((ThrownTridentBridge) trident.getHandle()).bridge$isFoil();
        }

        public static void setGlint(CraftTrident trident, boolean glint) {
            ((ThrownTridentBridge) trident.getHandle()).bridge$setFoil(glint);
        }

        public static int getLoyaltyLevel(CraftTrident trident) {
            return ((ThrownTridentBridge) trident.getHandle()).bridge$getLoyalty();
        }

        public static void setLoyaltyLevel(CraftTrident trident, int loyaltyLevel) {
            Preconditions.checkArgument(loyaltyLevel >= 0 && loyaltyLevel <= 127,
                "The loyalty level has to be between 0 and 127");
            ((ThrownTridentBridge) trident.getHandle()).bridge$setLoyalty((byte) loyaltyLevel);
        }

        public static boolean hasDealtDamage(CraftTrident trident) {
            return ((ThrownTridentBridge) trident.getHandle()).bridge$hasDealtDamage();
        }

        public static void setHasDealtDamage(CraftTrident trident, boolean hasDealtDamage) {
            ((ThrownTridentBridge) trident.getHandle()).bridge$setHasDealtDamage(hasDealtDamage);
        }
    }
}
