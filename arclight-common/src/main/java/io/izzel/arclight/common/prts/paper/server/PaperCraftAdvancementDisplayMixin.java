/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.server;

import io.izzel.arclight.common.prts.papersupport.PaperAdvancementDisplays;
import io.papermc.paper.advancement.AdvancementDisplay;
import org.bukkit.craftbukkit.v.advancement.CraftAdvancement;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftAdvancement.class, remap = false)
public abstract class PaperCraftAdvancementDisplayMixin {

    public AdvancementDisplay getDisplay() {
        return PaperAdvancementDisplays.getDisplay((CraftAdvancement) (Object) this);
    }
}
