/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperOfflinePlayers;
import org.bukkit.craftbukkit.v.CraftOfflinePlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.io.File;

@Mixin(value = CraftOfflinePlayer.class, remap = false)
public abstract class PaperCraftOfflinePlayerMixin {

    @Shadow
    private File getDataFile() {
        throw new AssertionError();
    }

    public long getLastLogin() {
        CraftOfflinePlayer player = (CraftOfflinePlayer) (Object) this;
        if (player.getPlayer() != null) {
            return player.getPlayer().getLastLogin();
        }
        if (!player.hasPlayedBefore()) {
            return 0L;
        }
        return this.getDataFile().lastModified();
    }

    public long getLastSeen() {
        return ((CraftOfflinePlayer) (Object) this).getLastPlayed();
    }

    public io.papermc.paper.persistence.PersistentDataContainerView getPersistentDataContainer() {
        return PaperOfflinePlayers.persistentDataContainer((CraftOfflinePlayer) (Object) this, this.getDataFile());
    }

    public boolean isConnected() {
        return ((CraftOfflinePlayer) (Object) this).getPlayer() != null;
    }
}
