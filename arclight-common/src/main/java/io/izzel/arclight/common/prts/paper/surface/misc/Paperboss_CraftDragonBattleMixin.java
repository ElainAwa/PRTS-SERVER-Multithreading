/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.bridge.core.world.level.dimension.end.EndDragonFightBridge;
import io.izzel.arclight.common.prts.papersupport.PaperDragonBattles;
import io.papermc.paper.math.Position;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.bukkit.entity.EnderCrystal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

@Mixin(value = org.bukkit.craftbukkit.v.boss.CraftDragonBattle.class, remap = false)
public abstract class Paperboss_CraftDragonBattleMixin {

    @Shadow
    private EndDragonFight handle;

    private EndDragonFightBridge fight() {
        return (EndDragonFightBridge) this.handle;
    }

    public int getGatewayCount() {
        return PaperDragonBattles.getGatewayCount(this.fight());
    }

    public List<EnderCrystal> getHealingCrystals() {
        return PaperDragonBattles.getHealingCrystals(this.fight());
    }

    public List<EnderCrystal> getRespawnCrystals() {
        return PaperDragonBattles.getRespawnCrystals(this.fight());
    }

    public boolean spawnNewGateway() {
        return PaperDragonBattles.spawnNewGateway(this.fight());
    }

    public void spawnNewGateway(Position arg0) {
        PaperDragonBattles.spawnNewGateway(this.fight(), arg0);
    }
}
