/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperSimpleApis;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaSpawnEgg.class, remap = false)
public abstract class Paperinventory_CraftMetaSpawnEggMixin {

    @Shadow
    private CompoundTag entityTag;

    public org.bukkit.entity.EntityType getCustomSpawnedType() {
        return PaperSimpleApis.customSpawnedType(this.entityTag);
    }

    public void setCustomSpawnedType(org.bukkit.entity.EntityType arg0) {
        PaperSimpleApis.setCustomSpawnedType(this.entityTag, arg0, tag -> this.entityTag = tag);
    }
}
