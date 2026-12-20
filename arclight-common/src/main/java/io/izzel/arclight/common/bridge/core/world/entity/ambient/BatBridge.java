/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.ambient;

import net.minecraft.core.BlockPos;

public interface BatBridge {

    default BlockPos bridge$getTargetPosition() {
        throw new AssertionError();
    }

    default void bridge$setTargetPosition(BlockPos pos) {
        throw new AssertionError();
    }
}
