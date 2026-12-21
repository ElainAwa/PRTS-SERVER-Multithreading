/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperScoreboards;
import net.minecraft.world.scores.Objective;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(targets = "org.bukkit.craftbukkit.v.scoreboard.CraftObjective", remap = false)
public abstract class Paperscoreboard_CraftObjectiveMixin {

    @Shadow
    private Objective objective;

    public net.kyori.adventure.text.Component displayName() {
        return PaperScoreboards.displayName(this.objective);
    }

    public void displayName(net.kyori.adventure.text.Component arg0) {
        PaperScoreboards.displayName(this.objective, arg0);
    }

    public org.bukkit.scoreboard.Score getScoreFor(org.bukkit.entity.Entity arg0) {
        return PaperScoreboards.getScoreFor((org.bukkit.scoreboard.Objective) (Object) this, arg0);
    }

    public io.papermc.paper.scoreboard.numbers.NumberFormat numberFormat() {
        return PaperScoreboards.numberFormat(this.objective);
    }

    public void numberFormat(io.papermc.paper.scoreboard.numbers.NumberFormat arg0) {
        PaperScoreboards.numberFormat(this.objective, arg0);
    }

    public void setAutoUpdateDisplay(boolean arg0) {
        PaperScoreboards.setAutoUpdateDisplay(this.objective, arg0);
    }

    public boolean willAutoUpdateDisplay() {
        return PaperScoreboards.willAutoUpdateDisplay(this.objective);
    }
}
