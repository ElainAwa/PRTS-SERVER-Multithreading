/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.WanderingTrader.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.WanderingTrader.class, remap = false)
public interface PaperWanderingTraderApiMixin {

    public default void setCanDrinkPotion(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean canDrinkPotion() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setCanDrinkMilk(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean canDrinkMilk() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Location getWanderingTowards() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setWanderingTowards(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
