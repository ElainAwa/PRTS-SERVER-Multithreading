/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.Server.Spigot.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.Server.Spigot.class, remap = false)
public abstract class PaperServer_SpigotApiMixin {

    public org.bukkit.configuration.file.YamlConfiguration getBukkitConfig() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.configuration.file.YamlConfiguration getSpigotConfig() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.configuration.file.YamlConfiguration getPaperConfig() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
