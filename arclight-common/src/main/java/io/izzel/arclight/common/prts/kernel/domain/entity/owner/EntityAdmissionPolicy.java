/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.SnowGolem;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/** Capability-tiered runtime entity admission policy. Classifies every entity class once via
 * ClassValue into a production execution tier or an explicit COMPAT host category so modded
 * entities, players, and complex multi-part bosses are accounted explicitly rather than silently
 * dropped or speculatively run on workers. */
public final class EntityAdmissionPolicy {

    /** Diagnostic tier switches; production defaults remain gated by the owner-phase master flags. */
    public static final String TIER1_PROPERTY = "arclight.prts.entityTier1";
    public static final String TIER2_PROPERTY = "arclight.prts.entityTier2";
    public static final String TIER3_PROPERTY = "arclight.prts.entityTier3";
    /** Comma-separated class-name prefixes or exact class names of explicitly trusted mod entities. */
    public static final String MOD_WHITELIST_PROPERTY = "arclight.prts.entityModWhitelist";

    /** Execution tier or explicit COMPAT host bucket for one entity class. */
    public enum Tier {
        TIER1_PASSIVE_BRAIN,
        TIER2_COMBAT_MOB,
        TIER3_NON_MOB_ENTITY,
        COMPAT_PLAYER,
        COMPAT_BOSS,
        COMPAT_MODDED,
        COMPAT_OTHER;

        public boolean isCompat() {
            return this == COMPAT_PLAYER || this == COMPAT_BOSS
                || this == COMPAT_MODDED || this == COMPAT_OTHER;
        }
    }

    /** Snapshot of explicit COMPAT accounting counters across entity ticks. */
    public record CompatCounts(long player, long boss, long modded, long other) {
        public long total() {
            return player + boss + modded + other;
        }
    }

    private static final LongAdder COMPAT_PLAYER = new LongAdder();
    private static final LongAdder COMPAT_BOSS = new LongAdder();
    private static final LongAdder COMPAT_MODDED = new LongAdder();
    private static final LongAdder COMPAT_OTHER = new LongAdder();

    private static final Set<String> MOD_WHITELIST = ConcurrentHashMap.newKeySet();
    private static volatile Boolean tier1Override;
    private static volatile Boolean tier2Override;
    private static volatile Boolean tier3Override;

    static {
        loadWhitelistFromProperty(System.getProperty(MOD_WHITELIST_PROPERTY, ""));
    }

    private static final ClassValue<Tier> TIER_CACHE = new ClassValue<>() {
        @Override
        protected Tier computeValue(Class<?> type) {
            return computeTier(type);
        }
    };

    private EntityAdmissionPolicy() {
    }

    /** Classifies an entity instance into its capability tier or explicit COMPAT bucket. */
    public static Tier classify(Entity entity) {
        if (entity == null) {
            return Tier.COMPAT_OTHER;
        }
        return classifyClass(entity.getClass());
    }

    /** Classifies an entity class using the lock-free ClassValue cache. */
    public static Tier classifyClass(Class<?> type) {
        if (type == null || !Entity.class.isAssignableFrom(type)) {
            return Tier.COMPAT_OTHER;
        }
        Tier cached = TIER_CACHE.get(type);
        if (cached == Tier.COMPAT_MODDED && isWhitelistedModClass(type.getName())) {
            return Mob.class.isAssignableFrom(type)
                ? (isCombatMobClass(type) ? Tier.TIER2_COMBAT_MOB : Tier.TIER1_PASSIVE_BRAIN)
                : Tier.TIER3_NON_MOB_ENTITY;
        }
        return cached;
    }

    /** Whether Tier 1 (passive and brain mobs) is enabled when the owner phase is active. */
    public static boolean tier1Enabled() {
        Boolean override = tier1Override;
        if (override != null) {
            return override;
        }
        return parseDefaultTrue(TIER1_PROPERTY);
    }

    /** Whether Tier 2 (hostile and combat mobs) is enabled when the owner phase is active. */
    public static boolean tier2Enabled() {
        Boolean override = tier2Override;
        if (override != null) {
            return override;
        }
        return parseDefaultTrue(TIER2_PROPERTY);
    }

    /** Whether Tier 3 (non-mob entities and vehicle groups) is enabled when the owner phase is active. */
    public static boolean tier3Enabled() {
        Boolean override = tier3Override;
        if (override != null) {
            return override;
        }
        return parseDefaultTrue(TIER3_PROPERTY);
    }

    /** Whether the given tier is currently admitted into parallel owner execution. */
    public static boolean tierAdmitted(Tier tier) {
        return switch (tier) {
            case TIER1_PASSIVE_BRAIN -> tier1Enabled();
            case TIER2_COMBAT_MOB -> tier2Enabled();
            case TIER3_NON_MOB_ENTITY -> tier3Enabled();
            case COMPAT_PLAYER, COMPAT_BOSS, COMPAT_MODDED, COMPAT_OTHER -> false;
        };
    }

    /** Single admission predicate shared by selection, declaration, and worker body checks. */
    public static boolean admits(Entity entity) {
        if (entity == null) {
            return false;
        }
        if (entity instanceof Villager) {
            return true;
        }
        return tierAdmitted(classify(entity));
    }

    /** Records one explicit COMPAT entity kept on the host path so totals remain conserved. */
    public static void noteCompat(Tier tier) {
        switch (tier) {
            case COMPAT_PLAYER -> COMPAT_PLAYER.increment();
            case COMPAT_BOSS -> COMPAT_BOSS.increment();
            case COMPAT_MODDED -> COMPAT_MODDED.increment();
            default -> COMPAT_OTHER.increment();
        }
    }

    /** Returns the accumulated explicit COMPAT counts. */
    public static CompatCounts compatCounts() {
        return new CompatCounts(COMPAT_PLAYER.sum(), COMPAT_BOSS.sum(),
            COMPAT_MODDED.sum(), COMPAT_OTHER.sum());
    }

    /** Resets COMPAT counters (used by tests and measurement windows). */
    public static void resetCompatCounts() {
        COMPAT_PLAYER.reset();
        COMPAT_BOSS.reset();
        COMPAT_MODDED.reset();
        COMPAT_OTHER.reset();
    }

    /** Registers a trusted third-party entity class name or package prefix (ending with '.'). */
    public static void allowModEntity(String classOrPrefix) {
        if (classOrPrefix != null) {
            String trimmed = classOrPrefix.trim();
            if (!trimmed.isEmpty()) {
                MOD_WHITELIST.add(trimmed);
            }
        }
    }

    /** Replaces the trusted mod-entity whitelist entries. */
    public static void setModWhitelist(Set<String> entries) {
        MOD_WHITELIST.clear();
        if (entries != null) {
            for (String entry : entries) {
                allowModEntity(entry);
            }
        }
    }

    /** Returns an unmodifiable view of currently whitelisted mod-entity patterns. */
    public static Set<String> modWhitelist() {
        return Collections.unmodifiableSet(MOD_WHITELIST);
    }

    static void setTierOverridesForTest(Boolean t1, Boolean t2, Boolean t3) {
        tier1Override = t1;
        tier2Override = t2;
        tier3Override = t3;
    }

    static void resetTestState() {
        tier1Override = null;
        tier2Override = null;
        tier3Override = null;
        MOD_WHITELIST.clear();
        loadWhitelistFromProperty(System.getProperty(MOD_WHITELIST_PROPERTY, ""));
        resetCompatCounts();
    }

    private static void loadWhitelistFromProperty(String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        for (String part : raw.split(",")) {
            allowModEntity(part);
        }
    }

    private static boolean isWhitelistedModClass(String className) {
        if (MOD_WHITELIST.isEmpty() || className == null) {
            return false;
        }
        if (MOD_WHITELIST.contains(className)) {
            return true;
        }
        for (String pattern : MOD_WHITELIST) {
            if (pattern.endsWith(".") && className.startsWith(pattern)) {
                return true;
            }
        }
        return false;
    }

    private static boolean parseDefaultTrue(String property) {
        String raw = System.getProperty(property);
        return raw == null || raw.isBlank() || Boolean.parseBoolean(raw);
    }

    private static Tier computeTier(Class<?> type) {
        if (Player.class.isAssignableFrom(type)) {
            return Tier.COMPAT_PLAYER;
        }
        String name = type.getName();
        if (!name.startsWith("net.minecraft.")) {
            return Tier.COMPAT_MODDED;
        }
        if (isBossClass(type)) {
            return Tier.COMPAT_BOSS;
        }
        if (Mob.class.isAssignableFrom(type)) {
            if (Villager.class.isAssignableFrom(type)) {
                return Tier.TIER1_PASSIVE_BRAIN;
            }
            return isCombatMobClass(type) ? Tier.TIER2_COMBAT_MOB : Tier.TIER1_PASSIVE_BRAIN;
        }
        if (isAdmissibleNonMob(type)) {
            return Tier.TIER3_NON_MOB_ENTITY;
        }
        return Tier.COMPAT_OTHER;
    }

    private static boolean isBossClass(Class<?> type) {
        return EnderDragon.class.isAssignableFrom(type)
            || WitherBoss.class.isAssignableFrom(type)
            || Warden.class.isAssignableFrom(type)
            || "net.minecraft.world.entity.boss.EnderDragonPart".equals(type.getName());
    }

    private static boolean isCombatMobClass(Class<?> type) {
        return Enemy.class.isAssignableFrom(type)
            || NeutralMob.class.isAssignableFrom(type)
            || Raider.class.isAssignableFrom(type)
            || IronGolem.class.isAssignableFrom(type)
            || SnowGolem.class.isAssignableFrom(type)
            || AbstractPiglin.class.isAssignableFrom(type)
            || Hoglin.class.isAssignableFrom(type)
            || Goat.class.isAssignableFrom(type)
            || (!Animal.class.isAssignableFrom(type) && type.getName().contains(".monster."));
    }

    private static boolean isAdmissibleNonMob(Class<?> type) {
        return ItemEntity.class.isAssignableFrom(type)
            || ExperienceOrb.class.isAssignableFrom(type)
            || Projectile.class.isAssignableFrom(type)
            || Boat.class.isAssignableFrom(type)
            || AbstractMinecart.class.isAssignableFrom(type)
            || FallingBlockEntity.class.isAssignableFrom(type)
            || AreaEffectCloud.class.isAssignableFrom(type)
            || PrimedTnt.class.isAssignableFrom(type)
            || ArmorStand.class.isAssignableFrom(type);
    }
}
