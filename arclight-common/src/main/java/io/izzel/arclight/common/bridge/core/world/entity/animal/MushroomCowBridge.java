/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.animal;

import net.minecraft.world.item.component.SuspiciousStewEffects;

public interface MushroomCowBridge {

    default SuspiciousStewEffects bridge$getStewEffects() {
        throw new AssertionError();
    }

    default void bridge$setStewEffects(SuspiciousStewEffects stewEffects) {
        throw new AssertionError();
    }
}
