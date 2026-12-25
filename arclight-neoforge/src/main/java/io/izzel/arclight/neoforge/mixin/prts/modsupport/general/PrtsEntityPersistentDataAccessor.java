/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.general;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Zero-allocation read access to NeoForge's lazy entity persistentData field. */
@Mixin(Entity.class)
public interface PrtsEntityPersistentDataAccessor {

    @Accessor("persistentData")
    CompoundTag prts$getRawPersistentData();
}
