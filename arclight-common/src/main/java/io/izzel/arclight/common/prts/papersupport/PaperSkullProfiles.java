/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.common.base.Preconditions;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import io.izzel.arclight.common.bridge.bukkit.CraftMetaSkullBridge;
import io.izzel.arclight.common.bridge.bukkit.CraftSkullBridge;
import net.minecraft.Util;
import net.minecraft.world.item.component.ResolvableProfile;
import org.bukkit.craftbukkit.v.block.CraftSkull;
import org.bukkit.craftbukkit.v.inventory.CraftMetaSkull;
import org.bukkit.craftbukkit.v.profile.CraftPlayerProfile;

public final class PaperSkullProfiles {

    private PaperSkullProfiles() {
    }

    public static PlayerProfile get(CraftSkull skull) {
        return toPaper(((CraftSkullBridge) skull).bridge$getProfile());
    }

    public static void set(CraftSkull skull, PlayerProfile profile) {
        Preconditions.checkNotNull(profile, "profile");
        ((CraftSkullBridge) skull).bridge$setProfile(toResolvable(profile));
    }

    public static PlayerProfile get(CraftMetaSkull meta) {
        return toPaper(((CraftMetaSkullBridge) meta).bridge$getProfile());
    }

    public static void set(CraftMetaSkull meta, PlayerProfile profile) {
        ((CraftMetaSkullBridge) meta).bridge$setProfile(toResolvable(profile));
    }

    public static GameProfile toGameProfile(PlayerProfile profile) {
        GameProfile game = new GameProfile(
            profile.getId() == null ? Util.NIL_UUID : profile.getId(),
            profile.getName() == null ? "" : profile.getName()
        );
        for (ProfileProperty property : profile.getProperties()) {
            game.getProperties().put(
                property.getName(),
                new Property(property.getName(), property.getValue(), property.getSignature())
            );
        }
        return game;
    }

    private static PlayerProfile toPaper(ResolvableProfile profile) {
        return profile == null ? null : new PaperGameProfile(new CraftPlayerProfile(profile));
    }

    private static ResolvableProfile toResolvable(PlayerProfile profile) {
        if (profile == null) {
            return null;
        }
        return CraftPlayerProfile.validateSkullProfile(new ResolvableProfile(toGameProfile(profile)));
    }
}
