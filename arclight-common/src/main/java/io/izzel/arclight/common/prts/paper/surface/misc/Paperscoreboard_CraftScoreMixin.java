/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperScoreboards;
import org.bukkit.scoreboard.Score;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(targets = "org.bukkit.craftbukkit.v.scoreboard.CraftScore", remap = false)
public abstract class Paperscoreboard_CraftScoreMixin {

    @Shadow
    public abstract org.bukkit.scoreboard.Objective getObjective();

    private Score self() {
        return (Score) (Object) this;
    }

    private net.minecraft.world.scores.Scoreboard board() {
        return ((org.bukkit.craftbukkit.v.scoreboard.CraftScoreboard) this.getObjective().getScoreboard()).getHandle();
    }

    private net.minecraft.world.scores.Objective objective() {
        return ((org.bukkit.craftbukkit.v.scoreboard.CraftScoreboard) this.getObjective().getScoreboard())
            .getObjective(this.getObjective().getName()) == null
            ? null
            : this.board().getObjective(this.getObjective().getName());
    }

    public net.kyori.adventure.text.Component customName() {
        return PaperScoreboards.customName(this.self(), this.board(), this.objective());
    }

    public void customName(net.kyori.adventure.text.Component arg0) {
        PaperScoreboards.customName(this.self(), this.board(), this.objective(), arg0);
    }

    public boolean isTriggerable() {
        return PaperScoreboards.isTriggerable(this.self(), this.board(), this.objective());
    }

    public io.papermc.paper.scoreboard.numbers.NumberFormat numberFormat() {
        return PaperScoreboards.numberFormat(this.self(), this.board(), this.objective());
    }

    public void numberFormat(io.papermc.paper.scoreboard.numbers.NumberFormat arg0) {
        PaperScoreboards.numberFormat(this.self(), this.board(), this.objective(), arg0);
    }

    public void resetScore() {
        PaperScoreboards.resetScore(this.self(), this.board(), this.objective());
    }

    public void setTriggerable(boolean arg0) {
        PaperScoreboards.setTriggerable(this.self(), this.board(), this.objective(), arg0);
    }
}
