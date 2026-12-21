/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.world;

import org.bukkit.craftbukkit.v.CraftRaid;
import org.bukkit.craftbukkit.v.boss.CraftBossBar;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftRaid.class, remap = false)
public abstract class PaperCraftRaidMixin {

    public org.bukkit.boss.BossBar getBossBar() {
        return new CraftBossBar(
            ((io.izzel.arclight.common.bridge.core.world.entity.raid.RaidBridge) (Object)
                ((CraftRaid) (Object) this).getHandle()).bridge$getBossEvent()
        );
    }

    public int getId() {
        return ((CraftRaid) (Object) this).getHandle().getId();
    }
}
