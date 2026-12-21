/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.profile;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.mojang.authlib.GameProfile;
import io.izzel.arclight.common.prts.papersupport.PaperGameProfile;
import io.papermc.paper.persistence.PersistentDataContainerView;
import org.bukkit.craftbukkit.v.entity.CraftPlayer;
import org.bukkit.persistence.PersistentDataHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = CraftPlayer.class, remap = false)
public abstract class PaperCraftPlayerProfileMixin {

    @Shadow
    public abstract GameProfile getProfile();

    public PlayerProfile getPlayerProfile() {
        return new PaperGameProfile(this.getProfile());
    }

    public PersistentDataContainerView getPersistentDataContainer() {
        return ((PersistentDataHolder) (Object) this).getPersistentDataContainer();
    }
}
