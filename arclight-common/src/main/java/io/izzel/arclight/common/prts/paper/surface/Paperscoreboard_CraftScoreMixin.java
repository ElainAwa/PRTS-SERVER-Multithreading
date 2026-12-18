/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.scoreboard.CraftScore.class, remap = false)
public abstract class Paperscoreboard_CraftScoreMixin {

    public net.kyori.adventure.text.Component customName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void customName(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isTriggerable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.scoreboard.numbers.NumberFormat numberFormat() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void numberFormat(io.papermc.paper.scoreboard.numbers.NumberFormat arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void resetScore() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTriggerable(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
