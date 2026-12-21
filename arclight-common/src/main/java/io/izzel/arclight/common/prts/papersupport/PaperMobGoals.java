/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import com.destroystokyo.paper.entity.ai.MobGoals;
import com.destroystokyo.paper.entity.ai.VanillaGoal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import org.bukkit.craftbukkit.v.entity.CraftMob;
import org.bukkit.entity.Mob;

import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;

/**
 * Backs Paper mob-goal queries and edits with the vanilla goal and target selectors.
 */
public final class PaperMobGoals implements MobGoals {

    @Override
    public <T extends Mob> void addGoal(T mob, int priority, Goal<T> goal) {
        CraftMob craftMob = craft(mob);
        net.minecraft.world.entity.ai.goal.Goal handle;
        if (goal instanceof VanillaMobGoal<?> vanillaGoal) {
            handle = vanillaGoal.handle;
        } else {
            handle = new CustomMobGoal<>(goal);
        }
        selector(craftMob, goal.getTypes()).addGoal(priority, handle);
    }

    @Override
    public <T extends Mob> void removeGoal(T mob, Goal<T> goal) {
        CraftMob craftMob = craft(mob);
        GoalSelector selector = selector(craftMob, goal.getTypes());
        if (goal instanceof VanillaMobGoal<?> vanillaGoal) {
            selector.removeGoal(vanillaGoal.handle);
            return;
        }
        List<net.minecraft.world.entity.ai.goal.Goal> toRemove = new LinkedList<>();
        for (WrappedGoal item : selector.getAvailableGoals()) {
            if (item.getGoal() instanceof CustomMobGoal<?> custom && custom.handle == goal) {
                toRemove.add(item.getGoal());
            }
        }
        for (net.minecraft.world.entity.ai.goal.Goal handle : toRemove) {
            selector.removeGoal(handle);
        }
    }

    @Override
    public <T extends Mob> void removeAllGoals(T mob) {
        for (GoalType type : GoalType.values()) {
            removeAllGoals(mob, type);
        }
    }

    @Override
    public <T extends Mob> void removeAllGoals(T mob, GoalType type) {
        for (Goal<T> goal : getAllGoals(mob, type)) {
            removeGoal(mob, goal);
        }
    }

    @Override
    public <T extends Mob> void removeGoal(T mob, GoalKey<T> key) {
        for (Goal<T> goal : getGoals(mob, key)) {
            removeGoal(mob, goal);
        }
    }

    @Override
    public <T extends Mob> boolean hasGoal(T mob, GoalKey<T> key) {
        return getGoal(mob, key) != null;
    }

    @Override
    public <T extends Mob> Goal<T> getGoal(T mob, GoalKey<T> key) {
        for (Goal<T> goal : getAllGoals(mob)) {
            if (goal.getKey().equals(key)) {
                return goal;
            }
        }
        return null;
    }

    @Override
    public <T extends Mob> Collection<Goal<T>> getGoals(T mob, GoalKey<T> key) {
        Set<Goal<T>> goals = new HashSet<>();
        for (Goal<T> goal : getAllGoals(mob)) {
            if (goal.getKey().equals(key)) {
                goals.add(goal);
            }
        }
        return goals;
    }

    @Override
    public <T extends Mob> Collection<Goal<T>> getAllGoals(T mob) {
        Set<Goal<T>> goals = new HashSet<>();
        for (GoalType type : GoalType.values()) {
            goals.addAll(getAllGoals(mob, type));
        }
        return goals;
    }

    @Override
    public <T extends Mob> Collection<Goal<T>> getAllGoals(T mob, GoalType type) {
        CraftMob craftMob = craft(mob);
        Set<Goal<T>> goals = new HashSet<>();
        for (WrappedGoal item : selector(craftMob, type).getAvailableGoals()) {
            if (!PaperMobGoalKeys.hasType(item.getGoal(), type)) {
                continue;
            }
            goals.add(wrap(item.getGoal()));
        }
        return goals;
    }

    @Override
    public <T extends Mob> Collection<Goal<T>> getAllGoalsWithout(T mob, GoalType type) {
        CraftMob craftMob = craft(mob);
        Set<Goal<T>> goals = new HashSet<>();
        for (GoalType internalType : GoalType.values()) {
            if (internalType == type) {
                continue;
            }
            for (WrappedGoal item : selector(craftMob, internalType).getAvailableGoals()) {
                if (PaperMobGoalKeys.hasType(item.getGoal(), type)) {
                    continue;
                }
                goals.add(wrap(item.getGoal()));
            }
        }
        return goals;
    }

    @Override
    public <T extends Mob> Collection<Goal<T>> getRunningGoals(T mob) {
        Set<Goal<T>> goals = new HashSet<>();
        for (GoalType type : GoalType.values()) {
            goals.addAll(getRunningGoals(mob, type));
        }
        return goals;
    }

    @Override
    public <T extends Mob> Collection<Goal<T>> getRunningGoals(T mob, GoalType type) {
        CraftMob craftMob = craft(mob);
        Set<Goal<T>> goals = new HashSet<>();
        for (WrappedGoal item : selector(craftMob, type).getAvailableGoals()) {
            if (item.isRunning() && PaperMobGoalKeys.hasType(item.getGoal(), type)) {
                goals.add(wrap(item.getGoal()));
            }
        }
        return goals;
    }

    @Override
    public <T extends Mob> Collection<Goal<T>> getRunningGoalsWithout(T mob, GoalType type) {
        CraftMob craftMob = craft(mob);
        Set<Goal<T>> goals = new HashSet<>();
        for (GoalType internalType : GoalType.values()) {
            if (internalType == type) {
                continue;
            }
            for (WrappedGoal item : selector(craftMob, internalType).getAvailableGoals()) {
                if (item.isRunning() && !PaperMobGoalKeys.hasType(item.getGoal(), type)) {
                    goals.add(wrap(item.getGoal()));
                }
            }
        }
        return goals;
    }

    private static CraftMob craft(Mob mob) {
        return (CraftMob) mob;
    }

    private static GoalSelector selector(CraftMob mob, EnumSet<GoalType> types) {
        if (types.contains(GoalType.TARGET)) {
            return mob.getHandle().targetSelector;
        }
        return mob.getHandle().goalSelector;
    }

    private static GoalSelector selector(CraftMob mob, GoalType type) {
        if (type == GoalType.TARGET) {
            return mob.getHandle().targetSelector;
        }
        return mob.getHandle().goalSelector;
    }

    @SuppressWarnings("unchecked")
    private static <T extends Mob> Goal<T> wrap(net.minecraft.world.entity.ai.goal.Goal goal) {
        if (goal instanceof CustomMobGoal<?> custom) {
            return (Goal<T>) custom.handle;
        }
        return new VanillaMobGoal<>(goal);
    }

    private static final class VanillaMobGoal<T extends Mob> implements VanillaGoal<T> {

        private final net.minecraft.world.entity.ai.goal.Goal handle;
        private final GoalKey<T> key;
        private final EnumSet<GoalType> types;

        private VanillaMobGoal(net.minecraft.world.entity.ai.goal.Goal handle) {
            this.handle = handle;
            this.key = PaperMobGoalKeys.keyOf(handle.getClass());
            this.types = PaperMobGoalKeys.vanillaToPaper(handle);
        }

        @Override
        public boolean shouldActivate() {
            return this.handle.canUse();
        }

        @Override
        public boolean shouldStayActive() {
            return this.handle.canContinueToUse();
        }

        @Override
        public void start() {
            this.handle.start();
        }

        @Override
        public void stop() {
            this.handle.stop();
        }

        @Override
        public void tick() {
            this.handle.tick();
        }

        @Override
        public GoalKey<T> getKey() {
            return this.key;
        }

        @Override
        public EnumSet<GoalType> getTypes() {
            return this.types;
        }
    }

    private static final class CustomMobGoal<T extends Mob> extends net.minecraft.world.entity.ai.goal.Goal {

        private final Goal<T> handle;

        private CustomMobGoal(Goal<T> handle) {
            this.handle = handle;
            this.setFlags(PaperMobGoalKeys.paperToVanilla(handle.getTypes()));
        }

        @Override
        public boolean canUse() {
            return this.handle.shouldActivate();
        }

        @Override
        public boolean canContinueToUse() {
            return this.handle.shouldStayActive();
        }

        @Override
        public void start() {
            this.handle.start();
        }

        @Override
        public void stop() {
            this.handle.stop();
        }

        @Override
        public void tick() {
            this.handle.tick();
        }
    }
}
