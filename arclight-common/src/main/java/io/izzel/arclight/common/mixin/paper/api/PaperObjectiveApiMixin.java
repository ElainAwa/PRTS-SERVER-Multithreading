/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.scoreboard.Objective.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.scoreboard.Objective.class, remap = false)
public interface PaperObjectiveApiMixin {

    public default net.kyori.adventure.text.Component displayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void displayName(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.scoreboard.Score getScoreFor(
            org.bukkit.entity.Entity arg0) throws java.lang.IllegalArgumentException, java.lang.IllegalStateException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean willAutoUpdateDisplay() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setAutoUpdateDisplay(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.scoreboard.numbers.NumberFormat numberFormat() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void numberFormat(io.papermc.paper.scoreboard.numbers.NumberFormat arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
