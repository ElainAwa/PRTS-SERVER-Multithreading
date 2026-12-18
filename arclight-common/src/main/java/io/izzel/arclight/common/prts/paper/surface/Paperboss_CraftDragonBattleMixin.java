/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.boss.CraftDragonBattle.class, remap = false)
public abstract class Paperboss_CraftDragonBattleMixin {

    public int getGatewayCount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List getHealingCrystals() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List getRespawnCrystals() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean spawnNewGateway() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void spawnNewGateway(io.papermc.paper.math.Position arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
