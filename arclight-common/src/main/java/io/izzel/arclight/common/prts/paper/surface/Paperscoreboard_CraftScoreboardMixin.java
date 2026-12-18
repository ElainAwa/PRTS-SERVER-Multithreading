/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.scoreboard.CraftScoreboard.class, remap = false)
public abstract class Paperscoreboard_CraftScoreboardMixin {

    public org.bukkit.scoreboard.Team getEntityTeam(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set getScoresFor(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.scoreboard.Objective registerNewObjective(
            java.lang.String arg0,
            java.lang.String arg1,
            net.kyori.adventure.text.Component arg2
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.scoreboard.Objective registerNewObjective(
            java.lang.String arg0,
            java.lang.String arg1,
            net.kyori.adventure.text.Component arg2,
            org.bukkit.scoreboard.RenderType arg3
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.scoreboard.Objective registerNewObjective(
            java.lang.String arg0,
            org.bukkit.scoreboard.Criteria arg1,
            net.kyori.adventure.text.Component arg2
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.scoreboard.Objective registerNewObjective(
            java.lang.String arg0,
            org.bukkit.scoreboard.Criteria arg1,
            net.kyori.adventure.text.Component arg2,
            org.bukkit.scoreboard.RenderType arg3
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void resetScoresFor(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
