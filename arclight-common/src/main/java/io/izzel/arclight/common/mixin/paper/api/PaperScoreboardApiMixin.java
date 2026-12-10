/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.scoreboard.Scoreboard.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.scoreboard.Scoreboard.class, remap = false)
public interface PaperScoreboardApiMixin {

    public default org.bukkit.scoreboard.Objective registerNewObjective(
            java.lang.String arg0, java.lang.String arg1, net.kyori.adventure.text.Component arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.scoreboard.Objective registerNewObjective(
            java.lang.String arg0, java.lang.String arg1, net.kyori.adventure.text.Component arg2, org.bukkit.scoreboard.RenderType arg3) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.scoreboard.Objective registerNewObjective(
            java.lang.String arg0, org.bukkit.scoreboard.Criteria arg1, net.kyori.adventure.text.Component arg2) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.scoreboard.Objective registerNewObjective(
            java.lang.String arg0, org.bukkit.scoreboard.Criteria arg1, net.kyori.adventure.text.Component arg2, org.bukkit.scoreboard.RenderType arg3) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Set<org.bukkit.scoreboard.Score> getScoresFor(
            org.bukkit.entity.Entity arg0) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void resetScoresFor(org.bukkit.entity.Entity arg0) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.scoreboard.Team getEntityTeam(
            org.bukkit.entity.Entity arg0) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
