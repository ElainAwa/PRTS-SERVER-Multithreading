/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperRegistryTags;
import net.minecraft.core.Registry;
import org.bukkit.Keyed;
import org.bukkit.craftbukkit.v.CraftRegistry;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = CraftRegistry.class, remap = false)
public abstract class PaperCraftRegistryMixin<B extends Keyed, M> {

    @Shadow
    @Final
    private Registry<M> minecraftRegistry;

    public boolean hasTag(io.papermc.paper.registry.tag.TagKey arg0) {
        return PaperRegistryTags.hasTag(this.minecraftRegistry, arg0);
    }

    public io.papermc.paper.registry.tag.Tag getTag(io.papermc.paper.registry.tag.TagKey arg0) {
        return PaperRegistryTags.getTag(this.minecraftRegistry, arg0);
    }
}
