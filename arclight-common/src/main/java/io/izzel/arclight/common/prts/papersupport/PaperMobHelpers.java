/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.LivingEntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.ambient.BatBridge;
import io.izzel.arclight.common.bridge.core.world.entity.animal.BeeBridge;
import io.izzel.arclight.common.bridge.core.world.entity.animal.CatBridge;
import io.izzel.arclight.common.bridge.core.world.entity.animal.FoxBridge;
import io.izzel.arclight.common.bridge.core.world.entity.animal.PandaBridge;
import io.izzel.arclight.common.bridge.core.world.entity.animal.RabbitBridge;
import io.izzel.arclight.common.bridge.core.world.entity.animal.TurtleBridge;
import io.izzel.arclight.common.bridge.core.world.entity.animal.frog.TadpoleBridge;
import io.izzel.arclight.common.bridge.core.world.entity.animal.horse.AbstractHorseBridge;
import io.izzel.arclight.common.bridge.core.world.entity.animal.horse.LlamaBridge;
import io.izzel.arclight.common.bridge.core.world.entity.boss.wither.WitherBossBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.AbstractSkeletonBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.CreeperIgniteBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.EnderManBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.EndermiteBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.EvokerBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.GhastBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.PhantomBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.RavagerBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.SkeletonBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.SlimeBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.VexBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.WitchBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.ZombieBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.ZombieVillagerBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.piglin.PiglinBridge;
import io.izzel.arclight.common.bridge.core.world.entity.npc.WanderingTraderBridge;
import java.util.UUID;
import net.kyori.adventure.util.TriState;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.Cat;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.monster.ZombieVillager;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.item.ItemStack;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.craftbukkit.v.entity.CraftAbstractHorse;
import org.bukkit.craftbukkit.v.entity.CraftAbstractSkeleton;
import org.bukkit.craftbukkit.v.entity.CraftBat;
import org.bukkit.craftbukkit.v.entity.CraftBee;
import org.bukkit.craftbukkit.v.entity.CraftCat;
import org.bukkit.craftbukkit.v.entity.CraftChicken;
import org.bukkit.craftbukkit.v.entity.CraftCreeper;
import org.bukkit.craftbukkit.v.entity.CraftDolphin;
import org.bukkit.craftbukkit.v.entity.CraftEnderman;
import org.bukkit.craftbukkit.v.entity.CraftEndermite;
import org.bukkit.craftbukkit.v.entity.CraftEvoker;
import org.bukkit.craftbukkit.v.entity.CraftFox;
import org.bukkit.craftbukkit.v.entity.CraftGhast;
import org.bukkit.craftbukkit.v.entity.CraftLivingEntity;
import org.bukkit.craftbukkit.v.entity.CraftLlama;
import org.bukkit.craftbukkit.v.entity.CraftMob;
import org.bukkit.craftbukkit.v.entity.CraftPanda;
import org.bukkit.craftbukkit.v.entity.CraftPhantom;
import org.bukkit.craftbukkit.v.entity.CraftPiglin;
import org.bukkit.craftbukkit.v.entity.CraftPolarBear;
import org.bukkit.craftbukkit.v.entity.CraftRabbit;
import org.bukkit.craftbukkit.v.entity.CraftRavager;
import org.bukkit.craftbukkit.v.entity.CraftSheep;
import org.bukkit.craftbukkit.v.entity.CraftSkeleton;
import org.bukkit.craftbukkit.v.entity.CraftSkeletonHorse;
import org.bukkit.craftbukkit.v.entity.CraftSlime;
import org.bukkit.craftbukkit.v.entity.CraftTadpole;
import org.bukkit.craftbukkit.v.entity.CraftTameableAnimal;
import org.bukkit.craftbukkit.v.entity.CraftTurtle;
import org.bukkit.craftbukkit.v.entity.CraftVex;
import org.bukkit.craftbukkit.v.entity.CraftVillagerZombie;
import org.bukkit.craftbukkit.v.entity.CraftWanderingTrader;
import org.bukkit.craftbukkit.v.entity.CraftWarden;
import org.bukkit.craftbukkit.v.entity.CraftWitch;
import org.bukkit.craftbukkit.v.entity.CraftWither;
import org.bukkit.craftbukkit.v.entity.CraftZombie;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.craftbukkit.v.util.CraftLocation;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Panda;
import org.bukkit.event.entity.EntityPotionEffectEvent;

/** Paper API compatibility helpers for vanilla mob entities. */
public final class PaperMobHelpers {

    private PaperMobHelpers() {
    }

    public static final class Bats {

        private Bats() {
        }

        public static Location getTargetLocation(CraftBat bat) {
            BlockPos pos = ((BatBridge) bat.getHandle()).bridge$getTargetPosition();
            if (pos == null) {
                return null;
            }
            return CraftLocation.toBukkit(pos, bat.getWorld());
        }

        public static void setTargetLocation(CraftBat bat, Location location) {
            BlockPos pos = location == null ? null : CraftLocation.toBlockPosition(location);
            ((BatBridge) bat.getHandle()).bridge$setTargetPosition(pos);
        }
    }

    public static final class Bees {

        private Bees() {
        }

        public static void setRollingOverride(CraftBee bee, TriState rolling) {
            BeeBridge bridge = bridge(bee);
            bridge.bridge$setRollingOverride(rolling);
            bridge.bridge$setRolling(bridge.bridge$isRolling());
        }

        public static boolean isRolling(CraftBee bee) {
            BeeBridge bridge = bridge(bee);
            return bridge.bridge$getRollingOverride().toBooleanOrElse(bridge.bridge$isRolling());
        }

        public static TriState getRollingOverride(CraftBee bee) {
            return bridge(bee).bridge$getRollingOverride();
        }

        public static void setCropsGrownSincePollination(CraftBee bee, int crops) {
            bridge(bee).bridge$setCropsGrownSincePollination(crops);
        }

        public static int getCropsGrownSincePollination(CraftBee bee) {
            return bridge(bee).bridge$getCropsGrownSincePollination();
        }

        public static void setTicksSincePollination(CraftBee bee, int ticks) {
            bridge(bee).bridge$setTicksSincePollination(ticks);
        }

        public static int getTicksSincePollination(CraftBee bee) {
            return bridge(bee).bridge$getTicksSincePollination();
        }

        private static BeeBridge bridge(CraftBee bee) {
            return (BeeBridge) bee.getHandle();
        }
    }

    public static final class Cats {

        private Cats() {
        }

        public static boolean isLyingDown(CraftCat cat) {
            return handle(cat).isLying();
        }

        public static void setLyingDown(CraftCat cat, boolean lyingDown) {
            handle(cat).setLying(lyingDown);
        }

        public static boolean isHeadUp(CraftCat cat) {
            return ((CatBridge) handle(cat)).bridge$isRelaxStateOne();
        }

        public static void setHeadUp(CraftCat cat, boolean headUp) {
            ((CatBridge) handle(cat)).bridge$setRelaxStateOne(headUp);
        }

        private static Cat handle(CraftCat cat) {
            return cat.getHandle();
        }
    }

    public static final class Chickens {

        private Chickens() {
        }

        public static int getEggLayTime(CraftChicken chicken) {
            return handle(chicken).eggTime;
        }

        public static void setEggLayTime(CraftChicken chicken, int eggLayTime) {
            handle(chicken).eggTime = eggLayTime;
        }

        public static boolean isChickenJockey(CraftChicken chicken) {
            return handle(chicken).isChickenJockey();
        }

        public static void setIsChickenJockey(CraftChicken chicken, boolean chickenJockey) {
            handle(chicken).setChickenJockey(chickenJockey);
        }

        private static Chicken handle(CraftChicken chicken) {
            return chicken.getHandle();
        }
    }

    public static final class Creepers {

        private Creepers() {
        }

        public static boolean isIgnited(CraftCreeper creeper) {
            return creeper.getHandle().isIgnited();
        }

        public static void setIgnited(CraftCreeper creeper, boolean ignited) {
            ((CreeperIgniteBridge) creeper.getHandle()).bridge$setIgnited(ignited);
        }
    }

    public static final class Dolphins {

        private Dolphins() {
        }

        public static int getMoistness(CraftDolphin dolphin) {
            return dolphin.getHandle().getMoistnessLevel();
        }

        public static void setMoistness(CraftDolphin dolphin, int moistness) {
            dolphin.getHandle().setMoisntessLevel(moistness);
        }

        public static void setHasFish(CraftDolphin dolphin, boolean hasFish) {
            dolphin.getHandle().setGotFish(hasFish);
        }

        public static boolean hasFish(CraftDolphin dolphin) {
            return dolphin.getHandle().gotFish();
        }

        public static Location getTreasureLocation(CraftDolphin dolphin) {
            return CraftLocation.toBukkit(dolphin.getHandle().getTreasurePos(), dolphin.getWorld());
        }

        public static void setTreasureLocation(CraftDolphin dolphin, Location location) {
            dolphin.getHandle().setTreasurePos(CraftLocation.toBlockPosition(location));
        }
    }

    public static final class Endermen {

        private Endermen() {
        }

        public static boolean teleportRandomly(CraftEnderman enderman) {
            return ((EnderManBridge) enderman.getHandle()).bridge$teleport();
        }

        public static boolean isScreaming(CraftEnderman enderman) {
            return enderman.getHandle().isCreepy();
        }

        public static void setScreaming(CraftEnderman enderman, boolean screaming) {
            ((EnderManBridge) enderman.getHandle()).bridge$setCreepy(screaming);
        }

        public static boolean hasBeenStaredAt(CraftEnderman enderman) {
            return enderman.getHandle().hasBeenStaredAt();
        }

        public static void setHasBeenStaredAt(CraftEnderman enderman, boolean hasBeenStaredAt) {
            ((EnderManBridge) enderman.getHandle()).bridge$setHasBeenStaredAt(hasBeenStaredAt);
        }
    }

    public static final class Endermites {

        private Endermites() {
        }

        public static int getLifetimeTicks(CraftEndermite mite) {
            return ((EndermiteBridge) mite.getHandle()).bridge$getLife();
        }

        public static void setLifetimeTicks(CraftEndermite mite, int ticks) {
            ((EndermiteBridge) mite.getHandle()).bridge$setLife(ticks);
        }
    }

    public static final class Evokers {

        private Evokers() {
        }

        public static org.bukkit.entity.Sheep getWololoTarget(CraftEvoker evoker) {
            Sheep sheep = ((EvokerBridge) evoker.getHandle()).bridge$getWololoTarget();
            return sheep == null ? null : (org.bukkit.entity.Sheep) ((EntityBridge) sheep).bridge$getBukkitEntity();
        }

        public static void setWololoTarget(CraftEvoker evoker, org.bukkit.entity.Sheep sheep) {
            ((EvokerBridge) evoker.getHandle()).bridge$setWololoTarget(
                sheep == null ? null : ((CraftSheep) sheep).getHandle()
            );
        }
    }

    public static final class Foxes {

        private Foxes() {
        }

        public static boolean isInterested(CraftFox fox) {
            return fox.getHandle().isInterested();
        }

        public static void setInterested(CraftFox fox, boolean interested) {
            fox.getHandle().setIsInterested(interested);
        }

        public static boolean isLeaping(CraftFox fox) {
            return fox.getHandle().isPouncing();
        }

        public static void setLeaping(CraftFox fox, boolean leaping) {
            fox.getHandle().setIsPouncing(leaping);
        }

        public static boolean isDefending(CraftFox fox) {
            return ((FoxBridge) fox.getHandle()).bridge$isDefending();
        }

        public static void setDefending(CraftFox fox, boolean defending) {
            ((FoxBridge) fox.getHandle()).bridge$setDefending(defending);
        }

        public static void setFaceplanted(CraftFox fox, boolean faceplanted) {
            ((FoxBridge) fox.getHandle()).bridge$setFaceplanted(faceplanted);
        }
    }

    public static final class Ghasts {

        private Ghasts() {
        }

        public static int getExplosionPower(CraftGhast ghast) {
            return ghast.getHandle().getExplosionPower();
        }

        public static void setExplosionPower(CraftGhast ghast, int explosionPower) {
            Preconditions.checkArgument(
                explosionPower >= 0 && explosionPower <= 127,
                "The explosion power has to be between 0 and 127"
            );
            ((GhastBridge) ghast.getHandle()).bridge$setExplosionPower(explosionPower);
        }
    }

    public static final class Horses {

        private Horses() {
        }

        public static boolean isEatingGrass(CraftAbstractHorse horse) {
            return horse.getHandle().isEating();
        }

        public static void setEatingGrass(CraftAbstractHorse horse, boolean eating) {
            horse.getHandle().setEating(eating);
        }

        public static boolean isRearing(CraftAbstractHorse horse) {
            return horse.getHandle().isStanding();
        }

        public static void setRearing(CraftAbstractHorse horse, boolean rearing) {
            horse.getHandle().setStanding(rearing);
        }

        public static boolean isEating(CraftAbstractHorse horse) {
            return ((AbstractHorseBridge) horse.getHandle()).bridge$isMouthOpen();
        }

        public static void setEating(CraftAbstractHorse horse, boolean eating) {
            ((AbstractHorseBridge) horse.getHandle()).bridge$setMouthOpen(eating);
        }
    }

    public static final class Llamas {

        private Llamas() {
        }

        public static boolean inCaravan(CraftLlama llama) {
            return llama.getHandle().inCaravan();
        }

        public static void joinCaravan(CraftLlama llama, org.bukkit.entity.Llama other) {
            llama.getHandle().joinCaravan(((CraftLlama) other).getHandle());
        }

        public static void leaveCaravan(CraftLlama llama) {
            llama.getHandle().leaveCaravan();
        }

        public static boolean hasCaravanTail(CraftLlama llama) {
            return llama.getHandle().hasCaravanTail();
        }

        public static org.bukkit.entity.Llama getCaravanHead(CraftLlama llama) {
            Llama head = llama.getHandle().getCaravanHead();
            return head == null ? null : (org.bukkit.entity.Llama) ((EntityBridge) head).bridge$getBukkitEntity();
        }

        public static org.bukkit.entity.Llama getCaravanTail(CraftLlama llama) {
            Llama tail = ((LlamaBridge) llama.getHandle()).bridge$getCaravanTail();
            return tail == null ? null : (org.bukkit.entity.Llama) ((EntityBridge) tail).bridge$getBukkitEntity();
        }
    }

    public static final class Pandas {

        private Pandas() {
        }

        public static void setSneezeTicks(CraftPanda panda, int ticks) {
            panda.getHandle().setSneezeCounter(ticks);
        }

        public static int getSneezeTicks(CraftPanda panda) {
            return panda.getHandle().getSneezeCounter();
        }

        public static void setEatingTicks(CraftPanda panda, int ticks) {
            ((PandaBridge) panda.getHandle()).bridge$setEatCounter(ticks);
        }

        public static int getEatingTicks(CraftPanda panda) {
            return ((PandaBridge) panda.getHandle()).bridge$getEatCounter();
        }

        public static void setUnhappyTicks(CraftPanda panda, int ticks) {
            panda.getHandle().setUnhappyCounter(ticks);
        }

        public static Panda.Gene getCombinedGene(CraftPanda panda) {
            return CraftPanda.fromNms(panda.getHandle().getVariant());
        }
    }

    public static final class Phantoms {

        private Phantoms() {
        }

        public static java.util.UUID getSpawningEntity(CraftPhantom phantom) {
            return ((PhantomBridge) phantom.getHandle()).bridge$getSpawningEntity();
        }

        public static boolean shouldBurnInDay(CraftPhantom phantom) {
            return ((PhantomBridge) phantom.getHandle()).bridge$shouldBurnInDay();
        }

        public static void setShouldBurnInDay(CraftPhantom phantom, boolean shouldBurnInDay) {
            ((PhantomBridge) phantom.getHandle()).bridge$setShouldBurnInDay(shouldBurnInDay);
        }

        public static Location getAnchorLocation(CraftPhantom phantom) {
            PhantomBridge handle = (PhantomBridge) phantom.getHandle();
            return CraftLocation.toBukkit(handle.bridge$getAnchorPoint(), phantom.getWorld());
        }

        public static void setAnchorLocation(CraftPhantom phantom, Location location) {
            Preconditions.checkArgument(location != null, "location cannot be null");
            PhantomBridge handle = (PhantomBridge) phantom.getHandle();
            handle.bridge$setAnchorPoint(CraftLocation.toBlockPosition(location));
        }
    }

    public static final class Piglins {

        private Piglins() {
        }

        public static void setChargingCrossbow(CraftPiglin piglin, boolean chargingCrossbow) {
            piglin.getHandle().setChargingCrossbow(chargingCrossbow);
        }

        public static boolean isChargingCrossbow(CraftPiglin piglin) {
            return ((PiglinBridge) piglin.getHandle()).bridge$isChargingCrossbow();
        }

        public static void setDancing(CraftPiglin piglin, boolean dancing) {
            Piglin handle = piglin.getHandle();
            if (dancing) {
                handle.getBrain().setMemory(MemoryModuleType.DANCING, true);
                handle.getBrain().setMemory(MemoryModuleType.CELEBRATE_LOCATION, handle.getOnPos());
            } else {
                handle.getBrain().eraseMemory(MemoryModuleType.DANCING);
                handle.getBrain().eraseMemory(MemoryModuleType.CELEBRATE_LOCATION);
            }
        }

        public static void setDancing(CraftPiglin piglin, long duration) {
            Piglin handle = piglin.getHandle();
            handle.getBrain().setMemoryWithExpiry(MemoryModuleType.DANCING, true, duration);
            handle.getBrain().setMemoryWithExpiry(MemoryModuleType.CELEBRATE_LOCATION, handle.getOnPos(), duration);
        }

        public static boolean isDancing(CraftPiglin piglin) {
            return piglin.getHandle().isDancing();
        }
    }

    public static final class PolarBears {

        private PolarBears() {
        }

        public static boolean isStanding(CraftPolarBear bear) {
            return bear.getHandle().isStanding();
        }

        public static void setStanding(CraftPolarBear bear, boolean standing) {
            bear.getHandle().setStanding(standing);
        }
    }

    public static final class Rabbits {

        private Rabbits() {
        }

        public static int getMoreCarrotTicks(CraftRabbit rabbit) {
            return ((RabbitBridge) rabbit.getHandle()).bridge$getMoreCarrotTicks();
        }

        public static void setMoreCarrotTicks(CraftRabbit rabbit, int ticks) {
            ((RabbitBridge) rabbit.getHandle()).bridge$setMoreCarrotTicks(ticks);
        }
    }

    public static final class Ravagers {

        private Ravagers() {
        }

        public static int getAttackTicks(CraftRavager ravager) {
            return ravager.getHandle().getAttackTick();
        }

        public static void setAttackTicks(CraftRavager ravager, int ticks) {
            ((RavagerBridge) ravager.getHandle()).bridge$setAttackTick(ticks);
        }

        public static int getStunnedTicks(CraftRavager ravager) {
            return ravager.getHandle().getStunnedTick();
        }

        public static void setStunnedTicks(CraftRavager ravager, int ticks) {
            ((RavagerBridge) ravager.getHandle()).bridge$setStunnedTick(ticks);
        }

        public static int getRoarTicks(CraftRavager ravager) {
            return ravager.getHandle().getRoarTick();
        }

        public static void setRoarTicks(CraftRavager ravager, int ticks) {
            ((RavagerBridge) ravager.getHandle()).bridge$setRoarTick(ticks);
        }
    }

    public static final class SkeletonHorses {

        private SkeletonHorses() {
        }

        public static boolean isTrap(CraftSkeletonHorse horse) {
            return horse.getHandle().isTrap();
        }

        public static void setTrap(CraftSkeletonHorse horse, boolean trap) {
            horse.getHandle().setTrap(trap);
        }
    }

    public static final class Skeletons {

        private Skeletons() {
        }

        public static boolean shouldBurnInDay(CraftAbstractSkeleton skeleton) {
            return ((AbstractSkeletonBridge) skeleton.getHandle()).bridge$shouldBurnInDay();
        }

        public static void setShouldBurnInDay(CraftAbstractSkeleton skeleton, boolean shouldBurnInDay) {
            ((AbstractSkeletonBridge) skeleton.getHandle()).bridge$setShouldBurnInDay(shouldBurnInDay);
        }

        public static void rangedAttack(CraftAbstractSkeleton skeleton, LivingEntity target, float charge) {
            AbstractSkeleton handle = (AbstractSkeleton) skeleton.getHandle();
            handle.performRangedAttack(((CraftLivingEntity) target).getHandle(), charge);
        }

        public static void setChargingAttack(CraftAbstractSkeleton skeleton, boolean charging) {
            skeleton.getHandle().setAggressive(charging);
        }

        public static int inPowderedSnowTime(CraftSkeleton skeleton) {
            return ((SkeletonBridge) skeleton.getHandle()).bridge$getInPowderSnowTime();
        }
    }

    public static final class Slimes {

        private Slimes() {
        }

        public static boolean canWander(CraftSlime slime) {
            return ((SlimeBridge) slime.getHandle()).bridge$canWander();
        }

        public static void setWander(CraftSlime slime, boolean canWander) {
            ((SlimeBridge) slime.getHandle()).bridge$setWander(canWander);
        }
    }

    public static final class Tadpoles {

        private Tadpoles() {
        }

        public static boolean getAgeLock(CraftTadpole tadpole) {
            return ((TadpoleBridge) tadpole.getHandle()).bridge$getAgeLock();
        }

        public static void setAgeLock(CraftTadpole tadpole, boolean ageLocked) {
            ((TadpoleBridge) tadpole.getHandle()).bridge$setAgeLock(ageLocked);
        }
    }

    public static final class TameableAnimals {

        private TameableAnimals() {
        }

        public static UUID getOwnerUniqueId(CraftTameableAnimal animal) {
            return animal.getOwnerUUID();
        }
    }

    public static final class Turtles {

        private Turtles() {
        }

        public static Location getHome(CraftTurtle turtle) {
            TurtleBridge handle = (TurtleBridge) turtle.getHandle();
            return CraftLocation.toBukkit(handle.bridge$getHomePos(), turtle.getWorld());
        }

        public static void setHome(CraftTurtle turtle, Location location) {
            turtle.getHandle().setHomePos(CraftLocation.toBlockPosition(location));
        }

        public static boolean isGoingHome(CraftTurtle turtle) {
            return ((TurtleBridge) turtle.getHandle()).bridge$isGoingHome();
        }

        public static boolean isDigging(CraftTurtle turtle) {
            return turtle.isLayingEgg();
        }

        public static void setHasEgg(CraftTurtle turtle, boolean hasEgg) {
            ((TurtleBridge) turtle.getHandle()).bridge$setHasEgg(hasEgg);
        }
    }

    public static final class Vexes {

        private Vexes() {
        }

        public static org.bukkit.entity.Mob getSummoner(CraftVex vex) {
            Mob owner = vex.getHandle().getOwner();
            return owner == null ? null : (org.bukkit.entity.Mob) ((EntityBridge) owner).bridge$getBukkitEntity();
        }

        public static void setSummoner(CraftVex vex, org.bukkit.entity.Mob summoner) {
            vex.getHandle().setOwner(summoner == null ? null : ((CraftMob) summoner).getHandle());
        }

        public static boolean hasLimitedLifetime(CraftVex vex) {
            return ((VexBridge) vex.getHandle()).bridge$hasLimitedLife();
        }

        public static void setLimitedLifetime(CraftVex vex, boolean hasLimitedLifetime) {
            ((VexBridge) vex.getHandle()).bridge$setHasLimitedLife(hasLimitedLifetime);
        }

        public static int getLimitedLifetimeTicks(CraftVex vex) {
            return ((VexBridge) vex.getHandle()).bridge$getLimitedLifeTicks();
        }

        public static void setLimitedLifetimeTicks(CraftVex vex, int ticks) {
            ((VexBridge) vex.getHandle()).bridge$setLimitedLifeTicks(ticks);
        }
    }

    public static final class WanderingTraders {

        private WanderingTraders() {
        }

        public static boolean canDrinkPotion(CraftWanderingTrader trader) {
            return ((WanderingTraderBridge) trader.getHandle()).bridge$canDrinkPotion();
        }

        public static void setCanDrinkPotion(CraftWanderingTrader trader, boolean canDrinkPotion) {
            ((WanderingTraderBridge) trader.getHandle()).bridge$setCanDrinkPotion(canDrinkPotion);
        }

        public static boolean canDrinkMilk(CraftWanderingTrader trader) {
            return ((WanderingTraderBridge) trader.getHandle()).bridge$canDrinkMilk();
        }

        public static void setCanDrinkMilk(CraftWanderingTrader trader, boolean canDrinkMilk) {
            ((WanderingTraderBridge) trader.getHandle()).bridge$setCanDrinkMilk(canDrinkMilk);
        }

        public static Location getWanderingTowards(CraftWanderingTrader trader) {
            BlockPos pos = ((WanderingTraderBridge) trader.getHandle()).bridge$getWanderTarget();
            return pos == null ? null : CraftLocation.toBukkit(pos, trader.getWorld());
        }

        public static void setWanderingTowards(CraftWanderingTrader trader, Location location) {
            trader.getHandle().setWanderTarget(location == null ? null : CraftLocation.toBlockPosition(location));
        }
    }

    public static final class Wardens {

        private Wardens() {
        }

        public static int getHighestAnger(CraftWarden warden) {
            return warden.getHandle().getAngerManagement().getActiveAnger(null);
        }
    }

    public static final class Witches {

        private Witches() {
        }

        public static org.bukkit.inventory.ItemStack getDrinkingPotion(CraftWitch witch) {
            return CraftItemStack.asCraftMirror(witch.getHandle().getMainHandItem());
        }

        public static int getPotionUseTimeLeft(CraftWitch witch) {
            return ((WitchBridge) witch.getHandle()).bridge$getUsingTime();
        }

        public static void setPotionUseTimeLeft(CraftWitch witch, int ticks) {
            ((WitchBridge) witch.getHandle()).bridge$setUsingTime(ticks);
        }

        public static void setDrinkingPotion(CraftWitch witch, org.bukkit.inventory.ItemStack potion) {
            Preconditions.checkArgument(
                potion == null || potion.getType().isEmpty() || potion.getType() == Material.POTION,
                "must be potion, air, or null"
            );
            Witch handle = witch.getHandle();
            ItemStack nms = potion == null ? ItemStack.EMPTY : CraftItemStack.asNMSCopy(potion);
            handle.setItemSlot(EquipmentSlot.MAINHAND, nms);
            WitchBridge bridge = (WitchBridge) handle;
            bridge.bridge$setUsingTime(handle.getMainHandItem().getUseDuration(handle));
            handle.setUsingItem(true);
            if (!handle.isSilent()) {
                handle.level().playSound(
                    null,
                    handle.getX(),
                    handle.getY(),
                    handle.getZ(),
                    SoundEvents.WITCH_DRINK,
                    handle.getSoundSource(),
                    1.0F,
                    0.8F + handle.getRandom().nextFloat() * 0.4F
                );
            }
            bridge.bridge$applyDrinkModifiers();
        }
    }

    public static final class Withers {

        private Withers() {
        }

        public static boolean isCharged(CraftWither wither) {
            return wither.getHandle().isPowered();
        }

        public static int getInvulnerableTicks(CraftWither wither) {
            return wither.getHandle().getInvulnerableTicks();
        }

        public static void setInvulnerableTicks(CraftWither wither, int ticks) {
            wither.getHandle().setInvulnerableTicks(ticks);
        }

        public static void enterInvulnerabilityPhase(CraftWither wither) {
            wither.getHandle().makeInvulnerable();
        }

        public static boolean canTravelThroughPortals(CraftWither wither) {
            return ((WitherBossBridge) wither.getHandle()).bridge$canTravelThroughPortals();
        }

        public static void setCanTravelThroughPortals(CraftWither wither, boolean canPortal) {
            ((WitherBossBridge) wither.getHandle()).bridge$setCanTravelThroughPortals(canPortal);
        }
    }

    public static final class ZombieVillagers {

        private ZombieVillagers() {
        }

        public static void setConversionTime(CraftVillagerZombie zombie, int time, boolean broadcastEntityEvent) {
            ZombieVillager handle = zombie.getHandle();
            if (time < 0) {
                handle.villagerConversionTime = -1;
                handle.getEntityData().set(ZombieVillager.DATA_CONVERTING_ID, false);
                handle.conversionStarter = null;
                ((LivingEntityBridge) handle).bridge$pushEffectCause(EntityPotionEffectEvent.Cause.CONVERSION);
                handle.removeEffect(MobEffects.DAMAGE_BOOST);
                return;
            }
            ((ZombieVillagerBridge) handle).bridge$startConverting(null, time, broadcastEntityEvent);
        }
    }

    public static final class Zombies {

        private Zombies() {
        }

        public static boolean isDrowning(CraftZombie zombie) {
            return zombie.isConverting();
        }

        public static void startDrowning(CraftZombie zombie, int drownedConversionTime) {
            zombie.setConversionTime(drownedConversionTime);
        }

        public static void stopDrowning(CraftZombie zombie) {
            zombie.setConversionTime(-1);
        }

        public static boolean shouldBurnInDay(CraftZombie zombie) {
            return ((ZombieBridge) zombie.getHandle()).bridge$isSunSensitive();
        }

        public static void setShouldBurnInDay(CraftZombie zombie, boolean shouldBurnInDay) {
            ((ZombieBridge) zombie.getHandle()).bridge$setShouldBurnInDay(shouldBurnInDay);
        }

        public static boolean isArmsRaised(CraftZombie zombie) {
            return zombie.getHandle().isAggressive();
        }

        public static void setArmsRaised(CraftZombie zombie, boolean raised) {
            zombie.getHandle().setAggressive(raised);
        }

        public static boolean supportsBreakingDoors(CraftZombie zombie) {
            return zombie.getHandle().canBreakDoors();
        }
    }
}
