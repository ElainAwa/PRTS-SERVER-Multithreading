/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.bukkit.craftbukkit.v.CraftOfflinePlayer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftOfflinePlayer.class, remap = false)
public abstract class PaperCraftOfflinePlayerMixin {

    public long getLastLogin() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public long getLastSeen() {
        return ((CraftOfflinePlayer) (Object) this).getLastPlayed();
    }

    public io.papermc.paper.persistence.PersistentDataContainerView getPersistentDataContainer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isConnected() {
        return ((CraftOfflinePlayer) (Object) this).getPlayer() != null;
    }
}
