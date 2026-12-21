/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.monster;

import net.minecraft.world.entity.animal.Sheep;

public interface EvokerBridge {

    default Sheep bridge$getWololoTarget() {
        throw new AssertionError();
    }

    default void bridge$setWololoTarget(Sheep sheep) {
        throw new AssertionError();
    }
}
