/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.bukkit;

import net.minecraft.world.level.block.entity.BlockEntity;

public interface CraftBlockEntityStateBridge {

    default BlockEntity bridge$getTileEntity() {
        throw new AssertionError();
    }

    default BlockEntity bridge$getSnapshot() {
        throw new AssertionError();
    }
}
