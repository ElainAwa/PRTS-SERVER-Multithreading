/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperScoreboards;
import org.bukkit.craftbukkit.v.scoreboard.CraftScoreboard;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.scoreboard.CraftScoreboard.class, remap = false)
public abstract class Paperscoreboard_CraftScoreboardMixin {

    private CraftScoreboard self() {
        return (CraftScoreboard) (Object) this;
    }

    public org.bukkit.scoreboard.Team getEntityTeam(org.bukkit.entity.Entity arg0) {
        return PaperScoreboards.getEntityTeam(this.self(), arg0);
    }

    public java.util.Set getScoresFor(org.bukkit.entity.Entity arg0) {
        return PaperScoreboards.getScoresFor(this.self(), arg0);
    }

    public org.bukkit.scoreboard.Objective registerNewObjective(
            java.lang.String arg0,
            java.lang.String arg1,
            net.kyori.adventure.text.Component arg2
    ) {
        return PaperScoreboards.registerNewObjective(this.self(), arg0, arg1, arg2);
    }

    public org.bukkit.scoreboard.Objective registerNewObjective(
            java.lang.String arg0,
            java.lang.String arg1,
            net.kyori.adventure.text.Component arg2,
            org.bukkit.scoreboard.RenderType arg3
    ) {
        return PaperScoreboards.registerNewObjective(this.self(), arg0, arg1, arg2, arg3);
    }

    public org.bukkit.scoreboard.Objective registerNewObjective(
            java.lang.String arg0,
            org.bukkit.scoreboard.Criteria arg1,
            net.kyori.adventure.text.Component arg2
    ) {
        return PaperScoreboards.registerNewObjective(this.self(), arg0, arg1, arg2);
    }

    public org.bukkit.scoreboard.Objective registerNewObjective(
            java.lang.String arg0,
            org.bukkit.scoreboard.Criteria arg1,
            net.kyori.adventure.text.Component arg2,
            org.bukkit.scoreboard.RenderType arg3
    ) {
        return PaperScoreboards.registerNewObjective(this.self(), arg0, arg1, arg2, arg3);
    }

    public void resetScoresFor(org.bukkit.entity.Entity arg0) {
        PaperScoreboards.resetScoresFor(this.self(), arg0);
    }
}
