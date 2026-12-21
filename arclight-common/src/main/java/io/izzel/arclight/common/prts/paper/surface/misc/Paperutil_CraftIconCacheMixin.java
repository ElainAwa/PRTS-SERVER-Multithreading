/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperSimpleApis;
import org.bukkit.craftbukkit.v.util.CraftIconCache;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.util.CraftIconCache.class, remap = false)
public abstract class Paperutil_CraftIconCacheMixin {

    public java.lang.String getData() {
        return PaperSimpleApis.iconData((CraftIconCache) (Object) this);
    }
}
