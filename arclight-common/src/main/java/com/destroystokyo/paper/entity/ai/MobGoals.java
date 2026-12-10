/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.entity.ai;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface MobGoals {

    public <T extends org.bukkit.entity.Mob> void addGoal(T arg0, int arg1, com.destroystokyo.paper.entity.ai.Goal<T> arg2);

    public <T extends org.bukkit.entity.Mob> void removeGoal(T arg0, com.destroystokyo.paper.entity.ai.Goal<T> arg1);

    public <T extends org.bukkit.entity.Mob> void removeAllGoals(T arg0);

    public <T extends org.bukkit.entity.Mob> void removeAllGoals(T arg0, com.destroystokyo.paper.entity.ai.GoalType arg1);

    public <T extends org.bukkit.entity.Mob> void removeGoal(T arg0, com.destroystokyo.paper.entity.ai.GoalKey<T> arg1);

    public <T extends org.bukkit.entity.Mob> boolean hasGoal(T arg0, com.destroystokyo.paper.entity.ai.GoalKey<T> arg1);

    public <T extends org.bukkit.entity.Mob> com.destroystokyo.paper.entity.ai.Goal<T> getGoal(T arg0, com.destroystokyo.paper.entity.ai.GoalKey<T> arg1);

    public <T extends org.bukkit.entity.Mob> java.util.Collection<com.destroystokyo.paper.entity.ai.Goal<T>> getGoals(T arg0, com.destroystokyo.paper.entity.ai.GoalKey<T> arg1);

    public <T extends org.bukkit.entity.Mob> java.util.Collection<com.destroystokyo.paper.entity.ai.Goal<T>> getAllGoals(T arg0);

    public <T extends org.bukkit.entity.Mob> java.util.Collection<com.destroystokyo.paper.entity.ai.Goal<T>> getAllGoals(T arg0, com.destroystokyo.paper.entity.ai.GoalType arg1);

    public <T extends org.bukkit.entity.Mob> java.util.Collection<com.destroystokyo.paper.entity.ai.Goal<T>> getAllGoalsWithout(T arg0, com.destroystokyo.paper.entity.ai.GoalType arg1);

    public <T extends org.bukkit.entity.Mob> java.util.Collection<com.destroystokyo.paper.entity.ai.Goal<T>> getRunningGoals(T arg0);

    public <T extends org.bukkit.entity.Mob> java.util.Collection<com.destroystokyo.paper.entity.ai.Goal<T>> getRunningGoals(T arg0, com.destroystokyo.paper.entity.ai.GoalType arg1);

    public <T extends org.bukkit.entity.Mob> java.util.Collection<com.destroystokyo.paper.entity.ai.Goal<T>> getRunningGoalsWithout(T arg0, com.destroystokyo.paper.entity.ai.GoalType arg1);
}
