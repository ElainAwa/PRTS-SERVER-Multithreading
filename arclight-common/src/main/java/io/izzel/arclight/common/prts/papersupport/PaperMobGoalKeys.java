/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.destroystokyo.paper.entity.RangedEntity;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ambient.AmbientCreature;
import net.minecraft.world.entity.animal.AbstractFish;
import net.minecraft.world.entity.animal.AbstractGolem;
import net.minecraft.world.entity.animal.AbstractSchoolingFish;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Pufferfish;
import net.minecraft.world.entity.animal.ShoulderRidingEntity;
import net.minecraft.world.entity.animal.SnowGolem;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.animal.camel.Camel;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.AbstractIllager;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.PatrollingMonster;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.monster.SpellcasterIllager;
import net.minecraft.world.entity.monster.ZombifiedPiglin;
import net.minecraft.world.entity.monster.breeze.Breeze;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.AbstractSkeleton;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Ambient;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Bat;
import org.bukkit.entity.Bee;
import org.bukkit.entity.Blaze;
import org.bukkit.entity.Cat;
import org.bukkit.entity.CaveSpider;
import org.bukkit.entity.ChestedHorse;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Cod;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Creature;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Dolphin;
import org.bukkit.entity.Donkey;
import org.bukkit.entity.Drowned;
import org.bukkit.entity.ElderGuardian;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Endermite;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.Fish;
import org.bukkit.entity.Flying;
import org.bukkit.entity.Fox;
import org.bukkit.entity.Ghast;
import org.bukkit.entity.Giant;
import org.bukkit.entity.Golem;
import org.bukkit.entity.Guardian;
import org.bukkit.entity.Hoglin;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Husk;
import org.bukkit.entity.Illager;
import org.bukkit.entity.Illusioner;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.Llama;
import org.bukkit.entity.MagmaCube;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Mule;
import org.bukkit.entity.MushroomCow;
import org.bukkit.entity.Ocelot;
import org.bukkit.entity.Panda;
import org.bukkit.entity.Parrot;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.Pig;
import org.bukkit.entity.PigZombie;
import org.bukkit.entity.Piglin;
import org.bukkit.entity.PiglinAbstract;
import org.bukkit.entity.PiglinBrute;
import org.bukkit.entity.Pillager;
import org.bukkit.entity.PolarBear;
import org.bukkit.entity.PufferFish;
import org.bukkit.entity.Rabbit;
import org.bukkit.entity.Raider;
import org.bukkit.entity.Ravager;
import org.bukkit.entity.Salmon;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.Silverfish;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.SkeletonHorse;
import org.bukkit.entity.Slime;
import org.bukkit.entity.Snowman;
import org.bukkit.entity.Spellcaster;
import org.bukkit.entity.Spider;
import org.bukkit.entity.Squid;
import org.bukkit.entity.Stray;
import org.bukkit.entity.Strider;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.TraderLlama;
import org.bukkit.entity.TropicalFish;
import org.bukkit.entity.Turtle;
import org.bukkit.entity.Vex;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Vindicator;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.entity.WaterMob;
import org.bukkit.entity.Witch;
import org.bukkit.entity.Wither;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.entity.Wolf;
import org.bukkit.entity.Zoglin;
import org.bukkit.entity.Zombie;
import org.bukkit.entity.ZombieHorse;
import org.bukkit.entity.ZombieVillager;

import java.lang.reflect.Constructor;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class PaperMobGoalKeys {

    private static final Map<Class<? extends Goal>, Class<? extends Mob>> ENTITY_CLASS_CACHE =
        new ConcurrentHashMap<>();
    private static final Map<Class<? extends net.minecraft.world.entity.Mob>, Class<? extends Mob>> BUKKIT_MAP =
        new HashMap<>();
    private static final Set<String> IGNORED = new HashSet<>();

    static {
        IGNORED.add("goal_selector_1");
        IGNORED.add("goal_selector_2");
        IGNORED.add("selector_1");
        IGNORED.add("selector_2");
        IGNORED.add("wrapped");

        BUKKIT_MAP.put(net.minecraft.world.entity.Mob.class, Mob.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.AgeableMob.class, Ageable.class);
        BUKKIT_MAP.put(AmbientCreature.class, Ambient.class);
        BUKKIT_MAP.put(Animal.class, Animals.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.ambient.Bat.class, Bat.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Bee.class, Bee.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Blaze.class, Blaze.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Cat.class, Cat.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.CaveSpider.class, CaveSpider.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Chicken.class, Chicken.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Cod.class, Cod.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Cow.class, Cow.class);
        BUKKIT_MAP.put(PathfinderMob.class, Creature.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Creeper.class, Creeper.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Dolphin.class, Dolphin.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Drowned.class, Drowned.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.boss.enderdragon.EnderDragon.class, EnderDragon.class);
        BUKKIT_MAP.put(EnderMan.class, Enderman.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Endermite.class, Endermite.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Evoker.class, Evoker.class);
        BUKKIT_MAP.put(AbstractFish.class, Fish.class);
        BUKKIT_MAP.put(AbstractSchoolingFish.class, io.papermc.paper.entity.SchoolableFish.class);
        BUKKIT_MAP.put(FlyingMob.class, Flying.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Fox.class, Fox.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Ghast.class, Ghast.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Giant.class, Giant.class);
        BUKKIT_MAP.put(AbstractGolem.class, Golem.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Guardian.class, Guardian.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.ElderGuardian.class, ElderGuardian.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.horse.Horse.class, Horse.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.horse.AbstractHorse.class, AbstractHorse.class);
        BUKKIT_MAP.put(AbstractChestedHorse.class, ChestedHorse.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.horse.Donkey.class, Donkey.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.horse.Mule.class, Mule.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.horse.SkeletonHorse.class, SkeletonHorse.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.horse.ZombieHorse.class, ZombieHorse.class);
        BUKKIT_MAP.put(Camel.class, org.bukkit.entity.Camel.class);
        BUKKIT_MAP.put(AbstractIllager.class, Illager.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Illusioner.class, Illusioner.class);
        BUKKIT_MAP.put(SpellcasterIllager.class, Spellcaster.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.IronGolem.class, IronGolem.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.horse.Llama.class, Llama.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.horse.TraderLlama.class, TraderLlama.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.MagmaCube.class, MagmaCube.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Monster.class, Monster.class);
        BUKKIT_MAP.put(PatrollingMonster.class, Raider.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.MushroomCow.class, MushroomCow.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Ocelot.class, Ocelot.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Panda.class, Panda.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Parrot.class, Parrot.class);
        BUKKIT_MAP.put(ShoulderRidingEntity.class, Parrot.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Phantom.class, Phantom.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Pig.class, Pig.class);
        BUKKIT_MAP.put(ZombifiedPiglin.class, PigZombie.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Pillager.class, Pillager.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.PolarBear.class, PolarBear.class);
        BUKKIT_MAP.put(Pufferfish.class, PufferFish.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Rabbit.class, Rabbit.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.raid.Raider.class, Raider.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Ravager.class, Ravager.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Salmon.class, Salmon.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Sheep.class, Sheep.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Shulker.class, Shulker.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Silverfish.class, Silverfish.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Skeleton.class, Skeleton.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.AbstractSkeleton.class, AbstractSkeleton.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Stray.class, Stray.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.WitherSkeleton.class, WitherSkeleton.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Slime.class, Slime.class);
        BUKKIT_MAP.put(SnowGolem.class, Snowman.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Spider.class, Spider.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Squid.class, Squid.class);
        BUKKIT_MAP.put(TamableAnimal.class, Tameable.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.TropicalFish.class, TropicalFish.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Turtle.class, Turtle.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Vex.class, Vex.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.npc.Villager.class, Villager.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.npc.AbstractVillager.class, AbstractVillager.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.npc.WanderingTrader.class, WanderingTrader.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Vindicator.class, Vindicator.class);
        BUKKIT_MAP.put(WaterAnimal.class, WaterMob.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Witch.class, Witch.class);
        BUKKIT_MAP.put(WitherBoss.class, Wither.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.Wolf.class, Wolf.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Zombie.class, Zombie.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Husk.class, Husk.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.ZombieVillager.class, ZombieVillager.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.hoglin.Hoglin.class, Hoglin.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.piglin.Piglin.class, Piglin.class);
        BUKKIT_MAP.put(AbstractPiglin.class, PiglinAbstract.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.piglin.PiglinBrute.class, PiglinBrute.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Strider.class, Strider.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Zoglin.class, Zoglin.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.GlowSquid.class, org.bukkit.entity.GlowSquid.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.axolotl.Axolotl.class, org.bukkit.entity.Axolotl.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.goat.Goat.class, org.bukkit.entity.Goat.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.frog.Frog.class, org.bukkit.entity.Frog.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.frog.Tadpole.class, org.bukkit.entity.Tadpole.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.warden.Warden.class, org.bukkit.entity.Warden.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.allay.Allay.class, org.bukkit.entity.Allay.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.sniffer.Sniffer.class, org.bukkit.entity.Sniffer.class);
        BUKKIT_MAP.put(Breeze.class, org.bukkit.entity.Breeze.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.animal.armadillo.Armadillo.class, org.bukkit.entity.Armadillo.class);
        BUKKIT_MAP.put(net.minecraft.world.entity.monster.Bogged.class, org.bukkit.entity.Bogged.class);
    }

    private PaperMobGoalKeys() {
    }

    static boolean hasType(Goal goal, GoalType type) {
        if (type == GoalType.UNKNOWN_BEHAVIOR) {
            return goal.getFlags().isEmpty();
        }
        Goal.Flag flag = paperToVanilla(type);
        return flag != null && goal.getFlags().contains(flag);
    }

    static EnumSet<GoalType> vanillaToPaper(Goal goal) {
        EnumSet<GoalType> types = EnumSet.noneOf(GoalType.class);
        for (GoalType type : GoalType.values()) {
            if (hasType(goal, type)) {
                types.add(type);
            }
        }
        return types;
    }

    static EnumSet<Goal.Flag> paperToVanilla(EnumSet<GoalType> types) {
        EnumSet<Goal.Flag> flags = EnumSet.noneOf(Goal.Flag.class);
        for (GoalType type : types) {
            Goal.Flag flag = paperToVanilla(type);
            if (flag != null) {
                flags.add(flag);
            }
        }
        return flags;
    }

    static Goal.Flag paperToVanilla(GoalType type) {
        return switch (type) {
            case MOVE -> Goal.Flag.MOVE;
            case LOOK -> Goal.Flag.LOOK;
            case JUMP -> Goal.Flag.JUMP;
            case TARGET -> Goal.Flag.TARGET;
            // 1.21.1 goal flags have no unknown-behavior value; empty flags stand in for that type.
            case UNKNOWN_BEHAVIOR -> null;
        };
    }

    static <T extends Mob> GoalKey<T> keyOf(Class<? extends Goal> goalClass) {
        String name = usableName(goalClass);
        if (IGNORED.contains(name)) {
            @SuppressWarnings("unchecked")
            GoalKey<T> ignored = (GoalKey<T>) GoalKey.of(Mob.class, NamespacedKey.minecraft(name));
            return ignored;
        }
        return GoalKey.of(entityClass(goalClass), NamespacedKey.minecraft(name));
    }

    private static String usableName(Class<?> clazz) {
        String name = clazz.getName();
        name = name.substring(name.lastIndexOf('.') + 1);
        boolean anonymous = false;
        if (name.contains("$")) {
            String cut = name.substring(name.indexOf('$') + 1);
            if (cut.length() <= 2) {
                name = name.replace("Entity", "");
                name = name.replace("$", "_");
                anonymous = true;
            } else {
                name = cut;
            }
        }
        name = name.replace("PathfinderGoal", "");
        name = name.replace("TargetGoal", "");
        name = name.replace("Goal", "");
        StringBuilder builder = new StringBuilder();
        for (char character : name.toCharArray()) {
            if (character >= 'A' && character <= 'Z') {
                builder.append('_');
                builder.append(Character.toLowerCase(character));
            } else {
                builder.append(character);
            }
        }
        name = builder.toString();
        if (name.startsWith("_")) {
            name = name.substring(1);
        }
        if (anonymous && "abstract_skeleton_1".equals(name)) {
            return "abstract_skeleton_melee";
        }
        return name;
    }

    @SuppressWarnings("unchecked")
    private static <T extends Mob> Class<T> entityClass(Class<? extends Goal> goalClass) {
        return (Class<T>) ENTITY_CLASS_CACHE.computeIfAbsent(goalClass, key -> {
            for (Constructor<?> constructor : key.getDeclaredConstructors()) {
                for (Class<?> parameter : constructor.getParameterTypes()) {
                    if (net.minecraft.world.entity.Mob.class.isAssignableFrom(parameter)) {
                        return toBukkitClass((Class<? extends net.minecraft.world.entity.Mob>) parameter);
                    }
                    if (RangedAttackMob.class.isAssignableFrom(parameter)) {
                        return RangedEntity.class;
                    }
                }
            }
            throw new IllegalArgumentException("Can't figure out applicable entity for mob goal " + goalClass);
        });
    }

    private static Class<? extends Mob> toBukkitClass(Class<? extends net.minecraft.world.entity.Mob> nmsClass) {
        Class<? extends Mob> bukkitClass = BUKKIT_MAP.get(nmsClass);
        if (bukkitClass == null) {
            throw new IllegalArgumentException("Can't figure out applicable bukkit entity for nms entity " + nmsClass);
        }
        return bukkitClass;
    }
}
