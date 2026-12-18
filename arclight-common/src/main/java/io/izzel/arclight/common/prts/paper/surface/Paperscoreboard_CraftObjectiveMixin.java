/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.scoreboard.CraftObjective.class, remap = false)
public abstract class Paperscoreboard_CraftObjectiveMixin {

    public net.kyori.adventure.text.Component displayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void displayName(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.scoreboard.Score getScoreFor(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.scoreboard.numbers.NumberFormat numberFormat() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void numberFormat(io.papermc.paper.scoreboard.numbers.NumberFormat arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setAutoUpdateDisplay(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean willAutoUpdateDisplay() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
