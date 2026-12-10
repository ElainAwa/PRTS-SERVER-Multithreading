/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerAdvancementCriterionGrantEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {

    public PlayerAdvancementCriterionGrantEvent(org.bukkit.entity.Player arg0, org.bukkit.advancement.Advancement arg1, java.lang.String arg2) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.advancement.Advancement getAdvancement() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getCriterion() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.advancement.AdvancementProgress getAdvancementProgress() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.HandlerList getHandlers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
