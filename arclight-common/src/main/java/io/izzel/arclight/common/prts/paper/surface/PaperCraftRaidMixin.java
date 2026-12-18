/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.CraftRaid.class, remap = false)
public abstract class PaperCraftRaidMixin {

    public org.bukkit.boss.BossBar getBossBar() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
