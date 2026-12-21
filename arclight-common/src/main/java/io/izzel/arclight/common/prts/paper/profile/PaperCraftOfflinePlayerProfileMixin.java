/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.profile;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.mojang.authlib.GameProfile;
import io.izzel.arclight.common.prts.papersupport.PaperGameProfile;
import org.bukkit.craftbukkit.v.CraftOfflinePlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = CraftOfflinePlayer.class, remap = false)
public abstract class PaperCraftOfflinePlayerProfileMixin {

    @Shadow
    @Final
    private GameProfile profile;

    public PlayerProfile getPlayerProfile() {
        return new PaperGameProfile(this.profile);
    }
}
