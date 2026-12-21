/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import org.bukkit.block.data.BlockData;
import org.bukkit.craftbukkit.v.block.data.CraftBlockData;
import org.bukkit.craftbukkit.v.entity.CraftTNTPrimed;

public final class PaperPrimedTnt {

    private PaperPrimedTnt() {
    }

    public static BlockData getBlockData(CraftTNTPrimed tnt) {
        return CraftBlockData.fromData(tnt.getHandle().getBlockState());
    }

    public static void setBlockData(CraftTNTPrimed tnt, BlockData data) {
        Preconditions.checkArgument(
            data != null,
            "The visual block data of this tnt cannot be null. To reset it just set to the TNT default block data"
        );
        tnt.getHandle().setBlockState(((CraftBlockData) data).getState());
    }
}
