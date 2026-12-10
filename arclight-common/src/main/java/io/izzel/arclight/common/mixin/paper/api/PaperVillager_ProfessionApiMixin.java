/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Villager.Profession.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Villager.Profession.class, remap = false)
public interface PaperVillager_ProfessionApiMixin {

    public default java.lang.String translationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
