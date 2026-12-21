/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.server;

import io.izzel.arclight.common.prts.papersupport.PaperBukkitVersion;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.v.util.Versioning;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

// CraftBukkit still looks for the Spigot API pom, which this server no longer ships.
@Mixin(value = Versioning.class, remap = false)
public class PaperVersioningMixin {

    @Overwrite
    public static String getBukkitVersion() {
        return PaperBukkitVersion.read(Bukkit.class.getClassLoader());
    }
}
