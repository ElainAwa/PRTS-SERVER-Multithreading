/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.monster;

public interface SkeletonBridge {

    default int bridge$getInPowderSnowTime() {
        throw new AssertionError();
    }
}
