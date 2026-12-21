/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperTeams;
import net.minecraft.world.scores.PlayerTeam;
import org.bukkit.craftbukkit.v.scoreboard.CraftScoreboard;
import org.bukkit.scoreboard.Team;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(targets = "org.bukkit.craftbukkit.v.scoreboard.CraftTeam", remap = false)
public abstract class Paperscoreboard_CraftTeamMixin {

    @Shadow
    @Final
    private PlayerTeam team;

    private Team self() {
        return (Team) (Object) this;
    }

    private CraftScoreboard scoreboard() {
        return (CraftScoreboard) this.self().getScoreboard();
    }

    public void addEntities(java.util.Collection arg0) {
        PaperTeams.addEntities(this.self(), arg0);
    }

    public void addEntity(org.bukkit.entity.Entity arg0) {
        PaperTeams.addEntity(this.self(), arg0);
    }

    public void addEntries(java.util.Collection arg0) {
        PaperTeams.addEntries(this.self(), arg0);
    }

    public net.kyori.adventure.text.format.TextColor color() {
        return PaperTeams.color(this.scoreboard().getHandle(), this.team);
    }

    public void color(net.kyori.adventure.text.format.NamedTextColor arg0) {
        PaperTeams.color(this.scoreboard().getHandle(), this.team, arg0);
    }

    public net.kyori.adventure.text.Component displayName() {
        return PaperTeams.displayName(this.scoreboard().getHandle(), this.team);
    }

    public void displayName(net.kyori.adventure.text.Component arg0) {
        PaperTeams.displayName(this.scoreboard().getHandle(), this.team, arg0);
    }

    public boolean hasColor() {
        return PaperTeams.hasColor(this.scoreboard().getHandle(), this.team);
    }

    public boolean hasEntity(org.bukkit.entity.Entity arg0) {
        return PaperTeams.hasEntity(this.self(), arg0);
    }

    public net.kyori.adventure.text.Component prefix() {
        return PaperTeams.prefix(this.scoreboard().getHandle(), this.team);
    }

    public void prefix(net.kyori.adventure.text.Component arg0) {
        PaperTeams.prefix(this.scoreboard().getHandle(), this.team, arg0);
    }

    public boolean removeEntities(java.util.Collection arg0) {
        return PaperTeams.removeEntities(this.self(), arg0);
    }

    public boolean removeEntity(org.bukkit.entity.Entity arg0) {
        return PaperTeams.removeEntity(this.self(), arg0);
    }

    public boolean removeEntries(java.util.Collection arg0) {
        return PaperTeams.removeEntries(this.self(), arg0);
    }

    public net.kyori.adventure.text.Component suffix() {
        return PaperTeams.suffix(this.scoreboard().getHandle(), this.team);
    }

    public void suffix(net.kyori.adventure.text.Component arg0) {
        PaperTeams.suffix(this.scoreboard().getHandle(), this.team, arg0);
    }
}
