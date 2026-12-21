/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperSimpleApis;
import org.bukkit.craftbukkit.v.inventory.CraftMetaCompass;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaCompass.class, remap = false)
public abstract class Paperinventory_CraftMetaCompassMixin {

    private CraftMetaCompass self() {
        return (CraftMetaCompass) (Object) this;
    }

    public void clearLodestone() {
        PaperSimpleApis.clearLodestone(this.self());
    }

    public boolean isLodestoneCompass() {
        return PaperSimpleApis.isLodestoneCompass(this.self());
    }
}
