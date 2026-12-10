/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.scoreboard.Score.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.scoreboard.Score.class, remap = false)
public interface PaperScoreApiMixin {

    public default void resetScore() throws java.lang.IllegalStateException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isTriggerable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setTriggerable(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component customName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void customName(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.scoreboard.numbers.NumberFormat numberFormat() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void numberFormat(io.papermc.paper.scoreboard.numbers.NumberFormat arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
