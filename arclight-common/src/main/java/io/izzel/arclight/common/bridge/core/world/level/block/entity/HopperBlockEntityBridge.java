/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.level.block.entity;

public interface HopperBlockEntityBridge {

    default int bridge$getCooldownTime() {
        throw new AssertionError();
    }

    default void bridge$setCooldown(int cooldown) {
        throw new AssertionError();
    }
}
