/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperSimpleApis;
import org.bukkit.craftbukkit.v.inventory.CraftMetaSuspiciousStew;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaSuspiciousStew.class, remap = false)
public abstract class Paperinventory_CraftMetaSuspiciousStewMixin {

    public boolean addCustomEffect(io.papermc.paper.potion.SuspiciousEffectEntry arg0, boolean arg1) {
        return PaperSimpleApis.addStewEffect((CraftMetaSuspiciousStew) (Object) this, arg0, arg1);
    }
}
