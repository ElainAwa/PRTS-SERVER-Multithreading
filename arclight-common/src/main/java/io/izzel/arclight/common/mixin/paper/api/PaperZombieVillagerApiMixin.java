/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.ZombieVillager.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.ZombieVillager.class, remap = false)
public interface PaperZombieVillagerApiMixin {

    public default void setConversionTime(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
