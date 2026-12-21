/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.projectile;

import net.minecraft.sounds.SoundEvent;

public interface AbstractArrowBridge {

    default int bridge$getLife() {
        return 0;
    }

    default void bridge$setLife(int life) {
    }

    default SoundEvent bridge$getSoundEvent() {
        return null;
    }
}
