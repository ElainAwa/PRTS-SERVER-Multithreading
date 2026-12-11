/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.entity.PlayerDeathEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.entity.PlayerDeathEvent.class, remap = false)
public abstract class PaperPlayerDeathEventApiMixin {

    public java.util.List<org.bukkit.inventory.ItemStack> getItemsToKeep() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean shouldDropExperience() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setShouldDropExperience(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Player getPlayer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void deathMessage(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component deathMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
