/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.RuntimeClassSafetyAnalyzer;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.PanicGoal;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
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
import org.bukkit.configuration.file.YamlConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/** Capability-tiered entity admission policy with O(1) ClassValue classification, third-party AI
 * detection, operator whitelist/blacklist, and per-class runtime failure quarantine. */
public final class EntityAdmissionPolicy {

    private static final Logger LOGGER = LoggerFactory.getLogger(EntityAdmissionPolicy.class);

    public static final String TIER1_PROPERTY = "arclight.prts.entityTier1";
    public static final String TIER2_PROPERTY = "arclight.prts.entityTier2";
    public static final String TIER3_PROPERTY = "arclight.prts.entityTier3";
    public static final String MOD_WHITELIST_PROPERTY = "arclight.prts.entityModWhitelist";
    public static final String MOD_BLACKLIST_PROPERTY = "arclight.prts.entityModBlacklist";
    public static final String MOD_GOAL_COMPAT_PROPERTY = "arclight.prts.entityModGoalCompat";
    public static final Path DEFAULT_KERNEL_YAML = Paths.get("prts-config", "kernel.yml");

    /** Duck-typed GoalSelector hook for O(1) detection of third-party Goal registrations. */
    public interface ForeignGoalAccess {
        boolean prts$hasUntrustedForeignGoal();
    }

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
    private static final Set<String> MOD_BLACKLIST = ConcurrentHashMap.newKeySet();
    private static final java.util.concurrent.atomic.AtomicInteger AI_POLICY_VERSION =
        new java.util.concurrent.atomic.AtomicInteger(1);
    private static final class FaultStreak {
        long windowStartTick = Long.MIN_VALUE;
        int count;
    }

    private static final ConcurrentHashMap<Class<?>, String> QUARANTINED_MOD_CLASSES =
        new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, FaultStreak> NON_SEVERE_FAULT_STREAKS =
        new ConcurrentHashMap<>();
    private static volatile java.util.function.BiConsumer<Class<?>, Throwable> quarantineListener;
    private static volatile Boolean tier1Override;
    private static volatile Boolean tier2Override;
    private static volatile Boolean tier3Override;
    private static volatile Boolean modGoalCompatOverride;
    private static volatile Boolean yamlModGoalCompat;

    static {
        loadPatternSet(MOD_WHITELIST, System.getProperty(MOD_WHITELIST_PROPERTY, ""));
        loadPatternSet(MOD_BLACKLIST, System.getProperty(MOD_BLACKLIST_PROPERTY, ""));
        reloadFromKernelYaml(DEFAULT_KERNEL_YAML);
        KernelModule.registerPolicyRefreshHook(() -> reloadFromKernelYaml(DEFAULT_KERNEL_YAML));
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
        Tier tier = classifyClass(entity.getClass());
        if (!tier.isCompat() && modGoalCompatEnabled() && hasUntrustedForeignAi(entity)) {
            return Tier.COMPAT_MODDED;
        }
        return tier;
    }

    /** Classifies an entity class using the lock-free ClassValue cache plus dynamic lists. */
    public static Tier classifyClass(Class<?> type) {
        if (type == null || !Entity.class.isAssignableFrom(type)) {
            return Tier.COMPAT_OTHER;
        }
        Tier cached = TIER_CACHE.get(type);
        if (cached == Tier.COMPAT_PLAYER) {
            return cached;
        }
        if (QUARANTINED_MOD_CLASSES.containsKey(type) || matchesPattern(MOD_BLACKLIST, type.getName())) {
            return Tier.COMPAT_MODDED;
        }
        if (cached == Tier.COMPAT_MODDED && matchesPattern(MOD_WHITELIST, type.getName())) {
            return Mob.class.isAssignableFrom(type)
                ? (isCombatMobClass(type) ? Tier.TIER2_COMBAT_MOB : Tier.TIER1_PASSIVE_BRAIN)
                : Tier.TIER3_NON_MOB_ENTITY;
        }
        return cached;
    }

    /** Whether an AI Goal, Behavior, or Sensor class belongs to core vanilla or Arclight. */
    public static boolean isCoreVanillaAiClass(Class<?> aiClass) {
        if (aiClass == null) {
            return true;
        }
        String name = aiClass.getName();
        return name.startsWith("net.minecraft.") || name.startsWith("io.izzel.arclight.");
    }

    private static final Set<String> VERIFIED_LOCAL_MOD_AI_CLASSES = Set.of(
        "org.violetmoon.quark.content.tools.ai.RunAwayFromPikesGoal",
        "org.violetmoon.quark.content.tweaks.ai.NuzzleGoal",
        "org.violetmoon.quark.content.tweaks.ai.WantLoveGoal",
        "tallestegg.guardvillagers.common.entities.ai.tasks.HealGuardAndHero",
        "tallestegg.guardvillagers.common.entities.ai.tasks.RepairGolem",
        "tallestegg.guardvillagers.common.entities.ai.tasks.RepairGuardEquipment",
        "tallestegg.guardvillagers.common.entities.ai.tasks.ShareGossipWithGuard",
        "tallestegg.guardvillagers.common.entities.ai.tasks.VillagerHelp",
        "net.mehvahdjukaar.supplementaries.common.entities.goals.EatFodderGoal"
    );

    private static final ClassValue<Boolean> SAFE_DERIVED_GOAL_CACHE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (AvoidEntityGoal.class.isAssignableFrom(type)
                || TargetGoal.class.isAssignableFrom(type)
                || LookAtPlayerGoal.class.isAssignableFrom(type)
                || PanicGoal.class.isAssignableFrom(type)
                || FloatGoal.class.isAssignableFrom(type)
                || RandomStrollGoal.class.isAssignableFrom(type)) {
                return Boolean.TRUE;
            }
            return VERIFIED_LOCAL_MOD_AI_CLASSES.contains(type.getName());
        }
    };

    /** Whether an AI class is core vanilla, a safe read-only vanilla-derived Goal, explicitly
     * whitelisted, or (when mod-parallel is enabled) ASM-proven stateless-local. */
    public static boolean isTrustedAiClass(Class<?> aiClass) {
        if (aiClass == null) {
            return true;
        }
        String name = aiClass.getName();
        if (matchesPattern(MOD_BLACKLIST, name)) {
            return false;
        }
        if (name.startsWith("net.minecraft.") || name.startsWith("io.izzel.arclight.")) {
            return true;
        }
        if (SAFE_DERIVED_GOAL_CACHE.get(aiClass)) {
            return true;
        }
        if (matchesPattern(MOD_WHITELIST, name)) {
            return true;
        }
        return KernelSettings.modParallelFast()
            && !QUARANTINED_MOD_CLASSES.containsKey(aiClass)
            && RuntimeClassSafetyAnalyzer.isStatelessLocal(aiClass);
    }

    /** Whether vanilla mobs carrying third-party Goals/Behaviors stay on the host COMPAT path. */
    public static boolean modGoalCompatEnabled() {
        Boolean override = modGoalCompatOverride;
        if (override != null) {
            return override;
        }
        String prop = System.getProperty(MOD_GOAL_COMPAT_PROPERTY);
        if (prop != null && !prop.isBlank()) {
            return Boolean.parseBoolean(prop);
        }
        Boolean yaml = yamlModGoalCompat;
        return yaml == null || yaml;
    }

    private static boolean hasUntrustedForeignAi(Entity entity) {
        if (!(entity instanceof Mob mob)) {
            return false;
        }
        if (mob.goalSelector instanceof ForeignGoalAccess goals && goals.prts$hasUntrustedForeignGoal()) {
            return true;
        }
        if (mob.targetSelector instanceof ForeignGoalAccess targets && targets.prts$hasUntrustedForeignGoal()) {
            return true;
        }
        return mob.getBrain() instanceof PrtsBrainConflictAccess brain && brain.prts$hasUntrustedForeignAi();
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

    /** Monotonic version bumped whenever mod AI policy or mod-parallel state changes, enabling O(1) caching. */
    public static int aiPolicyVersion() {
        return (AI_POLICY_VERSION.get() << 1) | (KernelSettings.modParallelFast() ? 1 : 0);
    }

    /** Registers a trusted third-party entity class name or package prefix (ending with '.'). */
    public static void allowModEntity(String classOrPrefix) {
        if (classOrPrefix != null) {
            String trimmed = classOrPrefix.trim();
            if (!trimmed.isEmpty()) {
                MOD_WHITELIST.add(trimmed);
                AI_POLICY_VERSION.incrementAndGet();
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
        AI_POLICY_VERSION.incrementAndGet();
    }

    /** Returns an unmodifiable view of currently whitelisted mod-entity patterns. */
    public static Set<String> modWhitelist() {
        return Collections.unmodifiableSet(MOD_WHITELIST);
    }

    /** Registers a blacklisted entity/AI class name or package prefix kept on the host path. */
    public static void blockModEntity(String classOrPrefix) {
        if (classOrPrefix != null) {
            String trimmed = classOrPrefix.trim();
            if (!trimmed.isEmpty()) {
                MOD_BLACKLIST.add(trimmed);
                AI_POLICY_VERSION.incrementAndGet();
            }
        }
    }

    /** Replaces the blacklisted entity/AI pattern set. */
    public static void setModBlacklist(Set<String> entries) {
        MOD_BLACKLIST.clear();
        if (entries != null) {
            for (String entry : entries) {
                blockModEntity(entry);
            }
        }
        AI_POLICY_VERSION.incrementAndGet();
    }

    /** Returns an unmodifiable view of currently blacklisted entity/AI patterns. */
    public static Set<String> modBlacklist() {
        return Collections.unmodifiableSet(MOD_BLACKLIST);
    }

    /** Quarantines a non-vanilla entity class after a worker failure so future ticks run on host. */
    public static boolean quarantineOnWorkerFailure(Entity entity, Throwable failure) {
        if (entity == null
                || io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope.unwrapCrossIslandWrite(failure) != null
                || OwnerReadDemand.unwrapColdChunkPending(failure) != null) {
            return false;
        }
        Class<?> type = entity.getClass();
        boolean nonVanillaClass = !type.getName().startsWith("net.minecraft.");
        boolean foreignAi = hasUntrustedForeignAi(entity);
        if (!nonVanillaClass && !foreignAi) {
            return false;
        }
        if (!io.izzel.arclight.common.prts.kernel.domain.modcompat.ModCircuitBreaker
                .isSevereConcurrentFault(failure)) {
            long tick = entity.level() != null ? entity.level().getGameTime() : 0L;
            FaultStreak streak = NON_SEVERE_FAULT_STREAKS.computeIfAbsent(type, ignored -> new FaultStreak());
            synchronized (streak) {
                if (streak.windowStartTick == Long.MIN_VALUE || tick - streak.windowStartTick > 100L) {
                    streak.windowStartTick = tick;
                    streak.count = 1;
                } else {
                    streak.count++;
                }
                if (streak.count < 3) {
                    return false;
                }
                streak.windowStartTick = Long.MIN_VALUE;
                streak.count = 0;
            }
        }
        String reason = failure == null ? "worker-failure"
            : failure.getClass().getSimpleName() + (failure.getMessage() == null ? "" : ": " + failure.getMessage());
        if (QUARANTINED_MOD_CLASSES.putIfAbsent(type, reason) == null) {
            LOGGER.warn("[PRTS] Quarantined modded entity class {} to host COMPAT after worker failure: {}",
                type.getName(), reason);
            java.util.function.BiConsumer<Class<?>, Throwable> listener = quarantineListener;
            if (listener != null) {
                listener.accept(type, failure);
            }
            return true;
        }
        return false;
    }

    /** Registers a callback invoked when a modded entity class is quarantined after a worker fault. */
    public static void setQuarantineListener(java.util.function.BiConsumer<Class<?>, Throwable> listener) {
        quarantineListener = listener;
    }

    /** Whether an entity class has been dynamically quarantined by the worker circuit breaker. */
    public static boolean isQuarantined(Class<?> type) {
        return type != null && QUARANTINED_MOD_CLASSES.containsKey(type);
    }

    /** Snapshot of dynamically quarantined entity classes and their first failure reason. */
    public static Map<Class<?>, String> quarantinedClasses() {
        return Collections.unmodifiableMap(QUARANTINED_MOD_CLASSES);
    }

    /** Clears dynamic quarantine entries (used by tests or explicit operator reset). */
    public static void clearQuarantine() {
        QUARANTINED_MOD_CLASSES.clear();
        NON_SEVERE_FAULT_STREAKS.clear();
    }

    /** Loads optional mod admission lists from kernel.yml without altering its default layout. */
    public static void reloadFromKernelYaml(Path kernelYaml) {
        if (kernelYaml == null || !Files.isRegularFile(kernelYaml)) {
            return;
        }
        try {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(kernelYaml.toFile());
            MOD_WHITELIST.clear();
            MOD_BLACKLIST.clear();
            loadPatternSet(MOD_WHITELIST, System.getProperty(MOD_WHITELIST_PROPERTY, ""));
            loadPatternSet(MOD_BLACKLIST, System.getProperty(MOD_BLACKLIST_PROPERTY, ""));
            List<String> wl = yaml.getStringList("entity-mod-whitelist");
            for (String entry : wl) {
                allowModEntity(entry);
            }
            List<String> bl = yaml.getStringList("entity-mod-blacklist");
            for (String entry : bl) {
                blockModEntity(entry);
            }
            yamlModGoalCompat = yaml.contains("entity-mod-goal-compat")
                ? yaml.getBoolean("entity-mod-goal-compat", true) : null;
            AI_POLICY_VERSION.incrementAndGet();
        } catch (Throwable ignored) {
            // Unreadable optional keys leave the prior lists intact.
        }
    }

    static void setTierOverridesForTest(Boolean t1, Boolean t2, Boolean t3) {
        tier1Override = t1;
        tier2Override = t2;
        tier3Override = t3;
    }

    static void setModGoalCompatForTest(Boolean enabled) {
        modGoalCompatOverride = enabled;
    }

    static void resetTestState() {
        tier1Override = null;
        tier2Override = null;
        tier3Override = null;
        modGoalCompatOverride = null;
        yamlModGoalCompat = null;
        MOD_WHITELIST.clear();
        MOD_BLACKLIST.clear();
        QUARANTINED_MOD_CLASSES.clear();
        NON_SEVERE_FAULT_STREAKS.clear();
        loadPatternSet(MOD_WHITELIST, System.getProperty(MOD_WHITELIST_PROPERTY, ""));
        loadPatternSet(MOD_BLACKLIST, System.getProperty(MOD_BLACKLIST_PROPERTY, ""));
        AI_POLICY_VERSION.incrementAndGet();
        resetCompatCounts();
    }

    private static void loadPatternSet(Set<String> target, String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                target.add(trimmed);
            }
        }
    }

    private static boolean matchesPattern(Set<String> patterns, String className) {
        if (patterns.isEmpty() || className == null) {
            return false;
        }
        if (patterns.contains(className)) {
            return true;
        }
        for (String pattern : patterns) {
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
            || (AbstractMinecart.class.isAssignableFrom(type)
                && !net.minecraft.world.entity.vehicle.MinecartHopper.class.isAssignableFrom(type))
            || FallingBlockEntity.class.isAssignableFrom(type)
            || AreaEffectCloud.class.isAssignableFrom(type)
            || PrimedTnt.class.isAssignableFrom(type)
            || ArmorStand.class.isAssignableFrom(type);
    }
}
