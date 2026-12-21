/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.monster;

public interface CreeperIgniteBridge {

    default void bridge$setIgnited(boolean ignited) {
        throw new AssertionError();
    }
}
