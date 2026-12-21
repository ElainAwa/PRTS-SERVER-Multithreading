/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.projectile;

public interface ThrownPotionBridge {

    default void bridge$splash() {
        throw new AssertionError();
    }
}
