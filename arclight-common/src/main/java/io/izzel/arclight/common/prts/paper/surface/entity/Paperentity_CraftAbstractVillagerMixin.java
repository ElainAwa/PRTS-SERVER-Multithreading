/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.bridge.core.world.entity.npc.AbstractVillagerBridge;
import org.bukkit.craftbukkit.v.entity.CraftAbstractVillager;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftAbstractVillager.class, remap = false)
public abstract class Paperentity_CraftAbstractVillagerMixin {

    public void resetOffers() {
        ((AbstractVillagerBridge) ((CraftAbstractVillager) (Object) this).getHandle()).bridge$resetOffers();
    }
}
