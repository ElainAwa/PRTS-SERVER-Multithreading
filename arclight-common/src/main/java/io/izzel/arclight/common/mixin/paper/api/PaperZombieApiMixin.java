/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Zombie.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Zombie.class, remap = false)
public interface PaperZombieApiMixin {

    public default boolean isDrowning() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void startDrowning(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void stopDrowning() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setArmsRaised(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isArmsRaised() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean shouldBurnInDay() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setShouldBurnInDay(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean supportsBreakingDoors() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
