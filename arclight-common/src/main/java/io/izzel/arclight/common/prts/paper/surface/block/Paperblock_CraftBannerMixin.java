/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperNamedBlocks;
import org.bukkit.craftbukkit.v.block.CraftBanner;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftBanner.class, remap = false)
public abstract class Paperblock_CraftBannerMixin {

    private CraftBanner self() {
        return (CraftBanner) (Object) this;
    }

    public net.kyori.adventure.text.Component customName() {
        return PaperNamedBlocks.bannerName(this.self());
    }

    public void customName(net.kyori.adventure.text.Component arg0) {
        PaperNamedBlocks.bannerName(this.self(), arg0);
    }
}
