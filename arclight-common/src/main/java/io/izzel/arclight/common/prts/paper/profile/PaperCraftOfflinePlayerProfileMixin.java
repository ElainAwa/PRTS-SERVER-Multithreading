/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.profile;

import com.destroystokyo.paper.profile.PlayerProfile;
import io.izzel.arclight.common.prts.support.PaperGameProfile;
import org.bukkit.craftbukkit.v.CraftOfflinePlayer;
import org.bukkit.craftbukkit.v.profile.CraftPlayerProfile;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftOfflinePlayer.class, remap = false)
public abstract class PaperCraftOfflinePlayerProfileMixin {

    public PlayerProfile getPlayerProfile() {
        org.bukkit.profile.PlayerProfile existing = ((CraftOfflinePlayer) (Object) this).getPlayerProfile();
        if (existing instanceof CraftPlayerProfile craft) {
            return new PaperGameProfile(craft);
        }
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
