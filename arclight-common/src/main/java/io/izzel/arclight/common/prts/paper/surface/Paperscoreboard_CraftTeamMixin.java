/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.scoreboard.CraftTeam.class, remap = false)
public abstract class Paperscoreboard_CraftTeamMixin {

    public void addEntities(java.util.Collection arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void addEntity(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void addEntries(java.util.Collection arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.format.TextColor color() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void color(net.kyori.adventure.text.format.NamedTextColor arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component displayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void displayName(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasColor() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasEntity(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component prefix() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void prefix(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean removeEntities(java.util.Collection arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean removeEntity(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean removeEntries(java.util.Collection arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component suffix() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void suffix(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
