/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperZombieVillagers;
import org.bukkit.craftbukkit.v.entity.CraftVillagerZombie;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftVillagerZombie.class, remap = false)
public abstract class Paperentity_CraftVillagerZombieMixin {

    private CraftVillagerZombie self() {
        return (CraftVillagerZombie) (Object) this;
    }

    public void setConversionTime(int arg0, boolean arg1) {
        PaperZombieVillagers.setConversionTime(this.self(), arg0, arg1);
    }
}
